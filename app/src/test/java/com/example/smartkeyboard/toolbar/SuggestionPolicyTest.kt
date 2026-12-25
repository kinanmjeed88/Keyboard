package com.example.smartkeyboard.toolbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test
    fun clipboardPreviewShowsOneOrTwoWordsVerbatim() {
        assertEquals("كلمة", ClipboardPreviewPolicy.preview("كلمة"))
        assertEquals("كلمتان معاً", ClipboardPreviewPolicy.preview("كلمتان معاً"))
        assertEquals("", ClipboardPreviewPolicy.preview("  \n  "))
    }

    @Test
    fun clipboardPreviewTruncatesLongCopiesToTwoWordsWithEllipsis() {
        assertEquals(
            "جملة طويلة...",
            ClipboardPreviewPolicy.preview("جملة طويلة جداً لا تنتهي هنا")
        )
        assertEquals(
            "سطر أول...",
            ClipboardPreviewPolicy.preview("سطر أول\nوسطر ثانٍ يلي")
        )
    }

    @Test
    fun clipboardPreviewCapsASingleVeryLongToken() {
        val longToken = "x".repeat(80)
        val preview = ClipboardPreviewPolicy.preview(longToken)
        assertEquals(ClipboardPreviewPolicy.MAX_CHARS, preview.length)
        assertTrue(preview.endsWith("..."))
    }
}
