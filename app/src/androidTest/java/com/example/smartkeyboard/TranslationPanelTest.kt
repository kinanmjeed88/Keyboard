package com.example.smartkeyboard

import android.view.View
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.smartkeyboard.ai.TRANSLATE_LANGUAGES
import com.example.smartkeyboard.toolbar.ToolPanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TranslationPanelTest {
    @Test fun arabicTargetIsClickableWithoutAnEditorOrPopup() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            var selected = ""
            val panel = ToolPanel(instrumentation.targetContext, "ترجمة", 3,
                TRANSLATE_LANGUAGES.map { (code, name) ->
                    ToolPanel.Action(code, name, run = { selected = name })
                }, {})
            val matches = ArrayList<View>()
            panel.findViewsWithText(matches, "العربية", View.FIND_VIEWS_WITH_TEXT)
            val label = matches.filterIsInstance<TextView>().single()
            assertTrue((label.parent as View).performClick())
            assertEquals("العربية", selected)
        }
    }
}
