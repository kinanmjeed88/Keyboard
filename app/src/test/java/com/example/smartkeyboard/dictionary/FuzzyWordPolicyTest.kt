package com.example.smartkeyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyWordPolicyTest {

    private fun norm(text: String) = ArabicNormalizer.normalize(text)

    @Test
    fun learnedWordIsRecognizedFromNeighbourKeyTypo() {
        // «السجل» learned; typing «السحل» (ح instead of the neighbouring ج) must surface it.
        val candidates = listOf(norm("السجل") to 10, norm("سلام") to 3, norm("ساحر") to 7)
        val ranked = FuzzyWordPolicy.rank(norm("السحل"), candidates, 8)
        assertTrue(ranked.contains(norm("السجل")))
        assertTrue(FuzzyWordPolicy.areNeighbours('ج', 'ح'))
        assertFalse(FuzzyWordPolicy.areNeighbours('ج', 'ض'))
    }

    @Test
    fun neighbourTypoOutranksHigherCountNonNeighbour() {
        val candidates = listOf(norm("السجل") to 1, norm("السحر") to 99)
        val ranked = FuzzyWordPolicy.rank(norm("السحل"), candidates, 8)
        assertEquals(norm("السجل"), ranked.first())
    }

    @Test
    fun adjacentTranspositionIsOneEdit() {
        assertEquals(1, FuzzyWordPolicy.damerauDistance("abc", "acb", 5))
        assertEquals(3, FuzzyWordPolicy.damerauDistance("kitten", "sitting", 10))
        assertTrue(FuzzyWordPolicy.damerauDistance("abcdef", "xyzuvw", 1) > 1)
    }

    @Test
    fun thresholdsGrowWithTypedLength() {
        assertEquals(0, FuzzyWordPolicy.maxDistance(2))
        assertEquals(1, FuzzyWordPolicy.maxDistance(4))
        assertEquals(2, FuzzyWordPolicy.maxDistance(9))
        assertTrue(FuzzyWordPolicy.rank("سل", listOf("السجل" to 5), 4).isEmpty())
    }

    @Test
    fun longerWordMatchesByNearPrefixWhileStillTyping() {
        val scored = FuzzyWordPolicy.scored(
            norm("السحل"),
            listOf(norm("السجلات") to 4, norm("كتاب") to 9)
        )
        val match = scored.firstOrNull { it.word == norm("السجلات") }
        assertTrue(match != null)
        assertFalse(match!!.fullWord)
        assertEquals(1, match.distance)
    }

    @Test
    fun rankingFallsBackToLearnedCount() {
        // Both candidates are exactly one edit from the typed word, neither a neighbour
        // typo, so the more frequently learned word (بيتك) wins over بيت.
        val candidates = listOf(norm("بيت") to 5, norm("بيتك") to 9)
        val ranked = FuzzyWordPolicy.rank(norm("بيتت"), candidates, 8)
        assertEquals(listOf(norm("بيتك"), norm("بيت")), ranked)
    }

    @Test
    fun neighboursComeFromTheLiveLayoutRows() {
        // Horizontal neighbours in the Arabic top row and Latin row, plus a vertical
        // same-column pair (ض over ش), plus a normalized-row pair: ة normalizes to ه,
        // so ه is adjacent to و on the third Arabic row.
        assertTrue(FuzzyWordPolicy.areNeighbours('ض', 'ص'))
        assertTrue(FuzzyWordPolicy.areNeighbours('q', 'w'))
        assertTrue(FuzzyWordPolicy.areNeighbours('ض', 'ش'))
        assertTrue(FuzzyWordPolicy.areNeighbours('ه', 'و'))
        assertFalse(FuzzyWordPolicy.areNeighbours('ض', 'ج'))
    }

    @Test
    fun mergeAppendsFuzzyForShortTypedWords() {
        val merged = FuzzyWordPolicy.mergeSuggestions(
            exact = listOf("سلام"), fuzzy = listOf("سجل"), typedLength = 3, limit = 8
        )
        assertEquals(listOf("سلام", "سجل"), merged)
    }

    @Test
    fun mergeReservesSlotsForFuzzyOnLongerTypedWords() {
        val exact = (1..8).map { "exact$it" }
        val merged = FuzzyWordPolicy.mergeSuggestions(
            exact = exact, fuzzy = listOf("السجل", "السجلات"), typedLength = 5, limit = 8
        )
        assertEquals(8, merged.size)
        assertEquals(listOf("السجل", "السجلات"), merged.takeLast(2))
        assertEquals(exact.take(6), merged.take(6))
    }

    @Test
    fun mergeWithoutFuzzyReturnsExactAndRespectLimit() {
        assertEquals(
            listOf("one"),
            FuzzyWordPolicy.mergeSuggestions(listOf("one", "one", "two"), emptyList(), 6, 1)
        )
        assertEquals(
            listOf("corrected"),
            FuzzyWordPolicy.mergeSuggestions(listOf("exact"), listOf("corrected"), 6, 1)
        )
    }

    @Test
    fun hamzaCarriersUnifyWithPlainSpellings() {
        assertEquals(norm("مسوول"), norm("مسؤول"))
        assertEquals(norm("رييس"), norm("رئيس"))
    }
}
