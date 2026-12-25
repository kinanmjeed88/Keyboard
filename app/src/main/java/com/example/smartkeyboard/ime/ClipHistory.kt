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

/**
 * Single writer: notifications, pin actions and verified restores cannot lose updates.
 * Unpinned entries automatically expire after [UNPINNED_RETENTION_MS] (24 hours) so
 * optional encrypted clipboard history stays bounded.
 */
internal class ClipHistory(scope: CoroutineScope, private val prefs: SecurePrefs) {
    data class Entry(
        val text: String,
        val pinned: Boolean = false,
        val createdAtMillis: Long = System.currentTimeMillis()
    )

    private val operations = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    var entries = emptyList<Entry>()
        private set

    private val listeners = mutableSetOf<() -> Unit>()

    /**
     * Subscribes [listener] to entry changes; returns the unsubscribe action.
     * Multiple subscribers coexist — subscribing never replaces an earlier one.
     */
    fun subscribe(listener: () -> Unit): () -> Unit {
        synchronized(listeners) { listeners += listener }
        return { synchronized(listeners) { listeners -= listener } }
    }

    private fun notifyChanged() {
        val snapshot = synchronized(listeners) { listeners.toList() }
        snapshot.forEach { it() }
    }

    init {
        scope.launch {
            reloadFromDisk()
            for (operation in operations) operation()
        }
    }

    private fun pruneExpired(list: List<Entry>, now: Long = System.currentTimeMillis()): List<Entry> =
        list.filter { it.pinned || now - it.createdAtMillis < UNPINNED_RETENTION_MS }

    private suspend fun reloadFromDisk() {
        val now = System.currentTimeMillis()
        val restored = withContext(Dispatchers.IO) {
            try {
                val data = JSONArray(prefs.readClipData())
                List(data.length()) { index ->
                    val item = data.getJSONObject(index)
                    Entry(
                        text = item.getString("text"),
                        pinned = item.getBoolean("pinned"),
                        createdAtMillis = item.optLong("createdAtMillis", now)
                    )
                }
            } catch (_: JSONException) {
                // Fail closed: malformed private data is neither displayed nor overwritten here.
                emptyList()
            }
        }
        val active = pruneExpired(restored, now)
        if (active.size != restored.size) {
            val data = JSONArray()
            active.forEach {
                data.put(
                    JSONObject()
                        .put("text", it.text)
                        .put("pinned", it.pinned)
                        .put("createdAtMillis", it.createdAtMillis)
                )
            }
            prefs.writeClipData(data.toString())
        }
        entries = active
        notifyChanged()
    }

    private suspend fun update(transform: (List<Entry>) -> List<Entry>) {
        val next = pruneExpired(transform(entries))
        if (entries == next) return
        val data = JSONArray()
        next.forEach {
            data.put(
                JSONObject()
                    .put("text", it.text)
                    .put("pinned", it.pinned)
                    .put("createdAtMillis", it.createdAtMillis)
            )
        }
        if (!prefs.writeClipData(data.toString())) return
        entries = next
        notifyChanged()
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
            val now = System.currentTimeMillis()
            update { old ->
                val existing = old.find { it.text == text }
                val item = existing?.copy(createdAtMillis = now) ?: Entry(text, createdAtMillis = now)
                val all = listOf(item) + old.filterNot { it.text == text }
                all.filter { it.pinned } + all.filterNot { it.pinned }.take(MAX_UNPINNED)
            }
        }
    }

    fun pin(entry: Entry) = operations.trySend {
        val now = System.currentTimeMillis()
        update { list ->
            list.map {
                if (it == entry) it.copy(pinned = !it.pinned, createdAtMillis = now) else it
            }
        }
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

    companion object {
        const val MAX_UNPINNED = 50
        const val UNPINNED_RETENTION_MS = 24L * 60L * 60L * 1000L
    }
}
