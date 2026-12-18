package com.example.smartkeyboard.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiWritingToolsTest {
    @Test
    fun writingTasksAreDistinctAndScopedToTheIme() {
        assertEquals(AiTask.Proofread, AiTool.PROOFREAD.toTask())
        assertEquals(AiTask.Reply, AiTool.REPLY.toTask())
        assertEquals(AiTask.ReplyToClipboard, AiTool.CLIPBOARD_REPLY.toTask())
        assertEquals(AiTask.Paraphrase, AiTool.PARAPHRASE.toTask())
        assertEquals(AiTask.Shorten, AiTool.SHORTEN.toTask())
        assertEquals(AiTask.Lengthen, AiTool.LENGTHEN.toTask())
        assertEquals(AiTask.Enrich, AiTool.ENRICH.toTask())
        assertEquals(AiTask.ChangeTone("ودية"), AiTool.TONE.toTask("ودية"))
        assertEquals(AiTask.Translate("الفرنسية"), AiTool.TRANSLATE.toTask("الفرنسية"))
        assertTrue(AiTask.ChangeTone("ودية").systemPrompt().contains("ودية"))
        assertTrue(AiTask.Translate("الفرنسية").systemPrompt().contains("الفرنسية"))
        assertTrue(TONE_PRESETS.keys.containsAll(
            setOf("رسمية", "ودية", "تسويقية", "فصيحة مبسطة")
        ))
    }

    @Test
    fun standaloneApplicationFeaturesAreNotImeTools() {
        val names = AiTool.entries.map { it.name }.toSet()
        assertFalse(names.any { it in setOf("CHAT", "PDF", "YOUTUBE", "IMAGE", "TRAVEL", "STORE", "SUBSCRIPTION") })
        assertTrue(names.containsAll(
            setOf(
                "PROOFREAD", "REPLY", "CLIPBOARD_REPLY", "PARAPHRASE",
                "SHORTEN", "LENGTHEN", "ENRICH", "TONE", "TRANSLATE"
            )
        ))
    }
}
