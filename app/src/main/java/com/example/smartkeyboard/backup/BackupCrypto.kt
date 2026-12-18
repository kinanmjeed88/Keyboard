package com.example.smartkeyboard.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Authenticated encrypted envelope: PBKDF2-HMAC-SHA256 + AES-256-GCM.
 * The complete header is GCM associated data, so KDF parameters cannot be altered undetected.
 */
object BackupCrypto {
    private val MAGIC = byteArrayOf(0x53, 0x4b, 0x42, 0x41, 0x01) // SKBA, format 1
    private const val TAG_BYTES = BackupPolicy.GCM_TAG_BITS / 8
    private const val HEADER_BYTES = 5 + 4 + 1 + BackupPolicy.SALT_BYTES +
        1 + BackupPolicy.IV_BYTES + 4
    private const val MIN_ITERATIONS = 100_000
    private const val MAX_ITERATIONS = 1_000_000
    private val random = SecureRandom()

    fun encrypt(payload: BackupPayload, password: String): ByteArray {
        validatePassword(password)
        val plaintext = BackupCodec.encode(payload)
        try {
            if (plaintext.size > BackupPolicy.MAX_FILE_BYTES - HEADER_BYTES - TAG_BYTES) {
                throw BackupException(BackupException.Reason.FILE_TOO_LARGE)
            }
            val salt = ByteArray(BackupPolicy.SALT_BYTES).also(random::nextBytes)
            val iv = ByteArray(BackupPolicy.IV_BYTES).also(random::nextBytes)
            val ciphertextLength = plaintext.size + TAG_BYTES
            val header = header(BackupPolicy.PBKDF2_ITERATIONS, salt, iv, ciphertextLength)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                deriveKey(password, salt, BackupPolicy.PBKDF2_ITERATIONS),
                GCMParameterSpec(BackupPolicy.GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(header)
            val ciphertext = cipher.doFinal(plaintext)
            val result = ByteArray(HEADER_BYTES + ciphertext.size)
            header.copyInto(result)
            ciphertext.copyInto(result, destinationOffset = HEADER_BYTES)
            if (result.size > BackupPolicy.MAX_FILE_BYTES) {
                throw BackupException(BackupException.Reason.FILE_TOO_LARGE)
            }
            return result
        } catch (error: BackupException) {
            throw error
        } catch (_: GeneralSecurityException) {
            throw BackupException(BackupException.Reason.CRYPTO_ERROR)
        } finally {
            plaintext.fill(0)
        }
    }

    fun decrypt(envelope: ByteArray, password: String): BackupPayload {
        validatePassword(password)
        if (envelope.size > BackupPolicy.MAX_FILE_BYTES) {
            throw BackupException(BackupException.Reason.FILE_TOO_LARGE)
        }
        if (envelope.size < HEADER_BYTES + TAG_BYTES) invalidFormat()
        val header = envelope.copyOfRange(0, HEADER_BYTES)
        val input = DataInputStream(ByteArrayInputStream(header))
        val iterations: Int
        val salt: ByteArray
        val iv: ByteArray
        val ciphertextLength: Int
        try {
            val magic = ByteArray(MAGIC.size)
            input.readFully(magic)
            if (!magic.contentEquals(MAGIC)) {
                throw BackupException(BackupException.Reason.UNSUPPORTED_VERSION)
            }
            iterations = input.readInt()
            val saltLength = input.readUnsignedByte()
            val ivLength: Int
            if (saltLength != BackupPolicy.SALT_BYTES ||
                iterations !in MIN_ITERATIONS..MAX_ITERATIONS
            ) {
                invalidFormat()
            }
            salt = ByteArray(saltLength)
            input.readFully(salt)
            ivLength = input.readUnsignedByte()
            if (ivLength != BackupPolicy.IV_BYTES) invalidFormat()
            iv = ByteArray(ivLength)
            input.readFully(iv)
            ciphertextLength = input.readInt()
        } catch (error: BackupException) {
            throw error
        } catch (_: Exception) {
            invalidFormat()
        }
        if (ciphertextLength < TAG_BYTES ||
            ciphertextLength != envelope.size - HEADER_BYTES
        ) {
            invalidFormat()
        }

        val plaintext = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                deriveKey(password, salt, iterations),
                GCMParameterSpec(BackupPolicy.GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(header)
            cipher.doFinal(envelope, HEADER_BYTES, ciphertextLength)
        } catch (_: javax.crypto.AEADBadTagException) {
            throw BackupException(BackupException.Reason.WRONG_PASSWORD_OR_CORRUPT)
        } catch (_: javax.crypto.BadPaddingException) {
            throw BackupException(BackupException.Reason.WRONG_PASSWORD_OR_CORRUPT)
        } catch (_: GeneralSecurityException) {
            throw BackupException(BackupException.Reason.CRYPTO_ERROR)
        }
        return try {
            BackupCodec.decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun header(iterations: Int, salt: ByteArray, iv: ByteArray, ciphertextLength: Int) =
        ByteArrayOutputStream(HEADER_BYTES).also { bytes ->
            DataOutputStream(bytes).use { output ->
                output.write(MAGIC)
                output.writeInt(iterations)
                output.writeByte(salt.size)
                output.write(salt)
                output.writeByte(iv.size)
                output.write(iv)
                output.writeInt(ciphertextLength)
            }
        }.toByteArray()

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val characters = password.toCharArray()
        val specification = PBEKeySpec(characters, salt, iterations, 256)
        try {
            val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(specification).encoded
            return SecretKeySpec(encoded, "AES").also { encoded.fill(0) }
        } finally {
            specification.clearPassword()
            characters.fill('\u0000')
        }
    }

    private fun validatePassword(password: String) {
        if (password.length !in BackupPolicy.MIN_PASSWORD_LENGTH..BackupPolicy.MAX_PASSWORD_LENGTH) {
            throw BackupException(BackupException.Reason.INVALID_PASSWORD)
        }
    }

    private fun invalidFormat(): Nothing =
        throw BackupException(BackupException.Reason.INVALID_FORMAT)
}
