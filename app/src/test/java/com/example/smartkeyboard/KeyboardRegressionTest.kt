package com.example.smartkeyboard

import com.example.smartkeyboard.ai.ChatEndpoint
import com.example.smartkeyboard.keyboard.Layouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardRegressionTest {
    @Test fun physicalRowsAndControls() {
        val rows = Layouts.buildRows("ar", true, true, true, false)
        assertEquals(listOf("page", "comma", "lang", "space", "period", "enter"), rows.last().map { it.id })
        assertEquals("شسيبلاتنمكط", rows[2].joinToString("") { it.output })
        assertEquals("١٢٣٤٥٦٧٨٩٠", rows.first().joinToString("") { it.output })
        assertEquals("ضصثقفغعهخحج", rows[1].joinToString("") { it.output })
        assertEquals("ذءؤرىةوزظد", rows[3].dropLast(1).joinToString("") { it.output })
        for (lang in listOf("ar", "en")) for (letters in listOf(true, false)) {
            val layout = Layouts.buildRows(lang, letters, true, true, false)
            assertEquals("backspace", layout[3].last().id)
            assertEquals(rows.last().map { it.id }, layout.last().map { it.id })
        }
    }

    @Test fun detectsOnlyDistinctProviderPrefixes() {
        assertEquals("https://integrate.api.nvidia.com/v1", ChatEndpoint.detectBaseUrl("Bearer nvapi-test"))
        assertEquals("https://openrouter.ai/api/v1", ChatEndpoint.detectBaseUrl("sk-or-v1-test"))
        assertEquals("https://api.groq.com/openai/v1", ChatEndpoint.detectBaseUrl("gsk_test"))
        assertEquals("https://api.openai.com/v1", ChatEndpoint.detectBaseUrl("sk-proj-test"))
        assertNull(ChatEndpoint.detectBaseUrl("sk-ambiguous"))
        assertNull(ChatEndpoint.detectBaseUrl(""))
    }

    @Test fun chatConfiguration() {
        assertEquals("test-token", ChatEndpoint.token(" Bearer test-token\u200f "))
        val host = "https://integrate.api.nvidia.com"
        val endpoint = "$host/v1/chat/completions"
        for (url in listOf(host, "$host/v1/", endpoint)) {
            assertEquals(endpoint, ChatEndpoint.resolve(url))
            assertEquals("$host/v1/models", ChatEndpoint.models(url))
        }
        assertEquals("meta/llama", ChatEndpoint.model(" meta / llama "))
        assertNull(ChatEndpoint.resolve("http://example.org"))
        assertNull(ChatEndpoint.resolve("https://example.org/?key=x"))
    }
}
