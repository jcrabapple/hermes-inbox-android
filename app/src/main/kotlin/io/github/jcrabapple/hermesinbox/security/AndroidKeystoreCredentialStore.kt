package io.github.jcrabapple.hermesinbox.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.jcrabapple.hermesinbox.network.model.InboxJson
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
data class DeviceCredential(
    val serverId: String,
    val deviceId: String,
    val bearerToken: String,
    val cfAccessClientId: String? = null,
    val cfAccessClientSecret: String? = null,
)

interface SecretKeyProvider {
    fun getOrCreateSecretKey(): SecretKey
}

class AndroidKeystoreSecretKeyProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretKeyProvider {
    @Synchronized
    override fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "hermes_inbox_device_token_v1"
    }
}

/**
 * Keystore-backed AES-256-GCM credential store (zero raw tokens on disk; `serverId` bound as AAD).
 * Provenance: adapted from hermes-android `AndroidKeystoreTokenStore.kt`.
 */
class AndroidKeystoreCredentialStore(
    private val dataStore: DataStore<Preferences>,
    private val keyProvider: SecretKeyProvider = AndroidKeystoreSecretKeyProvider(),
) {
    constructor(
        context: Context,
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    ) : this(
        dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { context.applicationContext.preferencesDataStoreFile(DATASTORE_FILE) },
        ),
        keyProvider = AndroidKeystoreSecretKeyProvider(),
    )

    suspend fun saveCredential(credential: DeviceCredential) {
        require(credential.serverId.isNotBlank())
        require(credential.bearerToken.isNotBlank())
        val raw = InboxJson.encodeToString(DeviceCredential.serializer(), credential)
        val plaintext = raw.toByteArray(StandardCharsets.UTF_8)
        val aad = credential.serverId.toByteArray(StandardCharsets.UTF_8)
        val blob = try {
            encrypt(plaintext, aad)
        } finally {
            plaintext.fill(0)
        }
        dataStore.edit { it[keyFor(credential.serverId)] = blob }
    }

    suspend fun getCredential(serverId: String): DeviceCredential? {
        if (serverId.isBlank()) return null
        val blob = dataStore.data.first()[keyFor(serverId)] ?: return null
        val aad = serverId.toByteArray(StandardCharsets.UTF_8)
        val decrypted = try {
            decrypt(blob, aad)
        } catch (_: Exception) {
            return null
        }
        return try {
            val parsed = InboxJson.decodeFromString(
                DeviceCredential.serializer(),
                String(decrypted, StandardCharsets.UTF_8),
            )
            if (parsed.serverId == serverId) parsed else null
        } finally {
            decrypted.fill(0)
        }
    }

    suspend fun deleteCredential(serverId: String) {
        if (serverId.isBlank()) return
        dataStore.edit { it.remove(keyFor(serverId)) }
    }

    private fun encrypt(plaintext: ByteArray, aad: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateSecretKey())
        val iv = cipher.iv
        require(iv.size == IV_LEN)
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(plaintext)
        val packed = ByteBuffer.allocate(1 + iv.size + ct.size)
            .put(BLOB_VERSION)
            .put(iv)
            .put(ct)
            .array()
        return Base64.getEncoder().encodeToString(packed)
    }

    private fun decrypt(encoded: String, aad: ByteArray): ByteArray {
        val packed = Base64.getDecoder().decode(encoded)
        require(packed.size > 1 + IV_LEN + TAG_LEN)
        require(packed[0] == BLOB_VERSION)
        val iv = packed.copyOfRange(1, 1 + IV_LEN)
        val ct = packed.copyOfRange(1 + IV_LEN, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateSecretKey(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    private fun keyFor(serverId: String) = stringPreferencesKey("cred_v1_$serverId")

    companion object {
        const val DATASTORE_FILE = "hermes_inbox_credentials"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val BLOB_VERSION: Byte = 1
        private const val IV_LEN = 12
        private const val TAG_LEN = 16
        private const val TAG_BITS = 128
    }
}
