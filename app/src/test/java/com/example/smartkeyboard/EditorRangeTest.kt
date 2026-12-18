package com.example.smartkeyboard

import com.example.smartkeyboard.ai.AiTask
import com.example.smartkeyboard.ai.AiTool
import com.example.smartkeyboard.ime.EditorRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditorRangeTest {
    @Test fun replyUsesEditorNotClipboard() {
        assertEquals(AiTask.Reply, AiTool.REPLY.toTask())
    }

    @Test fun reversedSelectionAndSurroundingText() {
        val text = "بسم الله الرحمن الرحيم"
        val end = 5 + text.length
        assertEquals(text, EditorRange.read(5, end, end, 5, text, { null }, { null }))
        assertEquals("[$text]", EditorRange.read(4, end + 1, 5, end, text, { "[" }, { "]" }))
    }

    @Test fun undoReadsInsertedRangeAfterCursorMoved() {
        assertEquals("abc", EditorRange.read(1, 4, 5, 5, null, { "abc!" }, { null }))
        assertEquals("abc", EditorRange.read(1, 4, 0, 0, null, { null }, { "!abc" }))
    }

    @Test fun staleEditorDataCannotVerifyRange() {
        assertNull(EditorRange.read(1, 4, 1, 4, null, { null }, { null }))
        assertNull(EditorRange.read(1, 4, 4, 4, null, { "ab" }, { null }))
    }
}
