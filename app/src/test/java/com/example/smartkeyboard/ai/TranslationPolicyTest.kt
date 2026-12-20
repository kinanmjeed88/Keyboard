package com.example.smartkeyboard.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationPolicyTest {
    @Test
    fun filtersByArabicNameOrIsoCode() {
        val byArabic = TranslationPolicy.filterLanguages("الفرن")
        assertEquals(listOf("FR" to "الفرنسية"), byArabic)

        val byCode = TranslationPolicy.filterLanguages("ja")
        assertEquals(listOf("JA" to "اليابانية"), byCode)

        assertEquals(TRANSLATE_LANGUAGES.size, TranslationPolicy.filterLanguages("   ").size)
        assertTrue(TranslationPolicy.filterLanguages("zzzz").isEmpty())
    }

    @Test
    fun recentLanguagesDeduplicateMoveToFrontAndRespectLimit() {
        var recent = emptyList<String>()
        listOf("en", "FR", "DE", "IT", "ES", "TR", "fr", "UNKNOWN").forEach { code ->
            recent = TranslationPolicy.recordRecent(recent, code)
        }
        assertEquals(listOf("FR", "TR", "ES", "IT", "DE"), recent)

        val (pinned, rest) = TranslationPolicy.orderedLanguages(recent)
        assertEquals(recent, pinned.map { it.first })
        assertTrue(rest.none { (code, _) -> code in recent })
        assertEquals(TRANSLATE_LANGUAGES.size, pinned.size + rest.size)
    }

    @Test
    fun translateTaskIncludesExplicitSourceLanguageOnlyWhenSelected() {
        val auto = TranslationPolicy.buildTask(TranslationPolicy.AUTO_DETECT_SOURCE, "الإنجليزية")
        assertEquals("", auto.sourceLanguage)
        assertFalse(auto.systemPrompt().contains("من لغة:"))
        assertTrue(auto.systemPrompt().contains("الإنجليزية"))

        val explicit = TranslationPolicy.buildTask("العربية", "الفرنسية")
        assertEquals("العربية", explicit.sourceLanguage)
        assertTrue(explicit.systemPrompt().contains("من لغة: العربية"))
        assertTrue(explicit.systemPrompt().contains("إلى لغة: الفرنسية"))
    }
}
