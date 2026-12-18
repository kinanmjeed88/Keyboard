package com.example.smartkeyboard.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {

    @Test
    fun roundTripIsPortableReadableUtf8JsonWithoutSecretsOrPassword() {
        val payload = samplePayload()
        val bytes = BackupCodec.encode(payload)
        val json = bytes.decodeToString()

        assertTrue(json.startsWith("{"))
        assertTrue(json.contains("مدرسة"))
        assertTrue(json.contains("clipboard"))
        assertFalse(json.contains("password"))
        assertFalse(json.contains("encrypted"))
        assertFalse(json.contains("apiKey"))
        assertFalse(json.contains("api_key"))
        assertFalse(json.contains("sk-must-never-be-exported"))
        assertEquals(payload, BackupCodec.decode(bytes))
        assertEquals("first line\nsecond line", payload.clipboard.entries.first().text)
    }

    @Test
    fun trailingBytesAndTruncatedJsonAreRejected() {
        val bytes = BackupCodec.encode(samplePayload())
        val trailingError = assertThrows(BackupException::class.java) {
            BackupCodec.decode(bytes + byteArrayOf(0))
        }
        assertEquals(BackupException.Reason.INVALID_FORMAT, trailingError.reason)

        val truncatedError = assertThrows(BackupException::class.java) {
            BackupCodec.decode(bytes.copyOf(bytes.size - 8))
        }
        assertEquals(BackupException.Reason.INVALID_FORMAT, truncatedError.reason)
    }

    @Test
    fun malformedUtf8UnknownFieldsAndOldVersionsAreRejected() {
        val utf8Error = assertThrows(BackupException::class.java) {
            BackupCodec.decode(byteArrayOf(0xC3.toByte(), 0x28))
        }
        assertEquals(BackupException.Reason.INVALID_FORMAT, utf8Error.reason)

        val json = BackupCodec.encode(samplePayload()).decodeToString()
        val unknown = json.replaceFirst("{", "{\"unexpected\":true,")
        val unknownError = assertThrows(BackupException::class.java) {
            BackupCodec.decode(unknown.encodeToByteArray())
        }
        assertEquals(BackupException.Reason.INVALID_FORMAT, unknownError.reason)

        val old = json.replace("\"formatVersion\":${BackupPolicy.FORMAT_VERSION}",
            "\"formatVersion\":1")
        val payload = BackupCodec.decode(old.encodeToByteArray())
        val versionError = assertThrows(BackupException::class.java) {
            BackupValidator.validate(payload)
        }
        assertEquals(BackupException.Reason.UNSUPPORTED_VERSION, versionError.reason)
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
