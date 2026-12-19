package com.example.smartkeyboard

import com.example.smartkeyboard.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the drag-to-strip swap defaults: 8 strip slots, disjoint with the tools list. */
class StripOrderTest {
    @Test fun stripDefaultHasEightUniqueSlots() {
        val strip = AppSettings.DEFAULT_STRIP_ORDER.split(",")
        assertEquals(8, strip.size)
        assertEquals(strip.size, strip.toSet().size)
    }

    @Test fun stripAndToolsDefaultsAreDisjoint() {
        val strip = AppSettings.DEFAULT_STRIP_ORDER.split(",").toSet()
        val tools = AppSettings.DEFAULT_TOOLS_ORDER.split(",")
        assertEquals(tools.size, tools.toSet().size)
        assertTrue(tools.none { it in strip })
    }

    @Test fun defaultsCoverEverySwappableAction() {
        val all = (AppSettings.DEFAULT_STRIP_ORDER.split(",") +
            AppSettings.DEFAULT_TOOLS_ORDER.split(",")).toSet()
        assertEquals(
            setOf(
                "tools", "emoji", "voice", "copy", "language", "paste", "proof", "ai",
                "settings", "translate", "select_all", "cut", "undo", "redo",
                "number_row", "numerals", "haptics", "learning", "suggestions",
                "ai_enabled", "clipboard_quick", "auto_proofread"
            ),
            all
        )
    }
}
