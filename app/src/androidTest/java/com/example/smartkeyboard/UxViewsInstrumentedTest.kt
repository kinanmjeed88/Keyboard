package com.example.smartkeyboard

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.ime.ClipHistory
import com.example.smartkeyboard.ime.ClipPanel
import com.example.smartkeyboard.toolbar.AiPreviewCard
import com.example.smartkeyboard.toolbar.PanelNavigation
import com.example.smartkeyboard.toolbar.SuggestionToolbar
import com.example.smartkeyboard.toolbar.ToolPanel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UxViewsInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun suggestionStripShowsEightPlainWordsEvenWithClipboardChip() {
        instrumentation.runOnMainSync {
            val toolbar = SuggestionToolbar(context)
            toolbar.setSuggestions((1..12).map { "word$it" })
            val container = toolbar.findViewById<LinearLayout>(R.id.suggestions_chip_container)
            val secondary = toolbar.findViewById<LinearLayout>(R.id.suggestions_chip_container_secondary)
            assertEquals(8, container.childCount + secondary.childCount)
            val suggestionsRow = toolbar.findViewById<View>(R.id.suggestions_row)
            toolbar.setSuggestionStripVisible(false)
            assertEquals(View.GONE, suggestionsRow.visibility)
            assertEquals(View.GONE, toolbar.visibility)
            toolbar.setSuggestionStripVisible(true)
            assertEquals(View.VISIBLE, suggestionsRow.visibility)
            assertEquals(View.VISIBLE, toolbar.visibility)

            toolbar.setClipboardActionVisible(true, "new clip")
            assertEquals(9, container.childCount + secondary.childCount) // clipboard + eight suggestions
            val suggestionViews = (0 until container.childCount).map { container.getChildAt(it) } +
                (0 until secondary.childCount).map { secondary.getChildAt(it) }
            val suggestions = suggestionViews.filterIsInstance<TextView>()
            assertEquals((1..8).map { "word$it" }, suggestions.map { it.text.toString() })
            suggestions.forEach { suggestion ->
                assertFalse("Suggestions must not retain a decorative chip shape",
                    suggestion.background is GradientDrawable)
            }

            var dismissed = false
            toolbar.onClipboardDismiss = { dismissed = true }
            val hide = toolbar.findContentDescription(
                context.getString(R.string.clipboard_hide_description)
            )
            assertNotNull(hide)
            hide!!.performClick()
            assertTrue(dismissed)
        }
    }

    @Test
    fun collapsedSuggestionStripDoesNotReserveEmptyToolbarHeight() {
        instrumentation.runOnMainSync {
            val toolbar = SuggestionToolbar(context)
            val width = (360 * context.resources.displayMetrics.density).toInt()
            val height = (160 * context.resources.displayMetrics.density).toInt()
            fun measureHeight(): Int {
                toolbar.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
                )
                return toolbar.measuredHeight
            }
            val fullHeight = measureHeight()
            toolbar.setSuggestionStripVisible(false)
            val compactHeight = measureHeight()
            val collapsedDp = (fullHeight - compactHeight) / context.resources.displayMetrics.density
            assertTrue("Hiding suggestions should remove only the compact row", collapsedDp in 18f..28f)
        }
    }

    @Test
    fun resizeHandleIsCenteredInCompactSuggestionRowAndToolTilesHaveCircularIcons() {
        instrumentation.runOnMainSync {
            val toolbar = SuggestionToolbar(context)
            val row = toolbar.findViewById<View>(R.id.suggestions_row)
            assertEquals(23, row.layoutParams.height)
            val width = (360 * context.resources.displayMetrics.density).toInt()
            toolbar.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec((120 * context.resources.displayMetrics.density).toInt(), View.MeasureSpec.AT_MOST)
            )
            val handle = toolbar.findViewById<View>(R.id.keyboard_resize_handle)
            val strip = toolbar.findViewById<View>(R.id.suggestions_strip)
            val leftSuggestions = toolbar.findViewById<View>(R.id.suggestions_scroll_secondary)
            val rightSuggestions = toolbar.findViewById<View>(R.id.suggestions_scroll)
            assertNotNull(handle)
            assertEquals((40 * context.resources.displayMetrics.density).toInt(), handle.measuredWidth)
            assertEquals(leftSuggestions.measuredWidth, rightSuggestions.measuredWidth)
            assertEquals(strip.measuredWidth / 2, leftSuggestions.measuredWidth + handle.measuredWidth / 2)

            val panel = ToolPanel(context, "الأدوات", 3, listOf(
                ToolPanel.Action("أ", "إجراء", {}, icon = R.drawable.ic_kb_ai)
            )) {}
            val tile = panel.findContentDescription("إجراء")
            assertNotNull(tile)
            assertNull("Grid tiles must not have a square card background", tile!!.background)
            val icon = (tile as ViewGroup).getChildAt(0) as ImageView
            assertTrue(icon.background is GradientDrawable)
            assertEquals(GradientDrawable.OVAL, (icon.background as GradientDrawable).shape)
        }
    }

    @Test
    fun toolGridsKeepFiveOrSixActionsPerContinuousRow() {
        instrumentation.runOnMainSync {
            val actions = (1..12).map { index ->
                ToolPanel.Action("$index", "أداة $index", {}, group = "قسم $index")
            }
            val panel = ToolPanel(context, "أدوات", 3, actions) {}
            val scroll = panel.getChildAt(1) as android.widget.ScrollView
            val grid = scroll.getChildAt(0) as LinearLayout
            val columns = if (context.resources.configuration.screenWidthDp >= 390) 6 else 5
            assertEquals(12 / columns + if (12 % columns == 0) 0 else 1, grid.childCount)
            assertEquals(columns, (grid.getChildAt(0) as LinearLayout).childCount)
            assertNull(grid.findText("قسم 1"))
            val fullKeyboardHeight = (250 * context.resources.displayMetrics.density).toInt()
            panel.measure(
                View.MeasureSpec.makeMeasureSpec((360 * context.resources.displayMetrics.density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(fullKeyboardHeight, View.MeasureSpec.EXACTLY)
            )
            assertEquals(fullKeyboardHeight, panel.measuredHeight)
        }
    }

    @Test
    fun everyPanelHasAWorkingVisibleKeyboardReturnControl() {
        instrumentation.runOnMainSync {
            var toolClosed = false
            val tools = ToolPanel(context, "أدوات", 3, emptyList()) { toolClosed = true }
            tools.findViewById<View>(R.id.panel_back).performClick()
            assertTrue(toolClosed)

            val ime = LayoutInflater.from(context).inflate(R.layout.ime_layout, null)
            val emoji = ime.findViewById<View>(R.id.emoji_panel)
            var emojiClosed = false
            PanelNavigation.bind(emoji, "Emoji") { emojiClosed = true }
            emoji.findViewById<View>(R.id.panel_back).performClick()
            assertTrue(emojiClosed)

            val voice = LayoutInflater.from(context).inflate(R.layout.voice_panel, null)
            var voiceClosed = false
            PanelNavigation.bind(voice, "Voice") { voiceClosed = true }
            voice.findViewById<View>(R.id.panel_back).performClick()
            assertTrue(voiceClosed)

            val preview = AiPreviewCard(context)
            var previewClosed = false
            preview.onCancel = { previewClosed = true }
            preview.findViewById<View>(R.id.panel_back).performClick()
            assertTrue(previewClosed)

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
            val prefs = SecurePrefs(context)
            val history = ClipHistory(scope, prefs)
            var clipsClosed = false
            val clips = ClipPanel(context, history, prefs, {}, {}, { clipsClosed = true })
            clips.findViewById<View>(R.id.panel_back).performClick()
            assertTrue(clipsClosed)
            scope.cancel()
        }
    }

    @Test
    fun copyConfirmationNeverReplacesSuggestionsOrClipboardChip() {
        instrumentation.runOnMainSync {
            val toolbar = SuggestionToolbar(context)
            toolbar.setSuggestions(listOf("اقتراح"))
            toolbar.setClipboardActionVisible(true, "جملة تم نسخها")
            val container = toolbar.findViewById<LinearLayout>(R.id.suggestions_chip_container)
            val secondary = toolbar.findViewById<LinearLayout>(R.id.suggestions_chip_container_secondary)
            val childCount = container.childCount + secondary.childCount
            assertEquals(2, childCount)

            toolbar.showCopyConfirmation()

            assertEquals(View.VISIBLE, toolbar.findViewById<View>(R.id.suggestions_scroll).visibility)
            assertEquals(View.INVISIBLE, toolbar.findViewById<View>(R.id.toolbar_message).visibility)
            assertEquals(childCount, container.childCount + secondary.childCount)
        }
    }

    @Test
    fun toolPanelShowsCompactGroupedTilesWithAccessibleDetailsAndState() {
        instrumentation.runOnMainSync {
            var clicked = false
            val action = ToolPanel.Action(
                symbol = "AI",
                label = "ذكاء",
                run = { clicked = true },
                icon = R.drawable.ic_kb_ai,
                detail = "وصف الإجراء",
                group = "عام",
                selected = true
            )
            val panel = ToolPanel(context, "الأدوات", 4, listOf(action)) {}
            assertNull("Grid actions are stacked continuously without visual group breaks",
                panel.findText("عام"))
            assertNull("Descriptions stay available to accessibility, not visible in compact tiles",
                panel.findText("وصف الإجراء • مفعّل"))
            val row = panel.findContentDescription("ذكاء، وصف الإجراء، مفعّل")
            assertNotNull(row)
            row!!.performClick()
            assertTrue(clicked)
        }
    }

    private fun View.findText(value: String): TextView? {
        if (this is TextView && text?.toString() == value) return this
        if (this is ViewGroup) {
            for (index in 0 until childCount) {
                getChildAt(index).findText(value)?.let { return it }
            }
        }
        return null
    }

    private fun View.findContentDescription(description: String): View? {
        if (contentDescription?.toString() == description) return this
        if (this is ViewGroup) {
            for (index in 0 until childCount) {
                getChildAt(index).findContentDescription(description)?.let { return it }
            }
        }
        return null
    }
}
