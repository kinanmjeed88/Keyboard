package com.example.smartkeyboard

import com.example.smartkeyboard.dictionary.ArabicNormalizer
import com.example.smartkeyboard.dictionary.Trie
import com.example.smartkeyboard.keyboard.Layouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutPolicyTest {
    @Test
    fun digitAndLetterSecondariesMatchReferenceKeys() {
        val rows = Layouts.buildRows(
            lang = Layouts.LANG_EN,
            pageLetters = true,
            showNumberRow = true,
            arabicNumerals = false,
            shift = false
        )
        assertEquals(listOf("¹", "½", "⅓", "¼", "⅛"), rows.first().first().secondaries)
        assertEquals(listOf("ⁿ", "∅"), rows.first().last().secondaries)
        val a = rows[2].first { it.output == "a" }
        assertTrue(a.secondaries.contains("á"))
        val space = rows.last().first { it.id == "space" }
        assertTrue(space.secondaries.isEmpty())
        val enter = rows.last().first { it.id == "enter" }
        assertTrue(enter.secondaries.isEmpty())
    }

    @Test
    fun arabicDiacriticsAndCapsAreExplicit() {
        val arabic = Layouts.buildRows(
            Layouts.LANG_AR, true, false, true, false
        )
        val space = arabic.last().first { it.id == "space" }
        assertTrue(space.secondaries.isEmpty())
        val period = arabic.last().first { it.id == "period" }
        assertTrue(period.secondaries.contains("ّ"))
        assertTrue(period.secondaries.contains("ْ"))
        assertEquals(7, period.secondaryColumns)

        val caps = Layouts.buildRows(
            lang = Layouts.LANG_EN,
            pageLetters = true,
            showNumberRow = false,
            arabicNumerals = false,
            shift = false,
            capsLock = true,
            enterLabel = "➤"
        )
        assertEquals("Q", caps.first().first().output)
        assertEquals("⇪", caps[2].first().label)
        assertEquals("➤", caps.last().last().label)
        assertFalse(caps.last().last().secondaries.isNotEmpty())
    }

    @Test
    fun normalizationDoesNotReplaceSurfaceSpelling() {
        val surface = ArabicNormalizer.surfaceWords("مدرسة، الإسلام! reader's")
        assertEquals(listOf("مدرسة", "الإسلام", "reader's"), surface)
        assertEquals("مدرسه", ArabicNormalizer.normalize("مدرسة"))
        assertEquals("الاسلام", ArabicNormalizer.normalize("الإسلام"))
        assertEquals("مدرسة", surface.first())
    }

    @Test
    fun oneLetterSurfaceTokenCannotFallbackToPreviousWord() {
        val text = "hello x "
        assertEquals(listOf("hello", "x"), ArabicNormalizer.surfaceWords(text))
        assertEquals(listOf("hello"), ArabicNormalizer.words(text))
        assertEquals("x", ArabicNormalizer.surfaceWords(text).last())
    }

    @Test
    fun trieReturnsNormalizedKeysForDisplayMapping() {
        val trie = Trie()
        trie.insert(ArabicNormalizer.normalize("مدرسة"), 2)
        trie.insert(ArabicNormalizer.normalize("مدرس"), 1)
        assertEquals(
            listOf("مدرسه", "مدرس"),
            trie.suggest(ArabicNormalizer.normalize("مد"), 4)
        )
    }
}
