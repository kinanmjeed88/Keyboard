package com.example.smartkeyboard.dictionary

import android.content.Context
import com.example.smartkeyboard.data.KeyboardDataEvents
import java.util.Collections
import java.util.PriorityQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Arabic/Latin normalization is a search key, never the text inserted for the user. */
object ArabicNormalizer {
    fun normalize(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val c = when (ch) {
                in '\u064B'..'\u0652' -> continue
                '\u0670' -> continue
                '\u0640' -> continue
                '\u0621' -> '\u0621'
                '\u0624' -> '\u0648'
                '\u0626' -> '\u064A'
                '\u0623', '\u0625', '\u0622', '\u0671' -> '\u0627'
                '\u0649' -> '\u064A'
                '\u0629' -> '\u0647'
                in '٠'..'٩' -> '0' + (ch - '٠')
                in '۰'..'۹' -> '0' + (ch - '۰')
                else -> ch
            }
            sb.append(c)
        }
        return sb.toString().lowercase()
    }

    fun isWordChar(ch: Char): Boolean =
        ch.isLetter() || ch in '\u064B'..'\u0652' || ch == '\'' || ch == '-' || ch == '’'

    /** Original surface tokens used for display, learning and insertion.
     * Keep one-letter tokens here so a completed-word callback cannot accidentally
     * select the preceding word; length filtering belongs to learning/search. */
    fun surfaceWords(text: String): List<String> =
        text.split(Regex("\\s+|[^\\p{L}\\p{M}'’-]+"))
            .filter { token -> token.any { c -> c.isLetter() } }

    /** Normalized tokens used only as search and learning keys. */
    fun words(text: String): List<String> =
        surfaceWords(text).map(::normalize)
            .filter { it.length >= 2 && it.any { c -> c.isLetter() } }
}

/** Pure sequential bigram chaining helper (JVM-testable without Room). */
internal object BigramChainPolicy {
    fun chain(previous: String?, normalizedWords: List<String>): List<Pair<String, String>> {
        if (normalizedWords.isEmpty()) return emptyList()
        val pairs = ArrayList<Pair<String, String>>(normalizedWords.size)
        var prev = previous?.takeIf { it.isNotEmpty() }
        for (word in normalizedWords) {
            if (word.isEmpty()) continue
            if (prev != null) pairs.add(prev to word)
            prev = word
        }
        return pairs
    }
}

/**
 * Prefix trie with subtree max-count branch-and-bound and bounded min-heap top-K selection.
 * Produces the exact same order as full sorting (higher count first, then lexicographical)
 * while pruning dominated branches for large 50,000-word dictionaries.
 */
class Trie {
    private class Node {
        val children = HashMap<Char, Node>()
        var isWord = false
        var count = 0
        var maxCount = 0
    }

    private val root = Node()

    @Synchronized
    fun insert(word: String, count: Int = 1) {
        if (word.isEmpty() || count <= 0) return
        val path = ArrayList<Node>(word.length + 1)
        var node = root
        path.add(node)
        for (ch in word) {
            node = node.children.getOrPut(ch) { Node() }
            path.add(node)
        }
        node.isWord = true
        node.count += count
        val updatedCount = node.count
        for (ancestor in path) {
            if (updatedCount > ancestor.maxCount) ancestor.maxCount = updatedCount
        }
    }

    @Synchronized
    fun suggest(prefix: String, limit: Int): List<String> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        var node = root
        for (ch in prefix) node = node.children[ch] ?: return emptyList()

        // Min-heap puts the worst retained candidate at the head (lowest count, then largest word).
        val worstFirst = compareBy<Pair<String, Int>>({ it.second }).thenByDescending { it.first }
        val heap = PriorityQueue<Pair<String, Int>>(limit.coerceAtLeast(1), worstFirst)

        fun offer(word: String, count: Int) {
            if (heap.size < limit) {
                heap.add(word to count)
            } else {
                val worst = heap.peek() ?: return
                if (count > worst.second || (count == worst.second && word < worst.first)) {
                    heap.poll()
                    heap.add(word to count)
                }
            }
        }

        fun visit(current: Node, path: StringBuilder) {
            val worst = if (heap.size == limit) heap.peek() else null
            if (worst != null && current.maxCount < worst.second) return
            if (current.isWord) offer(path.toString(), current.count)
            for ((ch, child) in current.children) {
                val threshold = if (heap.size == limit) heap.peek() else null
                if (threshold != null && child.maxCount < threshold.second) continue
                path.append(ch)
                visit(child, path)
                path.deleteCharAt(path.length - 1)
            }
        }

