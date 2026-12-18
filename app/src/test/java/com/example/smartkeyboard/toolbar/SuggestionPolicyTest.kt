package com.example.smartkeyboard.toolbar

import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionPolicyTest {
    @Test
    fun stripRetainsEightCleanDistinctWordsInsteadOfThree() {
        val result = SuggestionPolicy.sanitize(
            listOf(" one ", "", "two", "one", "three", "four", "five", "six", "seven", "eight", "nine")
        )
        assertEquals(
            listOf("one", "two", "three", "four", "five", "six", "seven", "eight"),
            result
        )
        assertEquals(8, SuggestionPolicy.MAX_SUGGESTIONS)
    }
}
