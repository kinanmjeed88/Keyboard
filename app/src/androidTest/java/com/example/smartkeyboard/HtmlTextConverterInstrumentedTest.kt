package com.example.smartkeyboard

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.smartkeyboard.ime.HtmlTextConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HtmlTextConverterInstrumentedTest {

    @Test
    fun platformParserStripsTagsAndDecodesEntities() {
        val plain = HtmlTextConverter.toPlainText(
            "<p>Hello <b>world</b> &amp; friends &#8212; ok</p>"
        )
        assertTrue(plain.contains("Hello"))
        assertTrue(plain.contains("world"))
        assertTrue(plain.contains("& friends"))
        assertTrue(plain.contains("—"))
        assertTrue(plain.contains("ok"))
    }

    @Test
    fun lineBreaksBecomeNewlines() {
        val plain = HtmlTextConverter.toPlainText("first<br>second")
        assertEquals("first\nsecond", plain)
    }

    @Test
    fun blankHtmlYieldsBlankText() {
        assertEquals("", HtmlTextConverter.toPlainText(""))
        assertEquals("", HtmlTextConverter.toPlainText("   "))
    }
}
