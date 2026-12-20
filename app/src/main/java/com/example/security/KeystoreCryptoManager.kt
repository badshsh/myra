package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts and decrypts user-supplied credentials with an AES-256-GCM key stored in
 * the Android Keystore hardware/OS backing store. Keys are never logged or written in plaintext.
 */
class KeystoreCryptoManager {

    private val keyStore: KeyStore by lazy {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }

    fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        return try {
            encryptWithKey(plainText, getOrCreateKey())
        } catch (e: KeyPermanentlyInvalidatedException) {
            deleteBrokenAlias()
            encryptWithKey(plainText, getOrCreateKey())
        } catch (e: UnrecoverableKeyException) {
            deleteBrokenAlias()
            encryptWithKey(plainText, getOrCreateKey())
        } catch (e: InvalidKeyException) {
            deleteBrokenAlias()
            encryptWithKey(plainText, getOrCreateKey())
        }
    }

    private fun encryptWithKey(plainText: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val buffer = ByteBuffer.allocate(4 + iv.size + encrypted.size)
        buffer.putInt(iv.size)
        buffer.put(iv)
        buffer.put(encrypted)
        return Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
    }

    fun decrypt(encodedPayload: String): String {
        if (encodedPayload.isBlank()) return ""
        return try {
            val raw = Base64.decode(encodedPayload, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(raw)
            val ivLength = buffer.int
            if (ivLength <= 0 || ivLength > 32) return ""
            val iv = ByteArray(ivLength)
            buffer.get(iv)
            val cipherBytes = ByteArray(buffer.remaining())
            buffer.get(cipherBytes)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: KeyPermanentlyInvalidatedException) {
            deleteBrokenAlias()
            ""
        } catch (_: UnrecoverableKeyException) {
            deleteBrokenAlias()
            ""
        } catch (_: AEADBadTagException) {
            ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun deleteBrokenAlias() {
        runCatching { keyStore.deleteEntry(KEY_ALIAS) }
    }

    private fun getOrCreateKey(): SecretKey {
        val existing = runCatching {
            keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        }.getOrNull()
        if (existing != null) return existing.secretKey

        deleteBrokenAlias()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "myra_credential_aes_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
