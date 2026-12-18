package com.example.smartkeyboard.ime

import android.content.Context
import androidx.emoji2.emojipicker.RecentEmojiProvider

/** Stores only non-sensitive emoji choices; no clipboard or typed text is persisted here. */
class KeyboardRecentEmojiProvider(context: Context) : RecentEmojiProvider {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    @Volatile
    private var recent: List<String> = RecentEmojiPolicy.decode(
        preferences.getString(KEY_RECENT, null)
    )

    override suspend fun getRecentEmojiList(): List<String> = RecentEmojiPolicy.visible(recent)

    @Synchronized
    override fun recordSelection(emoji: String) {
        // Keep the initial grid useful while real choices are inserted at the front.
        val updated = RecentEmojiPolicy.record(RecentEmojiPolicy.visible(recent), emoji)
        recent = updated
        preferences.edit().putString(KEY_RECENT, updated.joinToString("\n")).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "keyboard_emoji_recents"
        const val KEY_RECENT = "recent"
    }
}