        visit(node, StringBuilder(prefix))
        return heap
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .map { it.first }
    }

    @Synchronized
    fun size(): Int {
        var n = 0
        fun walk(node: Node) {
            if (node.isWord) n++
            node.children.values.forEach(::walk)
        }
        walk(root)
        return n
    }

    @Synchronized
    fun clear() {
        root.children.clear()
        root.isWord = false
        root.count = 0
        root.maxCount = 0
    }
}

/** Local Room/Trie/bigram predictor with independent learning and suggestion switches. */
class LocalPredictor(context: Context) {
    private val db = DictionaryDatabase.get(context)
    private val trie = Trie()
    private val displayForms = Collections.synchronizedMap(HashMap<String, String>())
    private val wordCounts = Collections.synchronizedMap(HashMap<String, Int>())
    private val loadMutex = Mutex()

    @Volatile private var learningEnabled = true
    @Volatile private var suggestionsEnabled = true
    @Volatile private var loaded = false

    suspend fun ensureLoaded() {
        loadMutex.withLock { ensureLoadedLocked() }
    }

    private suspend fun ensureLoadedLocked() {
        if (loaded) return
        val top = withContext(Dispatchers.IO) { db.wordDao().top(MAX_WORDS) }
        for (word in top) {
            displayForms[word.word] = word.displayWord.ifBlank { word.word }
            wordCounts[word.word] = word.count
            trie.insert(word.word, word.count)
        }
        loaded = true
    }

    /** Reload Room into the Trie after a verified restore; stale suggestions must not survive. */
    suspend fun reload() {
        loadMutex.withLock {
            trie.clear()
            displayForms.clear()
            wordCounts.clear()
            loaded = false
            ensureLoadedLocked()
        }
    }

    fun setLearningEnabled(enabled: Boolean) {
        learningEnabled = enabled
    }

    fun setSuggestionsEnabled(enabled: Boolean) {
        suggestionsEnabled = enabled
    }

    private fun displayForm(normalized: String, fallback: String? = null): String {
        val display = fallback?.takeIf { it.isNotBlank() }
            ?: displayForms[normalized]
            ?: normalized
        displayForms[normalized] = display
        return display
    }

    suspend fun suggestForPrefix(prefixRaw: String, limit: Int = 4): List<String> {
        if (!suggestionsEnabled || limit <= 0) return emptyList()
        val prefix = ArabicNormalizer.normalize(prefixRaw)
        if (prefix.isEmpty()) return emptyList()
        ensureLoaded()
        if (!suggestionsEnabled) return emptyList()
        val fromTrie = trie.suggest(prefix, limit).map { displayForm(it) }
        val exact = if (fromTrie.size >= limit) {
            fromTrie
        } else {
            val fromDb = withContext(Dispatchers.IO) {
                db.wordDao().byPrefix(prefix, limit * 2)
            }.map { displayForm(it.word, it.displayWord) }
                .distinct()
                .filter { ArabicNormalizer.normalize(it).startsWith(prefix) }
            (fromTrie + fromDb).distinct().take(limit)
        }
        // Typo tolerance: a learned word typed with one wrong (often neighbouring) key —
        // e.g. «السجل» typed «السحل» — has no exact-prefix path, so merge fuzzy matches.
        // Words that merely start with the typed prefix stay the exact stage's job.
        val fuzzy = fuzzyDisplayCandidates(prefix, limit)
            .filter { ArabicNormalizer.normalize(it).let { n -> !n.startsWith(prefix) || n == prefix } }
        if (fuzzy.isEmpty()) return exact
        if (prefix.length < 4) return (exact + fuzzy).distinct().take(limit)
        // Reserve slots for the strongest corrections so exact completions cannot crowd
        // out the word the user most likely meant.
        val reserved = if (limit <= 1) limit else minOf(2, limit - 1)
        val head = exact.take((limit - reserved).coerceAtLeast(0))
        return (head + fuzzy).distinct().take(limit)
    }

    private fun fuzzyDisplayCandidates(normalizedTyped: String, limit: Int): List<String> {
        if (FuzzyWordPolicy.maxDistance(normalizedTyped.length) == 0) return emptyList()
        val snapshot = synchronized(wordCounts) {
            wordCounts.entries.map { (word, count) -> word to count }
        }
        if (snapshot.isEmpty()) return emptyList()
        return FuzzyWordPolicy.scored(normalizedTyped, snapshot)
            .take(limit)
            .map { displayForm(it.word) }
            .distinct()
    }

