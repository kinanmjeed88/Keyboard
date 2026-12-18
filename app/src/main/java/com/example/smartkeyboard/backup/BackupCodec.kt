package com.example.smartkeyboard.backup

import kotlinx.serialization.ExperimentalSerializationApi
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

    @OptIn(ExperimentalSerializationApi::class)
    fun encode(payload: BackupPayload): ByteArray = try {
        json.encodeToByteArray(BackupPayload.serializer(), payload)
    } catch (_: Exception) {
        throw BackupException(BackupException.Reason.INVALID_CONTENT)
    }

    @OptIn(ExperimentalSerializationApi::class)
    fun decode(bytes: ByteArray): BackupPayload = try {
        json.decodeFromByteArray(BackupPayload.serializer(), bytes)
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
