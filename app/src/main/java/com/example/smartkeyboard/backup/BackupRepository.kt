package com.example.smartkeyboard.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.AppSettingsSnapshot
import com.example.smartkeyboard.data.ClipboardStorage
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.data.SecurePrefsState
import com.example.smartkeyboard.dictionary.BigramEntity
import com.example.smartkeyboard.dictionary.DictionaryDatabase
import com.example.smartkeyboard.dictionary.WordEntity
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** SAF-based portable backup with authenticated input, bounded reads and verified writes. */
class BackupRepository(context: Context) {
    private val appContext = context.applicationContext
    private val secure = SecurePrefs(appContext)
    private val settings = AppSettings(appContext)
    private val database = DictionaryDatabase.get(appContext)

    suspend fun export(uri: Uri, password: String) = withContext(Dispatchers.IO) {
        val payload = createSnapshot()
        BackupValidator.validate(payload)
        val envelope = BackupCrypto.encrypt(payload, password)
        try {
            try {
                writeBytes(uri, envelope)
            } catch (error: CancellationException) {
                throw error
            } catch (error: BackupException) {
                throw error
            } catch (_: Exception) {
                throw BackupException(BackupException.Reason.IO_ERROR)
            }

            // A successful export must be readable back, not merely written without errors.
            try {
                val readBack = readBytes(uri)
                try {
                    val verified = BackupCrypto.decrypt(readBack, password)
                    BackupValidator.validate(verified)
                    if (verified != payload) exportVerificationFailed()
                } finally {
                    readBack.fill(0)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: BackupException) {
                if (error.reason == BackupException.Reason.EXPORT_VERIFICATION_FAILED) throw error
                throw BackupException(
                    BackupException.Reason.EXPORT_VERIFICATION_FAILED,
                    error
                )
            } catch (error: Exception) {
                throw BackupException(BackupException.Reason.EXPORT_VERIFICATION_FAILED, error)
            }
        } finally {
            envelope.fill(0)
        }
    }

    /** Decrypts, authenticates, parses and validates everything before returning a preview. */
    suspend fun read(uri: Uri, password: String): BackupPayload = withContext(Dispatchers.IO) {
        val envelope = try {
            readBytes(uri)
        } catch (error: BackupException) {
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            throw BackupException(BackupException.Reason.IO_ERROR)
        }
        try {
            val payload = BackupCrypto.decrypt(envelope, password)
            BackupValidator.validate(payload)
            payload
        } finally {
            envelope.fill(0)
        }
    }

    /**
     * Replace semantics are explicit. Room restore + read-back is one transaction; preferences
     * are synchronously committed and read back. Any failure triggers compensating rollback.
     */
    suspend fun restore(payload: BackupPayload) = withContext(Dispatchers.IO) {
        BackupValidator.validate(payload)
        ClipboardStorage.mutex.withLock {
            val previousDictionary = readDictionary()
            val previousSettings = settings.snapshot()
            val previousSecure = secure.captureState()
            val desiredSettings = payload.settings.toAppSettings()
            val desiredSecure = previousSecure.copy(
                historyEnabled = payload.settings.clipboardHistoryEnabled,
                clipData = BackupCodec.encodeClipboard(payload.clipboard.entries),
                baseUrl = payload.settings.baseUrl,
                modelName = payload.settings.modelName,
                heightPortraitDp = payload.settings.heightPortraitDp,
                heightLandscapeDp = payload.settings.heightLandscapeDp,
                // Never redirect an existing credential to an imported server.
                apiKey = if (payload.settings.baseUrl == previousSecure.baseUrl) {
                    previousSecure.apiKey
                } else {
                    ""
                }
            )
            var writeStarted = false
            try {
                withContext(NonCancellable) {
                    writeStarted = true
                    restoreDictionaryVerified(payload.dictionary)
                    if (!settings.restore(desiredSettings) || !secure.restoreState(desiredSecure)) {
                        verificationFailed()
                    }
                    if (settings.snapshot() != desiredSettings || secure.captureState() != desiredSecure) {
                        verificationFailed()
                    }
                }
            } catch (error: Throwable) {
                if (writeStarted) {
                    try {
                        withContext(NonCancellable) {
                            rollback(previousDictionary, previousSettings, previousSecure)
                        }
                    } catch (rollbackError: Throwable) {
                        error.addSuppressed(rollbackError)
                        BackupRestoreEvents.notifyDataChanged()
                        throw BackupException(
                            BackupException.Reason.RESTORE_ROLLBACK_FAILED,
                            rollbackError
                        )
                    }
                    BackupRestoreEvents.notifyDataChanged()
                }
                if (error is CancellationException) throw error
                if (error is BackupException &&
                    error.reason == BackupException.Reason.RESTORE_VERIFICATION_FAILED
                ) {
                    throw error
                }
                throw BackupException(BackupException.Reason.RESTORE_VERIFICATION_FAILED, error)
            }
            BackupRestoreEvents.notifyDataChanged()
        }
    }

    private suspend fun createSnapshot(): BackupPayload = ClipboardStorage.mutex.withLock {
        val secureState = secure.captureState()
        BackupPayload(
            formatVersion = BackupPolicy.FORMAT_VERSION,
            appVersion = readAppVersion(),
            createdAtEpochMillis = System.currentTimeMillis(),
            dictionary = readDictionary(),
            clipboard = ClipboardBackup(BackupCodec.decodeClipboard(secureState.clipData)),
            settings = SettingsBackup(
                themeMode = settings.themeMode,
                haptics = settings.haptics,
                showNumberRow = settings.showNumberRow,
                arabicNumerals = settings.arabicNumerals,
                learningEnabled = settings.learningEnabled,
                suggestionsEnabled = settings.suggestionsEnabled,
                aiToolsEnabled = settings.aiToolsEnabled,
                clipboardQuickActionEnabled = settings.clipboardQuickActionEnabled,
                autoProofreadEnabled = settings.autoProofreadEnabled,
                clipboardHistoryEnabled = secureState.historyEnabled,
                heightPortraitDp = secureState.heightPortraitDp,
                heightLandscapeDp = secureState.heightLandscapeDp,
                baseUrl = secureState.baseUrl,
                modelName = secureState.modelName
                // apiKey is intentionally absent from the portable format.
            )
        )
    }

    private fun readAppVersion(): String = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            .versionName?.take(64) ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }

