package com.example.smartkeyboard.dictionary

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

class DictionaryFileException(
    val reason: Reason,
    cause: Throwable? = null
) : Exception(reason.name, cause) {
    enum class Reason {
        INVALID_FORMAT,
        FILE_TOO_LARGE,
        EMPTY,
        IO_ERROR,
        IMPORT_FAILED
    }
}

data class DictionaryWord(val normalized: String, val display: String)
data class ParsedDictionary(val words: List<DictionaryWord>, val duplicateLines: Int)

/** Strict UTF-8, one surface word per line; blanks are ignored and duplicates are merged. */
object DictionaryFileParser {
    const val MAX_FILE_BYTES = 16 * 1024 * 1024
    const val MAX_LINES = 100_000
    const val MAX_WORD_CHARS = 128
    const val MAX_UNIQUE_WORDS = 50_000

    fun parse(bytes: ByteArray): ParsedDictionary {
        if (bytes.size > MAX_FILE_BYTES) {
            throw DictionaryFileException(DictionaryFileException.Reason.FILE_TOO_LARGE)
        }
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
                .removePrefix("\uFEFF")
        } catch (error: CharacterCodingException) {
            throw DictionaryFileException(
                DictionaryFileException.Reason.INVALID_FORMAT, error
            )
        }

        val words = ArrayList<DictionaryWord>()
        val seen = HashSet<String>()
        var duplicateLines = 0
        var lineNumber = 0
        for (rawLine in text.lineSequence()) {
            lineNumber++
            if (lineNumber > MAX_LINES) {
                throw DictionaryFileException(DictionaryFileException.Reason.FILE_TOO_LARGE)
            }
            val surface = rawLine.trim()
            if (surface.isEmpty()) continue
            val tokens = ArabicNormalizer.surfaceWords(surface)
            val normalized = ArabicNormalizer.normalize(surface)
            if (surface.length > MAX_WORD_CHARS || normalized.length > MAX_WORD_CHARS ||
                tokens.size != 1 || tokens[0] != surface ||
                normalized.none { it.isLetter() }
            ) {
                throw DictionaryFileException(DictionaryFileException.Reason.INVALID_FORMAT)
            }
            if (!seen.add(normalized)) {
                duplicateLines++
                continue
            }
            if (words.size >= MAX_UNIQUE_WORDS) {
                throw DictionaryFileException(DictionaryFileException.Reason.FILE_TOO_LARGE)
            }
            words.add(DictionaryWord(normalized, surface))
        }
        if (words.isEmpty()) {
            throw DictionaryFileException(DictionaryFileException.Reason.EMPTY)
        }
        return ParsedDictionary(words, duplicateLines)
    }
}
