package com.example.smartkeyboard.ime

import com.example.smartkeyboard.data.SecurePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Single writer: concurrent clipboard notifications and pin actions cannot lose updates. */
internal class ClipHistory(scope: CoroutineScope, private val prefs: SecurePrefs) {
    data class Entry(val text: String, val pinned: Boolean = false)
    private val edits = Channel<(List<Entry>) -> List<Entry>>(Channel.UNLIMITED)
    var entries = emptyList<Entry>()
        private set
    var onChange: () -> Unit = {}

    init {
        scope.launch {
            entries = withContext(Dispatchers.IO) {
                val data = JSONArray(prefs.clipData)
                List(data.length()) { i ->
                    val item = data.getJSONObject(i)
                    Entry(item.getString("text"), item.getBoolean("pinned"))
                }
            }
            onChange()
            for (edit in edits) {
                val next = edit(entries)
                if (entries == next) continue
                entries = next
                onChange()
                withContext(Dispatchers.IO) {
                    val data = JSONArray()
                    next.forEach { data.put(JSONObject().put("text", it.text).put("pinned", it.pinned)) }
                    prefs.clipData = data.toString()
                }
            }
        }
    }

    fun add(text: String) {
        if (text.isBlank()) return
        edits.trySend { old ->
            val item = old.find { it.text == text } ?: Entry(text)
            val all = listOf(item) + old.filterNot { it == item }
            all.filter { it.pinned } + all.filterNot { it.pinned }.take(50)
        }
    }

    fun pin(entry: Entry) = edits.trySend { list ->
        list.map { if (it == entry) it.copy(pinned = !it.pinned) else it }
    }
    fun delete(entry: Entry) = edits.trySend { it - entry }
    fun clearRecent() = edits.trySend { list -> list.filter { it.pinned } }
    fun clearAll() = edits.trySend { emptyList() }
}
