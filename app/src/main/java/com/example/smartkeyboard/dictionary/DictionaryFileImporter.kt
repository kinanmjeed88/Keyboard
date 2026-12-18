package com.example.smartkeyboard.dictionary

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.smartkeyboard.data.KeyboardDataEvents
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class DictionaryImportResult(
    val added: Int,
    val existing: Int,
    val duplicateLines: Int,
    val totalUnique: Int
)

/** User-selected SAF dictionary import with bounded input and atomic merge/read-back. */
class DictionaryFileImporter(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val database = DictionaryDatabase.get(context)

    suspend fun import(uri: Uri): DictionaryImportResult {
        val parsed = withContext(Dispatchers.IO) {
            val bytes = readBounded(uri)
            try {
                DictionaryFileParser.parse(bytes)
            } finally {
                bytes.fill(0)
            }
        }
        return importParsed(parsed)
    }

    /** Internal entry point also lets instrumented tests prove Room atomicity without a SAF fake. */
    internal suspend fun importParsed(parsed: ParsedDictionary): DictionaryImportResult =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            var added = 0
            var existing = 0
            try {
                database.withTransaction {
                    for (word in parsed.words) {
                        val before = database.wordDao().find(word.normalized)
                        val inserted = database.wordDao().insert(
                            WordEntity(
                                word = word.normalized,
                                count = 1,
                                lastUsed = now,
                                displayWord = word.display
                            )
                        )
                        if (inserted == -1L) existing++ else added++
                        database.wordDao().updateImportedDisplay(
                            word.normalized, word.display, now
                        )

                        val stored = database.wordDao().find(word.normalized)
                            ?: throw DictionaryFileException(
                                DictionaryFileException.Reason.IMPORT_FAILED
                            )
                        val expectedCount = before?.count ?: 1
                        if (stored.displayWord != word.display || stored.count != expectedCount) {
                            throw DictionaryFileException(
                                DictionaryFileException.Reason.IMPORT_FAILED
                            )
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: DictionaryFileException) {
                throw error
            } catch (error: Exception) {
                throw DictionaryFileException(
                    DictionaryFileException.Reason.IMPORT_FAILED, error
                )
            }

            // Subscribers reload only after Room has committed the complete verified merge.
            KeyboardDataEvents.notifyDataChanged()
            DictionaryImportResult(added, existing, parsed.duplicateLines, parsed.words.size)
        }

    private suspend fun readBounded(uri: Uri): ByteArray {
        val stream = try {
            resolver.openInputStream(uri)
                ?: throw DictionaryFileException(DictionaryFileException.Reason.IO_ERROR)
        } catch (error: DictionaryFileException) {
            throw error
        } catch (error: Exception) {
            throw DictionaryFileException(DictionaryFileException.Reason.IO_ERROR, error)
        }
        try {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                if (output.size() + count > DictionaryFileParser.MAX_FILE_BYTES) {
                    throw DictionaryFileException(
                        DictionaryFileException.Reason.FILE_TOO_LARGE
                    )
                }
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        } catch (error: CancellationException) {
            throw error
        } catch (error: DictionaryFileException) {
            throw error
        } catch (error: Exception) {
            throw DictionaryFileException(DictionaryFileException.Reason.IO_ERROR, error)
        } finally {
            try {
                stream.close()
            } catch (_: Exception) {
                // Preserve the parsed result or original I/O failure instead of close failure.
            }
        }
    }
}
