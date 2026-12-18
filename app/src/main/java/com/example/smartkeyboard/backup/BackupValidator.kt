package com.example.smartkeyboard.backup

import java.net.URI
import java.net.URISyntaxException

/** Validates the complete payload before any persistent state is changed. */
object BackupValidator {
    fun validate(payload: BackupPayload) {
        if (payload.formatVersion != BackupPolicy.FORMAT_VERSION) {
            throw BackupException(BackupException.Reason.UNSUPPORTED_VERSION)
        }
        requireText(payload.appVersion, 64, allowBlank = false)
        if (payload.createdAtEpochMillis < 0L) invalid()
        validateDictionary(payload.dictionary)
        validateClipboard(payload.clipboard)
        validateSettings(payload.settings)
    }

    private fun validateDictionary(dictionary: DictionaryBackup) {
        if (dictionary.words.size > BackupPolicy.MAX_WORDS ||
            dictionary.bigrams.size > BackupPolicy.MAX_BIGRAMS
        ) {
            throw BackupException(BackupException.Reason.FILE_TOO_LARGE)
        }

        val words = HashSet<String>(dictionary.words.size)
        dictionary.words.forEach { word ->
            requireText(word.word, BackupPolicy.MAX_WORD_CHARS, allowBlank = false)
            requireText(word.displayWord, BackupPolicy.MAX_WORD_CHARS, allowBlank = true)
            requireCount(word.count)
            if (word.lastUsed < 0L || !words.add(word.word)) invalid()
        }

        val ids = HashSet<Long>(dictionary.bigrams.size)
        val pairs = HashSet<Pair<String, String>>(dictionary.bigrams.size)
        dictionary.bigrams.forEach { bigram ->
            requireText(bigram.prev, BackupPolicy.MAX_WORD_CHARS, allowBlank = false)
            requireText(bigram.next, BackupPolicy.MAX_WORD_CHARS, allowBlank = false)
            requireCount(bigram.count)
            if (bigram.id <= 0L || !ids.add(bigram.id) ||
                !pairs.add(bigram.prev to bigram.next)
            ) {
                invalid()
            }
        }
    }

    private fun validateClipboard(clipboard: ClipboardBackup) {
        if (clipboard.entries.size > BackupPolicy.MAX_CLIPS) {
            throw BackupException(BackupException.Reason.FILE_TOO_LARGE)
        }
        var totalCharacters = 0L
        clipboard.entries.forEach { entry ->
            requireText(
                entry.text,
                BackupPolicy.MAX_CLIP_CHARS,
                allowBlank = false,
                allowControls = true
            )
            totalCharacters += entry.text.length
            if (totalCharacters > BackupPolicy.MAX_TOTAL_CLIP_CHARS) {
                throw BackupException(BackupException.Reason.FILE_TOO_LARGE)
            }
        }
    }

    private fun validateSettings(settings: SettingsBackup) {
        if (settings.themeMode !in setOf("auto", "light", "dark") ||
            settings.heightPortraitDp !in 180..420 ||
            settings.heightLandscapeDp !in 180..420
        ) {
            invalid()
        }
        requireText(settings.modelName, 256, allowBlank = true)
        validateBaseUrl(settings.baseUrl)
    }

    private fun validateBaseUrl(value: String) {
        requireText(value, 2_048, allowBlank = true)
        if (value.isBlank()) return
        try {
            val uri = URI(value)
            if (uri.scheme != "https" || uri.rawAuthority.isNullOrBlank() ||
                uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null
            ) {
                invalid()
            }
        } catch (_: URISyntaxException) {
            invalid()
        }
    }

    private fun requireText(
        value: String,
        maximumLength: Int,
        allowBlank: Boolean,
        allowControls: Boolean = false
    ) {
        if (value.length > maximumLength || (!allowBlank && value.isBlank()) ||
            (!allowControls && value.any { it.isISOControl() })
        ) {
            invalid()
        }
    }

    private fun requireCount(count: Int) {
        if (count <= 0 || count == Int.MAX_VALUE) invalid()
    }

    private fun invalid(): Nothing =
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
}
