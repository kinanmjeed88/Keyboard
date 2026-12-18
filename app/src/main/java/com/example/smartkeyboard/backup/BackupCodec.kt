package com.example.smartkeyboard.backup

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Strict, versioned JSON representation; unknown fields are ignored only within version 1. */
object BackupCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = false
    }

    fun encode(payload: BackupPayload): ByteArray = try {
        json.encodeToString(BackupPayload.serializer(), payload).encodeToByteArray()
    } catch (_: Exception) {
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
    }

    fun decode(bytes: ByteArray): BackupPayload = try {
        json.decodeFromString(BackupPayload.serializer(), bytes.decodeToString())
    } catch (_: Exception) {
        throw BackupException(BackupException.Reason.INVALID_FORMAT)
    }

    fun decodeClipboard(raw: String): List<ClipboardEntryBackup> = try {
        json.decodeFromString(ListSerializer(ClipboardEntryBackup.serializer()), raw)
    } catch (_: Exception) {
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
    }

    fun encodeClipboard(entries: List<ClipboardEntryBackup>): String = try {
        json.encodeToString(ListSerializer(ClipboardEntryBackup.serializer()), entries)
    } catch (_: Exception) {
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
    }
}
