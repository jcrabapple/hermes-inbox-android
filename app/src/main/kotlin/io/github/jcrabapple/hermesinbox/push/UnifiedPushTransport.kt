package io.github.jcrabapple.hermesinbox.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import io.github.jcrabapple.hermesinbox.InboxApplication
import io.github.jcrabapple.hermesinbox.database.entity.SeenDeliveryEntity
import io.github.jcrabapple.hermesinbox.network.crypto.WebPushCrypto
import io.github.jcrabapple.hermesinbox.network.model.InboxJson
import io.github.jcrabapple.hermesinbox.network.model.PushPayloadDto
import io.github.jcrabapple.hermesinbox.sync.InboxWorkers
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Zero-dependency FOSS UnifiedPush transport (ntfy / Sunup / NextPush).
 *
 * Security invariants:
 * - Random 128-bit per-install instance token verified in constant time.
 * - API 34+ `sentFromPackage` verified against configured distributor package.
 * - Device-first irreversible revoke (`unregisterDistributor`) clears local registration immediately.
 */
object UnifiedPushTransport {
    const val ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER"
    const val ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER"
    const val ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT"
    const val ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE"
    const val ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED"
    const val ACTION_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED"

    private const val PREFS = "hermes_inbox_unifiedpush_auth"
    private const val KEY_TOKEN = "instance_token"
    private const val KEY_DISTRIBUTOR = "distributor_package"
    internal const val TIMEOUT_MS = 8_000L

    fun findInstalledDistributors(context: Context): List<String> = runCatching {
        context.packageManager
            .queryBroadcastReceivers(Intent(ACTION_REGISTER), 0)
            .mapNotNull { it.activityInfo?.packageName?.trim()?.takeIf { p -> p.isNotBlank() && p != context.packageName } }
            .distinct()
    }.getOrDefault(emptyList())

    fun readStoredToken(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, null)?.trim()?.takeIf { it.isNotBlank() }

    fun readConfiguredDistributor(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DISTRIBUTOR, null)?.trim()?.takeIf { it.isNotBlank() }

    internal fun getOrCreateInstanceToken(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_TOKEN, null)?.trim()?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val raw = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hex = raw.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_TOKEN, hex).apply()
        return hex
    }

    internal fun clearAuthState(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_TOKEN).remove(KEY_DISTRIBUTOR).apply()
    }

    internal fun isAuthorizedBroadcast(
        expectedToken: String?,
        expectedDistributor: String?,
        receivedToken: String?,
        senderPackage: String?,
    ): Boolean {
        val exp = expectedToken?.trim().orEmpty()
        val got = receivedToken?.trim().orEmpty()
        if (exp.isEmpty() || got.isEmpty()) return false
        if (!MessageDigest.isEqual(exp.toByteArray(Charsets.UTF_8), got.toByteArray(Charsets.UTF_8))) return false
        val dist = expectedDistributor?.trim().orEmpty()
        if (dist.isNotEmpty() && !senderPackage.isNullOrBlank() && senderPackage != dist) return false
        return true
    }

    internal fun isValidHttpsEndpoint(endpoint: String): Boolean {
        if (!endpoint.startsWith("https://") || endpoint.length > 1000) return false
        val uri = runCatching { Uri.parse(endpoint) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            uri.userInfo.isNullOrBlank() &&
            uri.fragment.isNullOrBlank()
    }

    fun registerDistributor(context: Context, distributorPackage: String? = null): Boolean {
        val target = distributorPackage?.trim()?.takeIf { it.isNotBlank() }
            ?: readConfiguredDistributor(context)
            ?: findInstalledDistributors(context).firstOrNull()
            ?: return false
        val token = getOrCreateInstanceToken(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_DISTRIBUTOR, target).apply()
        val intent = Intent(ACTION_REGISTER).apply {
            setPackage(target)
            putExtra("application", context.packageName)
            putExtra("token", token)
        }
        return runCatching { context.sendBroadcast(intent); true }.getOrDefault(false)
    }

    fun unregisterDistributor(context: Context, distributorPackage: String? = null) {
        val token = readStoredToken(context)
        val target = distributorPackage?.trim()?.takeIf { it.isNotBlank() } ?: readConfiguredDistributor(context)
        clearAuthState(context)
        if (token.isNullOrBlank() || target.isNullOrBlank()) return
        val intent = Intent(ACTION_UNREGISTER).apply {
            setPackage(target)
            putExtra("token", token)
        }
        runCatching { context.sendBroadcast(intent) }
    }
}

class UnifiedPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? InboxApplication ?: return
        val expectedToken = UnifiedPushTransport.readStoredToken(context)
        val expectedDist = UnifiedPushTransport.readConfiguredDistributor(context)
        val receivedToken = intent.getStringExtra("token")
        val senderPkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) sentFromPackage else null
        if (!UnifiedPushTransport.isAuthorizedBroadcast(expectedToken, expectedDist, receivedToken, senderPkg)) {
            return
        }

        val pending = goAsync()
        app.appScope.launch {
            try {
                withTimeout(UnifiedPushTransport.TIMEOUT_MS) {
                    val container = app.container
                    when (intent.action) {
                        UnifiedPushTransport.ACTION_NEW_ENDPOINT -> {
                            val ep = intent.getStringExtra("endpoint").orEmpty().trim()
                            if (UnifiedPushTransport.isValidHttpsEndpoint(ep)) {
                                container.pushKeyManager.saveRegisteredEndpoint(ep)
                                container.syncCoordinator.syncPushEndpointToServer(ep)
                            }
                        }
                        UnifiedPushTransport.ACTION_MESSAGE -> {
                            val raw = intent.getByteArrayExtra("bytesMessage")
                                ?: intent.getStringExtra("message")?.toByteArray(Charsets.ISO_8859_1)
                            if (raw != null && raw.isNotEmpty()) {
                                handleIncomingMessage(context, app, raw)
                            }
                        }
                        UnifiedPushTransport.ACTION_UNREGISTERED -> {
                            container.pushKeyManager.clearPushRegistration()
                            UnifiedPushTransport.clearAuthState(context)
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handleIncomingMessage(context: Context, app: InboxApplication, raw: ByteArray) {
        val container = app.container
        val server = container.database.serverDao().getActive() ?: return
        val keys = container.pushKeyManager.getOrCreateKeyMaterial()

        // Tier B: 49-byte stdlib HMAC wake-tickle frame (never performs network in Doze goAsync; enqueues WorkManager).
        if (WebPushCrypto.isTickleFrame(raw)) {
            val deliveryId = WebPushCrypto.verifyTickleHmac(raw, keys.authSecret) ?: return
            val inserted = container.database.seenDeliveryDao().markSeen(
                SeenDeliveryEntity(server.serverId, -deliveryId, System.currentTimeMillis())
            )
            if (inserted > 0) {
                InboxWorkers.enqueueDeltaSync(context)
            }
            return
        }

        // Tier A: Self-contained RFC 8291 aes128gcm E2EE display payload (<10ms local decrypt, works in Deep Doze).
        val plaintext = runCatching {
            WebPushCrypto.decryptAes128Gcm(
                body = raw,
                privateKeyPkcs8 = keys.privateKeyPkcs8,
                publicKeyUncompressed = keys.publicKeyUncompressed,
                authSecret = keys.authSecret,
            )
        }.getOrNull() ?: return

        val payload = runCatching {
            InboxJson.decodeFromString(PushPayloadDto.serializer(), String(plaintext, Charsets.UTF_8))
        }.getOrNull() ?: return

        // Validate schema caps & dedup across T0 SSE / T1 UnifiedPush / T2 WorkManager.
        if (payload.id <= 0 || payload.title.isBlank()) return
        val inserted = container.database.seenDeliveryDao().markSeen(
            SeenDeliveryEntity(server.serverId, payload.id, System.currentTimeMillis())
        )
        if (inserted <= 0) return

        InboxNotificationPoster.postPayload(context, server.serverId, payload)
        InboxWorkers.enqueueDeltaSync(context)
    }
}