    private suspend fun readDictionary(): DictionaryBackup {
        val words = database.wordDao().snapshot(BackupPolicy.MAX_WORDS + 1)
        val bigrams = database.bigramDao().snapshot(BackupPolicy.MAX_BIGRAMS + 1)
        if (words.size > BackupPolicy.MAX_WORDS || bigrams.size > BackupPolicy.MAX_BIGRAMS) {
            throw BackupException(BackupException.Reason.FILE_TOO_LARGE)
        }
        return DictionaryBackup(
            words = words.map {
                WordBackup(it.word, it.displayWord, it.count, it.lastUsed)
            },
            bigrams = bigrams.map {
                BigramBackup(it.id, it.prev, it.next, it.count)
            }
        )
    }

    private suspend fun restoreDictionaryVerified(expected: DictionaryBackup) {
        val canonical = expected.canonical()
        database.withTransaction {
            database.bigramDao().clear()
            database.wordDao().clear()
            database.wordDao().insertAll(canonical.words.map {
                WordEntity(it.word, it.count, it.lastUsed, it.displayWord)
            })
            database.bigramDao().insertAll(canonical.bigrams.map {
                BigramEntity(it.id, it.prev, it.next, it.count)
            })
            if (readDictionary() != canonical) verificationFailed()
        }
    }

    private suspend fun rollback(
        dictionary: DictionaryBackup,
        settingsState: AppSettingsSnapshot,
        secureState: SecurePrefsState
    ) {
        var failure: Throwable? = null
        try {
            restoreDictionaryVerified(dictionary)
        } catch (error: Throwable) {
            failure = error
        }
        try {
            if (!settings.restore(settingsState) || settings.snapshot() != settingsState) {
                throw BackupException(BackupException.Reason.RESTORE_VERIFICATION_FAILED)
            }
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        try {
            if (!secure.restoreState(secureState) || secure.captureState() != secureState) {
                throw BackupException(BackupException.Reason.RESTORE_VERIFICATION_FAILED)
            }
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure.addSuppressed(error)
        }
        failure?.let { throw it }
    }

    private fun SettingsBackup.toAppSettings() = AppSettingsSnapshot(
        themeMode = themeMode,
        haptics = haptics,
        showNumberRow = showNumberRow,
        arabicNumerals = arabicNumerals,
        learningEnabled = learningEnabled,
        suggestionsEnabled = suggestionsEnabled,
        aiToolsEnabled = aiToolsEnabled,
        clipboardQuickActionEnabled = clipboardQuickActionEnabled,
        autoProofreadEnabled = autoProofreadEnabled
    )

    private fun DictionaryBackup.canonical() = copy(
        words = words.sortedBy { it.word },
        bigrams = bigrams.sortedBy { it.id }
    )

    private fun readBytes(uri: Uri): ByteArray {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open backup")
        input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (count > BackupPolicy.MAX_FILE_BYTES - output.size()) {
                    throw BackupException(BackupException.Reason.FILE_TOO_LARGE)
                }
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
    }

    private fun writeBytes(uri: Uri, bytes: ByteArray) {
        val output = appContext.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Unable to open backup")
        BufferedOutputStream(output).use { stream ->
            stream.write(bytes)
            stream.flush()
        }
    }

    private fun verificationFailed(): Nothing =
        throw BackupException(BackupException.Reason.RESTORE_VERIFICATION_FAILED)

    companion object {
        const val MIME_TYPE = "application/octet-stream"
        const val FILE_EXTENSION = "skbackup"

        fun defaultFileName(): String {
            val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            return "smart-keyboard-$timestamp.$FILE_EXTENSION"
        }
    }
}

private fun exportVerificationFailed(): Nothing =
    throw BackupException(BackupException.Reason.EXPORT_VERIFICATION_FAILED)
