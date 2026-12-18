package com.example.smartkeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentEmojiPolicyTest {
    @Test
    fun firstUseHasAFullGridInsteadOfAnEmptyPlaceholder() {
        val visible = RecentEmojiPolicy.visible(emptyList())
        assertEquals(RecentEmojiPolicy.MAX_RECENT, visible.size)
        assertEquals(RecentEmojiPolicy.STARTER_EMOJIS, visible)
        assertTrue(visible.all { it.isNotBlank() })
    }

    @Test
    fun selectionIsDeduplicatedNewestFirstAndBounded() {
        val initial = (1..30).map { "e$it" }
        val updated = RecentEmojiPolicy.record(initial, "e10")
        assertEquals(RecentEmojiPolicy.MAX_RECENT, updated.size)
        assertEquals("e10", updated.first())
        assertEquals(1, updated.count { it == "e10" })
        assertFalse(updated.contains("e30"))

        val repeated = RecentEmojiPolicy.record(updated, "e10")
        assertEquals(updated, repeated)
    }

    @Test
    fun firstSelectionKeepsAFullUsefulGrid() {
        val updated = RecentEmojiPolicy.record(
            RecentEmojiPolicy.visible(emptyList()),
            "🚀"
        )
        assertEquals(RecentEmojiPolicy.MAX_RECENT, updated.size)
        assertEquals("🚀", updated.first())
        assertTrue(updated.contains("😀"))
        assertEquals(updated, RecentEmojiPolicy.visible(updated))
    }

    @Test
    fun storedListRoundTripRejectsBlankAndMultilineValues() {
        val stored = RecentEmojiPolicy.record(emptyList(), "😀").joinToString("\n")
        assertEquals(listOf("😀"), RecentEmojiPolicy.decode(stored))
        assertEquals(emptyList<String>(), RecentEmojiPolicy.decode(" \n\n"))
        assertEquals(emptyList<String>(), RecentEmojiPolicy.record(emptyList(), "bad\nvalue"))
        assertEquals(listOf("😀"), RecentEmojiPolicy.visible(listOf("😀")))
    }
}
