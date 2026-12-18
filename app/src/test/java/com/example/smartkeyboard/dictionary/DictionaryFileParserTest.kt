package com.example.smartkeyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DictionaryFileParserTest {
    @Test
    fun utf8BomCrlfBlanksAndNormalizedDuplicatesAreHandled() {
        val parsed = DictionaryFileParser.parse(
            "\uFEFFمدرسة\r\n\r\nHello\nمدرسه\nمدرسة\n".encodeToByteArray()
        )
        assertEquals(
            listOf(
                DictionaryWord("مدرسه", "مدرسة"),
                DictionaryWord("hello", "Hello")
            ),
            parsed.words
        )
        assertEquals(2, parsed.duplicateLines)
    }

    @Test
    fun singleLetterWordsAreValidDictionaryEntries() {
        val parsed = DictionaryFileParser.parse("I\na\n".encodeToByteArray())
        assertEquals(listOf("i", "a"), parsed.words.map { it.normalized })
    }

    @Test
    fun multipleWordsPunctuationAndEmptyFilesAreRejected() {
        for (text in listOf("two words", "hello,", "---", " \n\r\n")) {
            val error = assertThrows(DictionaryFileException::class.java) {
                DictionaryFileParser.parse(text.encodeToByteArray())
            }
            val expected = if (text.isBlank()) {
                DictionaryFileException.Reason.EMPTY
            } else {
                DictionaryFileException.Reason.INVALID_FORMAT
            }
            assertEquals(expected, error.reason)
        }
    }

    @Test
    fun malformedUtf8AndOversizedWordsAreRejected() {
        val encodingError = assertThrows(DictionaryFileException::class.java) {
            DictionaryFileParser.parse(byteArrayOf(0xC3.toByte(), 0x28))
        }
        assertEquals(DictionaryFileException.Reason.INVALID_FORMAT, encodingError.reason)

        val sizeError = assertThrows(DictionaryFileException::class.java) {
            DictionaryFileParser.parse("x".repeat(DictionaryFileParser.MAX_WORD_CHARS + 1)
                .encodeToByteArray())
        }
        assertEquals(DictionaryFileException.Reason.INVALID_FORMAT, sizeError.reason)
    }

    @Test
    fun lineBoundIsEnforcedBeforeImport() {
        val input = "\n".repeat(DictionaryFileParser.MAX_LINES + 1).encodeToByteArray()
        val error = assertThrows(DictionaryFileException::class.java) {
            DictionaryFileParser.parse(input)
        }
        assertEquals(DictionaryFileException.Reason.FILE_TOO_LARGE, error.reason)
    }
}
