package com.example.smartkeyboard.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    private val password = "correct-horse-بطارية"

    @Test
    fun roundTripPreservesLearningClipsAndSettingsWithoutApiKey() {
        val payload = samplePayload()
        val portableJson = BackupCodec.encode(payload).decodeToString()
        assertFalse(portableJson.contains("apiKey"))
        assertFalse(portableJson.contains("api_key"))
        assertFalse(portableJson.contains("sk-must-never-be-exported"))

        val encrypted = BackupCrypto.encrypt(payload, password)
        assertTrue(encrypted.size < BackupPolicy.MAX_FILE_BYTES)
        assertEquals(payload, BackupCrypto.decrypt(encrypted, password))
        assertEquals("first line\nsecond line", payload.clipboard.entries.first().text)
    }

    @Test
    fun wrongPasswordIsRejected() {
        val encrypted = BackupCrypto.encrypt(samplePayload(), password)
        val error = assertThrows(BackupException::class.java) {
            BackupCrypto.decrypt(encrypted, "definitely-wrong-password")
        }
        assertEquals(BackupException.Reason.WRONG_PASSWORD_OR_CORRUPT, error.reason)
    }

    @Test
    fun ciphertextAndAuthenticatedHeaderTamperingAreRejected() {
        val encrypted = BackupCrypto.encrypt(samplePayload(), password)
        val ciphertextTamper = encrypted.copyOf()
        ciphertextTamper[ciphertextTamper.lastIndex] = (ciphertextTamper.last().toInt() xor 1).toByte()
        val ciphertextError = assertThrows(BackupException::class.java) {
            BackupCrypto.decrypt(ciphertextTamper, password)
        }
        assertEquals(BackupException.Reason.WRONG_PASSWORD_OR_CORRUPT, ciphertextError.reason)

        val headerTamper = encrypted.copyOf()
        headerTamper[10] = (headerTamper[10].toInt() xor 1).toByte() // salt, covered by AAD
        val headerError = assertThrows(BackupException::class.java) {
            BackupCrypto.decrypt(headerTamper, password)
        }
        assertEquals(BackupException.Reason.WRONG_PASSWORD_OR_CORRUPT, headerError.reason)
    }

    @Test
    fun trailingBytesAndWeakPasswordsAreRejected() {
        val encrypted = BackupCrypto.encrypt(samplePayload(), password)
        val trailingError = assertThrows(BackupException::class.java) {
            BackupCrypto.decrypt(encrypted + byteArrayOf(0), password)
        }
        assertEquals(BackupException.Reason.INVALID_FORMAT, trailingError.reason)

        val passwordError = assertThrows(BackupException::class.java) {
            BackupCrypto.decrypt(encrypted, "short")
        }
        assertEquals(BackupException.Reason.INVALID_PASSWORD, passwordError.reason)
    }

    @Test
    fun validationRejectsDuplicatesAndUnsafeSettings() {
        val payload = samplePayload()
        val duplicate = payload.copy(
            dictionary = payload.dictionary.copy(
                words = listOf(payload.dictionary.words.first(), payload.dictionary.words.first())
            )
        )
        val duplicateError = assertThrows(BackupException::class.java) {
            BackupValidator.validate(duplicate)
        }
        assertEquals(BackupException.Reason.INVALID_CONTENT, duplicateError.reason)

        val unsafeUrl = payload.copy(
            settings = payload.settings.copy(baseUrl = "http://insecure.example/v1")
        )
        val urlError = assertThrows(BackupException::class.java) {
            BackupValidator.validate(unsafeUrl)
        }
        assertEquals(BackupException.Reason.INVALID_CONTENT, urlError.reason)
    }

    @Test
    fun validationEnforcesBoundsBeforeAnyRestore() {
        val payload = samplePayload()
        val oversizedWord = payload.copy(
            dictionary = payload.dictionary.copy(
                words = listOf(
                    payload.dictionary.words.first().copy(
                        word = "x".repeat(BackupPolicy.MAX_WORD_CHARS + 1)
                    )
                )
            )
        )
        val error = assertThrows(BackupException::class.java) {
            BackupValidator.validate(oversizedWord)
        }
        assertEquals(BackupException.Reason.INVALID_CONTENT, error.reason)
    }

    companion object {
        fun samplePayload() = BackupPayload(
            formatVersion = BackupPolicy.FORMAT_VERSION,
            appVersion = "1.0-test",
            createdAtEpochMillis = 1_700_000_000_000L,
            dictionary = DictionaryBackup(
                words = listOf(
                    WordBackup("مدرسه", "مدرسة", 4, 1_700_000_000_000L),
                    WordBackup("hello", "Hello", 2, 1_700_000_000_000L)
                ),
                bigrams = listOf(BigramBackup(7, "مدرسه", "hello", 3))
            ),
            clipboard = ClipboardBackup(
                listOf(
                    ClipboardEntryBackup("first line\nsecond line", pinned = true),
                    ClipboardEntryBackup("نص عربي", pinned = false)
                )
            ),
            settings = SettingsBackup(
                themeMode = "dark",
                haptics = false,
                showNumberRow = true,
                arabicNumerals = true,
                learningEnabled = false,
                suggestionsEnabled = true,
                aiToolsEnabled = false,
                clipboardQuickActionEnabled = true,
                autoProofreadEnabled = false,
                clipboardHistoryEnabled = true,
                heightPortraitDp = 300,
                heightLandscapeDp = 220,
                baseUrl = "https://example.com/v1",
                modelName = "model-test"
            )
        )
    }
}
