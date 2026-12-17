package com.example.smartkeyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات وحدة للتطبيع العربي — توصية الوثيقة §9.
 * السياسة موثقة في تعليق ArabicNormalizer.
 */
class ArabicNormalizerTest {

    @Test
    fun `unifies alef variants`() {
        assertEquals("اكتب", ArabicNormalizer.normalize("أكتب"))
        assertEquals("اكتب", ArabicNormalizer.normalize("إكتب"))
        assertEquals("اكتب", ArabicNormalizer.normalize("آكتب"))
    }

    @Test
    fun `strips tashkeel and tatweel`() {
        assertEquals("كتاب", ArabicNormalizer.normalize("كِتَاب"))
        assertEquals("محمد", ArabicNormalizer.normalize("مُحَمَّد"))
        assertEquals("سلام", ArabicNormalizer.normalize("سـلام"))
    }

    @Test
    fun `normalizes ya and marbuta`() {
        assertEquals("علي", ArabicNormalizer.normalize("على"))
        assertEquals("مدرسه", ArabicNormalizer.normalize("مدرسة"))
    }

    @Test
    fun `converts arabic-indic digits to ascii`() {
        assertEquals("123", ArabicNormalizer.normalize("١٢٣"))
        assertEquals("456", ArabicNormalizer.normalize("۴۵۶"))
    }

    @Test
    fun `lowercases latin letters`() {
        assertEquals("hello", ArabicNormalizer.normalize("HeLLo"))
    }

    @Test
    fun `same normalized form for different spellings`() {
        assertEquals(
            ArabicNormalizer.normalize("أحمد"),
            ArabicNormalizer.normalize("احمد")
        )
        assertEquals(
            ArabicNormalizer.normalize("الى"),
            ArabicNormalizer.normalize("إلى")
        )
    }

    @Test
    fun `words extraction filters short tokens`() {
        val words = ArabicNormalizer.words("في البيت الكبير جدا")
        assertTrue(words.contains("البيت"))
        assertTrue(words.none { it.length < 2 })
    }
}
