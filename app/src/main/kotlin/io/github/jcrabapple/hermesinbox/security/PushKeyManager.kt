package io.github.jcrabapple.hermesinbox.security

import android.content.Context
import io.github.jcrabapple.hermesinbox.network.crypto.WebPushCrypto
import io.github.jcrabapple.hermesinbox.network.crypto.WebPushKeyMaterial
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * Manages the device's P-256 WebPush keypair + 16-byte auth secret + UnifiedPush endpoint.
 * Private key material is wrapped at rest using the Keystore-backed AES-256-GCM key.
 */
class PushKeyManager(
    context: Context,
    private val keyProvider: SecretKeyProvider = AndroidKeystoreSecretKeyProvider("hermes_inbox_push_key_v1"),
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getOrCreateKeyMaterial(): WebPushKeyMaterial {
        val existingPriv = prefs.getString(KEY_PRIV_ENC, null)
        val existingPub = prefs.getString(KEY_PUB_B64, null)
        val existingAuth = prefs.getString(KEY_AUTH_ENC, null)
        if (existingPriv != null && existingPub != null && existingAuth != null) {
            val priv = runCatching { decrypt(existingPriv, AAD_PRIV) }.getOrNull()
            val auth = runCatching { decrypt(existingAuth, AAD_AUTH) }.getOrNull()
            val pub = runCatching { WebPushCrypto.decodeBase64Url(existingPub) }.getOrNull()
            if (priv != null && auth != null && pub != null && pub.size == 65 && auth.size == 16) {
                return WebPushKeyMaterial(priv, pub, auth)
            }
        }
        val fresh = WebPushCrypto.generateKeyMaterial()
        prefs.edit()
            .putString(KEY_PRIV_ENC, encrypt(fresh.privateKeyPkcs8, AAD_PRIV))
            .putString(KEY_PUB_B64, fresh.p256dhBase64Url)
            .putString(KEY_AUTH_ENC, encrypt(fresh.authSecret, AAD_AUTH))
            .apply()
        return fresh
    }

    fun getRegisteredEndpoint(): String? =
        prefs.getString(KEY_ENDPOINT, null)?.trim()?.takeIf { it.isNotBlank() }

    fun saveRegisteredEndpoint(endpoint: String) {
        prefs.edit().putString(KEY_ENDPOINT, endpoint.trim()).apply()
    }

    fun clearPushRegistration() {
        prefs.edit().remove(KEY_ENDPOINT).apply()
    }

    private fun encrypt(plaintext: ByteArray, aad: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateSecretKey())
        cipher.updateAAD(aad)
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext)
        return Base64.getEncoder().encodeToString(
            ByteBuffer.allocate(1 + iv.size + ct.size).put(1.toByte()).put(iv).put(ct).array()
        )
    }

    private fun decrypt(encoded: String, aad: ByteArray): ByteArray {
        val packed = Base64.getDecoder().decode(encoded)
        val iv = packed.copyOfRange(1, 13)
        val ct = packed.copyOfRange(13, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    companion object {
        private const val PREFS_NAME = "hermes_inbox_push_keys"
        private const val KEY_PRIV_ENC = "priv_enc_v1"
        private const val KEY_PUB_B64 = "pub_b64_v1"
        private const val KEY_AUTH_ENC = "auth_enc_v1"
        private const val KEY_ENDPOINT = "up_endpoint"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private val AAD_PRIV = "push_priv_v1".toByteArray(StandardCharsets.UTF_8)
        private val AAD_AUTH = "push_auth_v1".toByteArray(StandardCharsets.UTF_8)
    }
}
