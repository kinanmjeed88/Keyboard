package com.example.smartkeyboard.backup

import kotlinx.serialization.Serializable

/** Portable, logical snapshot. Secret API keys are deliberately not part of this format. */
@Serializable
data class BackupPayload(
    val formatVersion: Int,
    val appVersion: String,
    val createdAtEpochMillis: Long,
    val dictionary: DictionaryBackup,
    val clipboard: ClipboardBackup,
    val settings: SettingsBackup
)

@Serializable
data class DictionaryBackup(
    val words: List<WordBackup>,
    val bigrams: List<BigramBackup>
)

@Serializable
data class WordBackup(
    val word: String,
    val displayWord: String,
    val count: Int,
    val lastUsed: Long
)

@Serializable
data class BigramBackup(
    val id: Long,
    val prev: String,
    val next: String,
    val count: Int
)

@Serializable
data class ClipboardBackup(
    val entries: List<ClipboardEntryBackup>
)

@Serializable
data class ClipboardEntryBackup(
    val text: String,
    val pinned: Boolean = false
)

@Serializable
data class SettingsBackup(
    val themeMode: String,
    val haptics: Boolean,
    val showNumberRow: Boolean,
    val arabicNumerals: Boolean,
    val learningEnabled: Boolean,
    val suggestionsEnabled: Boolean,
    val aiToolsEnabled: Boolean,
    val clipboardQuickActionEnabled: Boolean,
    val autoProofreadEnabled: Boolean,
    val clipboardHistoryEnabled: Boolean,
    val heightPortraitDp: Int,
    val heightLandscapeDp: Int,
    val baseUrl: String,
    val modelName: String
)

object BackupPolicy {
    const val FORMAT_VERSION = 1
    const val MIN_PASSWORD_LENGTH = 12
    const val MAX_PASSWORD_LENGTH = 256
    const val MAX_FILE_BYTES = 32 * 1024 * 1024
    const val MAX_WORDS = 20_000
    const val MAX_BIGRAMS = 50_000
    const val MAX_CLIPS = 250
    const val MAX_WORD_CHARS = 128
    const val MAX_CLIP_CHARS = 20_000
    const val MAX_TOTAL_CLIP_CHARS = 1_000_000
    const val PBKDF2_ITERATIONS = 310_000
    const val SALT_BYTES = 16
    const val IV_BYTES = 12
    const val GCM_TAG_BITS = 128
}
