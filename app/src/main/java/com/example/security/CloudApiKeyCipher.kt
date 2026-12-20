package com.example.security

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides cross-device, user-bound AES-256-GCM encryption for API keys synced via Firestore.
 *
 * Unlike [KeystoreCryptoManager] (which binds keys to a single device's hardware Keystore),
 * this cipher derives a per-envelope 256-bit key using PBKDF2-HMAC-SHA256 bound to the signed-in
 * user's UID, project scope, and a random 16-byte salt + 12-byte GCM IV, with UID-bound AAD.
 * Plaintext keys are never written to Firestore or logged.
 */
object CloudApiKeyCipher {
    const val KEY_VERSION = 1
    private const val PREFIX = "v1:"
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 12_000
    private const val KEY_BITS = 256
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()

    fun encryptForUser(
        plainKey: String,
        userId: String,
        projectScope: String
    ): String {
        val cleanKey = plainKey.trim()
        if (cleanKey.isEmpty() || userId.isBlank()) return ""

        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val secretKey = deriveKey(userId = userId, projectScope = projectScope, salt = salt)

        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(buildAad(userId, KEY_VERSION))
        val encryptedBytes = cipher.doFinal(cleanKey.toByteArray(Charsets.UTF_8))

        val combined = ByteArray(SALT_BYTES + IV_BYTES + encryptedBytes.size)
        System.arraycopy(salt, 0, combined, 0, SALT_BYTES)
        System.arraycopy(iv, 0, combined, SALT_BYTES, IV_BYTES)
        System.arraycopy(encryptedBytes, 0, combined, SALT_BYTES + IV_BYTES, encryptedBytes.size)

        return PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decryptForUser(
        encryptedEnvelope: String,
        userId: String,
        projectScope: String
    ): String {
        val trimmed = encryptedEnvelope.trim()
        if (trimmed.isEmpty() || userId.isBlank()) return ""
        if (!trimmed.startsWith(PREFIX)) return ""

        return try {
            val encodedBody = trimmed.removePrefix(PREFIX)
            val combined = Base64.decode(encodedBody, Base64.NO_WRAP)
            if (combined.size <= SALT_BYTES + IV_BYTES) return ""

            val salt = combined.copyOfRange(0, SALT_BYTES)
            val iv = combined.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
            val cipherBytes = combined.copyOfRange(SALT_BYTES + IV_BYTES, combined.size)

            val secretKey = deriveKey(userId = userId, projectScope = projectScope, salt = salt)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(buildAad(userId, KEY_VERSION))

            String(cipher.doFinal(cipherBytes), Charsets.UTF_8).trim()
        } catch (_: AEADBadTagException) {
            ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun deriveKey(
        userId: String,
        projectScope: String,
        salt: ByteArray
    ): SecretKeySpec {
        val material = "${projectScope.trim()}|${userId.trim()}|myra-cloud-api-key-vault-v1"
        val spec = PBEKeySpec(material.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
        val derived = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(derived, "AES")
    }

    private fun buildAad(userId: String, version: Int): ByteArray =
        "${userId.trim()}:preferences/apiKeys:v$version".toByteArray(Charsets.UTF_8)
}