    suspend fun suggestNextWord(previousRaw: String, limit: Int = 3): List<String> {
        if (!suggestionsEnabled || limit <= 0) return emptyList()
        val previous = ArabicNormalizer.normalize(previousRaw)
        if (previous.isEmpty()) return emptyList()
        ensureLoaded()
        if (!suggestionsEnabled) return emptyList()
        val rows = withContext(Dispatchers.IO) {
            db.bigramDao().topNextWithDisplay(previous, limit)
        }
        if (rows.isNotEmpty()) {
            return rows.map { candidate -> displayForm(candidate.word, candidate.displayWord) }
                .distinct().take(limit)
        }
        // A mistyped previous word must not break the chain: retry with near-identical
        // learned words (one edit away) as the bigram context.
        if (previous.length < 4) return emptyList()
        val snapshot = synchronized(wordCounts) {
            wordCounts.entries.map { (word, count) -> word to count }
        }
        val nearPredecessors = FuzzyWordPolicy.rank(previous, snapshot, limit)
        if (nearPredecessors.isEmpty()) return emptyList()
        val merged = ArrayList<String>()
        for (near in nearPredecessors) {
            val nearRows = withContext(Dispatchers.IO) {
                db.bigramDao().topNextWithDisplay(near, limit)
            }
            for (candidate in nearRows) {
                val display = displayForm(candidate.word, candidate.displayWord)
                if (display !in merged) merged += display
            }
            if (merged.size >= limit) break
        }
        return merged.take(limit)
    }

    /** Learn committed surface text while retaining its original display spelling. */
    suspend fun learnCommitted(text: String, previousWord: String?) {
        if (!learningEnabled) return
        val candidates = ArabicNormalizer.surfaceWords(text)
            .map { surface -> surface to ArabicNormalizer.normalize(surface) }
            .filter { (_, normalized) ->
                normalized.length >= 2 && normalized.any { it.isLetter() }
            }
        if (candidates.isEmpty()) return
        val previous = previousWord
            ?.let { ArabicNormalizer.surfaceWords(it).lastOrNull() }
            ?.let { ArabicNormalizer.normalize(it) }
            ?.takeIf { it.isNotEmpty() }

        val bigramPairs = BigramChainPolicy.chain(previous, candidates.map { it.second })

        var pruned = false
        withContext(Dispatchers.IO) {
            if (!learningEnabled) return@withContext
            val now = System.currentTimeMillis()
            var insertedNew = false
            for ((surface, normalized) in candidates) {
                val existing = db.wordDao().find(normalized)
                if (existing == null) {
                    val inserted = db.wordDao().insert(
                        WordEntity(
                            word = normalized,
                            count = 1,
                            lastUsed = now,
                            displayWord = surface
                        )
                    )
                    if (inserted != -1L) insertedNew = true
                } else {
                    db.wordDao().increment(normalized, surface, now)
                }
            }
            for ((prev, next) in bigramPairs) {
                val inserted = db.bigramDao().insert(BigramEntity(prev = prev, next = next))
                if (inserted == -1L) db.bigramDao().increment(prev, next)
            }
            if (insertedNew) {
                val excess = db.wordDao().count() - MAX_WORDS
                if (excess > 0) {
                    db.wordDao().pruneLowest(excess)
                    db.bigramDao().pruneOrphans()
                    pruned = true
                }
            }
        }
        if (!learningEnabled) return
        if (pruned) {
            reload()
        } else {
            for ((surface, normalized) in candidates) {
                displayForms[normalized] = surface
                wordCounts[normalized] = (wordCounts[normalized] ?: 0) + 1
                trie.insert(normalized)
            }
        }
    }

    suspend fun wordCount(): Int = withContext(Dispatchers.IO) { db.wordDao().count() }

    suspend fun clearDictionary() {
        loadMutex.withLock {
            withContext(Dispatchers.IO) {
                db.wordDao().clear()
                db.bigramDao().clear()
            }
            trie.clear()
            displayForms.clear()
            wordCounts.clear()
            loaded = false
        }
        KeyboardDataEvents.notifyDataChanged()
    }

    companion object {
        const val MAX_WORDS = 50_000
    }
}
