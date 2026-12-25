package com.example.smartkeyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyIndexTest {

    private fun entity(word: String, count: Int, displayWord: String = "") =
        WordEntity(word = word, count = count, lastUsed = 0L, displayWord = displayWord)

    @Test
    fun prefixSuggestionsUseDisplayFormsOrderedByCount() {
        val index = VocabularyIndex()
        index.build(
            listOf(
                entity("سلام", 3, "سلام"),
                entity("سلامة", 9, "سَلامة"),
                entity("سلك", 5, "سلك")
            )
        )
        assertEquals(listOf("سَلامة", "سلام"), index.prefixSuggestions("سلا", 8))
    }

    @Test
    fun buildReplacesPreviousVocabularyAtomically() {
        val index = VocabularyIndex()
        index.build(listOf(entity("كتاب", 4)))
        index.build(listOf(entity("قلم", 2)))
        assertTrue(index.prefixSuggestions("كت", 8).isEmpty())
        assertEquals(listOf("قلم"), index.prefixSuggestions("قل", 8))
    }

    @Test
    fun addOrIncrementLearnsNewWordsAndBumpsCounts() {
        val index = VocabularyIndex()
        index.build(listOf(entity("بيت", 1, "بيت")))
        index.addOrIncrement("بيت", "بَيت")
        index.addOrIncrement("بين", "بين")
        // Latest display spelling wins; the new word joins the trie immediately.
        assertEquals("بَيت", index.displayForm("بيت"))
        assertEquals(listOf("بَيت", "بين"), index.prefixSuggestions("بي", 8))
        val pool = index.fuzzyPool(typedLength = 3, maxDistance = 1)
        assertEquals(2, pool.first { it.first == "بيت" }.second)
        assertEquals(1, pool.first { it.first == "بين" }.second)
    }

    @Test
    fun fuzzyPoolCoversFullWordAndNearPrefixLengthsOnly() {
        val index = VocabularyIndex()
        index.build(
            listOf(
                entity("abc", 1),        // too short for typed length 5 ± 1
                entity("abcd", 1),       // full-word bucket (5 - 1)
                entity("abcde", 1),      // full-word bucket
                entity("abcdef", 1),     // full-word bucket (5 + 1) / prefix bucket
                entity("abcdefghijklm", 1), // prefix bucket (5 + 8)
                entity("abcdefghijklmn", 1) // beyond every bucket
            )
        )
        val poolWords = index.fuzzyPool(typedLength = 5, maxDistance = 1).map { it.first }.toSet()
        assertTrue("abcd" in poolWords)
        assertTrue("abcde" in poolWords)
        assertTrue("abcdefghijklm" in poolWords)
        assertTrue("abc" !in poolWords)
        assertTrue("abcdefghijklmn" !in poolWords)
    }

    @Test
    fun clearEmptiesEveryView() {
        val index = VocabularyIndex()
        index.build(listOf(entity("سلام", 3, "سلام")))
        index.clear()
        assertTrue(index.prefixSuggestions("س", 8).isEmpty())
        assertTrue(index.fuzzyPool(4, 1).isEmpty())
        assertEquals("سلام", index.displayForm("سلام"))
    }
}
