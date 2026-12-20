package com.example.smartkeyboard.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Direct Android Keystore AES-256-GCM helper replacing the deprecated alpha
 * `androidx.security:security-crypto` wrapper.
 *
 * All operations fail closed: encryption returns null if the keystore cannot
 * protect the value, and decryption returns null on any format, key, or tag
 * mismatch — plaintext is never accepted or written as a fallback.
 */
internal object KeystoreVault {
    private const val PROVIDER = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_ALIAS = "smart_keyboard_vault_key_v1"
    private const val VERSION_PREFIX = "v1"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    @Synchronized
    fun encrypt(plainText: String): String? {
        return try {
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            if (iv == null || iv.size != IV_BYTES) return null
            val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val ivEncoded = Base64.encodeToString(iv, Base64.NO_WRAP)
            val dataEncoded = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            "$VERSION_PREFIX:$ivEncoded:$dataEncoded"
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun decrypt(blob: String?): String? {
        if (blob.isNullOrEmpty()) return null
        return try {
            val parts = blob.split(':')
            if (parts.size != 3 || parts[0] != VERSION_PREFIX) return null
            val iv = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[2], Base64.NO_WRAP)
            if (iv.size != IV_BYTES || cipherBytes.isEmpty()) return null
            val key = loadExistingKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun loadExistingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        return if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        } else {
            null
        }
    }

    private fun getOrCreateKey(): SecretKey {
        loadExistingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
