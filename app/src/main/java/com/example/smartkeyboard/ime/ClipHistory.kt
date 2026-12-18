package com.example.smartkeyboard.ime

import com.example.smartkeyboard.data.SecurePrefs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Single writer: notifications, pin actions and verified restores cannot lose updates. */
internal class ClipHistory(scope: CoroutineScope, private val prefs: SecurePrefs) {
    data class Entry(val text: String, val pinned: Boolean = false)

    private val operations = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    var entries = emptyList<Entry>()
        private set
    var onChange: () -> Unit = {}

    init {
        scope.launch {
            reloadFromDisk()
            for (operation in operations) operation()
        }
    }

    private suspend fun reloadFromDisk() {
        val restored = withContext(Dispatchers.IO) {
            try {
                val data = JSONArray(prefs.readClipData())
                List(data.length()) { index ->
                    val item = data.getJSONObject(index)
                    Entry(item.getString("text"), item.getBoolean("pinned"))
                }
            } catch (_: JSONException) {
                // Fail closed: malformed private data is neither displayed nor overwritten here.
                emptyList()
            }
        }
        entries = restored
        onChange()
    }

    private suspend fun update(transform: (List<Entry>) -> List<Entry>) {
        val next = transform(entries)
        if (entries == next) return
        val data = JSONArray()
        next.forEach { data.put(JSONObject().put("text", it.text).put("pinned", it.pinned)) }
        if (!prefs.writeClipData(data.toString())) return
        entries = next
        onChange()
    }

    /** Re-read a committed restore through the same writer queue, then refresh the visible panel. */
    suspend fun reload() {
        val completion = CompletableDeferred<Unit>()
        operations.send {
            try {
                reloadFromDisk()
                completion.complete(Unit)
            } catch (error: Throwable) {
                completion.completeExceptionally(error)
            }
        }
        completion.await()
    }

    fun add(text: String) {
        if (text.isBlank()) return
        operations.trySend {
            update { old ->
                val item = old.find { it.text == text } ?: Entry(text)
                val all = listOf(item) + old.filterNot { it == item }
                all.filter { it.pinned } + all.filterNot { it.pinned }.take(50)
            }
        }
    }

    fun pin(entry: Entry) = operations.trySend {
        update { list -> list.map { if (it == entry) it.copy(pinned = !it.pinned) else it } }
    }

    fun edit(entry: Entry, text: String) = operations.trySend {
        val normalized = text.trim()
        if (normalized.isNotEmpty()) update { list ->
            list.map { if (it == entry) it.copy(text = normalized) else it }
                .distinctBy { it.text }
        }
    }

    fun delete(entry: Entry) = operations.trySend { update { list -> list - entry } }
    fun clearRecent() = operations.trySend { update { list -> list.filter { it.pinned } } }
    fun clearAll() = operations.trySend { update { emptyList() } }
}
