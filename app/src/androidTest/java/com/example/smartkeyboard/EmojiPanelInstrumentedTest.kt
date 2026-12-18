package com.example.smartkeyboard

import android.content.Context
import android.view.LayoutInflater
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.smartkeyboard.ime.KeyboardRecentEmojiProvider
import com.example.smartkeyboard.ime.RecentEmojiPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmojiPanelInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun pickerUsesReferenceSizedColumnsAndProviderSurvivesReload() {
        instrumentation.runOnMainSync {
            val prefs = context.getSharedPreferences("keyboard_emoji_recents", Context.MODE_PRIVATE)
            prefs.edit().clear().commit()
            try {
                val ime = LayoutInflater.from(context).inflate(R.layout.ime_layout, null)
                val picker = ime.findViewById<EmojiPickerView>(R.id.emoji_picker)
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
    }
}
