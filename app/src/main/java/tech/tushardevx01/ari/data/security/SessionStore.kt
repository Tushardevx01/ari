package tech.tushardevx01.ari.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredSession(
    val token: String,
    val expiresAtEpochSeconds: Long,
) {
    fun isExpired(nowEpochSeconds: Long = System.currentTimeMillis() / 1_000L): Boolean {
        return expiresAtEpochSeconds <= nowEpochSeconds
    }
}

interface SessionStore {
    val sessionFlow: StateFlow<StoredSession?>
    fun getValidSession(nowEpochSeconds: Long = System.currentTimeMillis() / 1_000L): StoredSession?
    fun save(session: StoredSession)
    fun clear()
}

/**
 * Encrypts the short-lived backend session token using an AES-256-GCM key stored in
 * Android Keystore. No plaintext tokens are ever written to disk.
 */
class KeystoreSessionStore(
    context: Context,
) : SessionStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _sessionFlow = MutableStateFlow<StoredSession?>(loadSession())
    override val sessionFlow: StateFlow<StoredSession?> = _sessionFlow.asStateFlow()

    override fun getValidSession(nowEpochSeconds: Long): StoredSession? {
        val current = _sessionFlow.value ?: return null
        if (current.isExpired(nowEpochSeconds)) {
            clear()
            return null
        }
        return current
    }

    override fun save(session: StoredSession) {
        val encrypted = encrypt(session.token.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_TOKEN_ENC, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putLong(KEY_EXPIRES_AT, session.expiresAtEpochSeconds)
            .apply()
        _sessionFlow.value = session
    }

    override fun clear() {
        prefs.edit().remove(KEY_TOKEN_ENC).remove(KEY_EXPIRES_AT).apply()
        _sessionFlow.value = null
    }

    private fun loadSession(): StoredSession? {
        val encoded = prefs.getString(KEY_TOKEN_ENC, null) ?: return null
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        if (expiresAt <= System.currentTimeMillis() / 1_000L) {
            prefs.edit().remove(KEY_TOKEN_ENC).remove(KEY_EXPIRES_AT).apply()
            return null
        }
        return try {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            val decrypted = decrypt(payload)
            StoredSession(
                token = String(decrypted, Charsets.UTF_8),
                expiresAtEpochSeconds = expiresAt,
            )
        } catch (_: Exception) {
            // Key invalidated or corrupted ciphertext — clear safely.
            prefs.edit().remove(KEY_TOKEN_ENC).remove(KEY_EXPIRES_AT).apply()
            null
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        return ByteBuffer.allocate(4 + iv.size + ciphertext.size)
            .putInt(iv.size)
            .put(iv)
            .put(ciphertext)
            .array()
    }

    private fun decrypt(payload: ByteArray): ByteArray {
        val buffer = ByteBuffer.wrap(payload)
        val ivLength = buffer.int
        require(ivLength in 12..16) { "Invalid IV length" }
        val iv = ByteArray(ivLength)
        buffer.get(iv)
        val ciphertext = ByteArray(buffer.remaining())
        buffer.get(ciphertext)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "ari_session_token_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val PREFS_NAME = "ari_secure_session"
        const val KEY_TOKEN_ENC = "session_token_enc"
        const val KEY_EXPIRES_AT = "session_expires_at"
    }
}

class InMemorySessionStore(initial: StoredSession? = null) : SessionStore {
    private val _sessionFlow = MutableStateFlow(initial)
    override val sessionFlow: StateFlow<StoredSession?> = _sessionFlow.asStateFlow()

    override fun getValidSession(nowEpochSeconds: Long): StoredSession? {
        val current = _sessionFlow.value ?: return null
        if (current.isExpired(nowEpochSeconds)) {
            _sessionFlow.value = null
            return null
        }
        return current
    }

    override fun save(session: StoredSession) {
        _sessionFlow.value = session
    }

    override fun clear() {
        _sessionFlow.value = null
    }
}
