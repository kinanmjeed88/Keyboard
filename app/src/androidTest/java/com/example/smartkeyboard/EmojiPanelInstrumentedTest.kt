package com.example.smartkeyboard

import android.content.Context
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.smartkeyboard.ime.EmojiController
import com.example.smartkeyboard.ime.KeyboardRecentEmojiProvider
import com.example.smartkeyboard.ime.RecentEmojiPolicy
import com.example.smartkeyboard.ui.SettingsActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmojiPanelInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun newController() = EmojiController(
        onEmojiPicked = {},
        onBeforeShow = {},
        onVisibilityChanged = {},
        keyboardView = { null }
    )

    @Test
    fun pickerUsesReferenceSizedColumnsAndProviderSurvivesReload() {
        val prefs = context.getSharedPreferences("keyboard_emoji_recents", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        try {
            var container: FrameLayout? = null
            instrumentation.runOnMainSync {
                val ime = LayoutInflater.from(context).inflate(R.layout.ime_layout, null)
                container = ime.findViewById(R.id.emoji_picker_container)
            }
            val controller = newController()
            instrumentation.runOnMainSync {
                controller.setTargetsForTest(checkNotNull(container))
                controller.ensurePicker()
            }
            val picker = awaitEmojiPicker(controller)
            assertEquals(8, picker.emojiGridColumns)

            val provider = KeyboardRecentEmojiProvider(context)
            assertEquals(
                RecentEmojiPolicy.STARTER_EMOJIS,
                runBlocking { provider.getRecentEmojiList() }
            )
            provider.recordSelection("🚀")
            val reloaded = KeyboardRecentEmojiProvider(context)
            val visible = runBlocking { reloaded.getRecentEmojiList() }
            assertEquals(listOf("🚀"), visible)
            assertFalse(visible.contains("😀"))
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test
    fun controllerRebuildsEmojiContentAfterThePickerHasARealLayout() {
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        try {
            val controller = newController()
            scenario.onActivity { activity ->
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                val root = LayoutInflater.from(activity).inflate(R.layout.ime_layout, content, false)
                val container = root.findViewById<FrameLayout>(R.id.emoji_picker_container)
                val panel = root.findViewById<View>(R.id.emoji_panel)
                panel.visibility = View.VISIBLE
                content.addView(root)
                controller.setTargetsForTest(container, panel)
                controller.ensurePicker()
            }
            val picker = awaitEmojiPicker(controller)
            awaitPickerState(picker, "initial emoji layout") {
                it.childCount > 0 && it.width > 0 && it.height > 0
            }

            lateinit var previousContent: View
            scenario.onActivity {
                previousContent = picker.getChildAt(0)
                controller.refreshGridAfterLayout()
            }
            awaitPickerState(picker, "emoji adapter refresh") {
                it.childCount > 0 && it.getChildAt(0) !== previousContent
            }

            scenario.onActivity {
                assertTrue(picker.width > 0)
                assertTrue(picker.height > 0)
                assertNotSame(previousContent, picker.getChildAt(0))
            }
        } finally {
            scenario.close()
        }
    }

    private fun awaitEmojiPicker(controller: EmojiController): EmojiPickerView {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            var picker: EmojiPickerView? = null
            instrumentation.runOnMainSync { picker = controller.emojiPicker }
            picker?.let { return it }
            SystemClock.sleep(50)
        }
        throw AssertionError("Timed out waiting for emoji picker creation")
    }

    private fun awaitPickerState(
        picker: EmojiPickerView,
        description: String,
        predicate: (EmojiPickerView) -> Boolean
    ) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync()
            var ready = false
            instrumentation.runOnMainSync { ready = predicate(picker) }
            if (ready) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Timed out waiting for $description")
    }
}
