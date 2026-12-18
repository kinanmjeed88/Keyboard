package com.example.smartkeyboard.backup

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Strict, versioned, unencrypted UTF-8 JSON representation. */
object BackupCodec {
    private val json = Json {
        ignoreUnknownKeys = false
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
        val utf8 = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
        json.decodeFromString(BackupPayload.serializer(), utf8)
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
