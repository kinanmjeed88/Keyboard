package com.example.smartkeyboard.dictionary

/**
 * Owns every in-memory view of the learned vocabulary — the prefix trie, per-word
 * counts and display spellings — plus a length-bucketed word list for fuzzy pools.
 *
 * Previously the predictor kept three parallel maps updated from four separate places,
 * which could drift silently (e.g. a count updated in one map but not another).
 * Now there is exactly one owner: [build] replaces everything atomically at load,
 * and [addOrIncrement] is the only learning-time mutation. All methods are
 * synchronized on this index; lock order is always index -> trie.
 */
class VocabularyIndex {
    private val trie = Trie()
    private val counts = HashMap<String, Int>()
    private val display = HashMap<String, String>()
    private var byLength: Map<Int, List<String>> = emptyMap()

    /** Atomically replaces the whole index with [words] (already bounded by the caller). */
    @Synchronized
    fun build(words: List<WordEntity>) {
        trie.clear()
        counts.clear()
        display.clear()
        for (word in words) {
            display[word.word] = word.displayWord.ifBlank { word.word }
            counts[word.word] = word.count
            trie.insert(word.word, word.count)
        }
        byLength = counts.keys.groupBy { it.length }
    }

    @Synchronized
    fun clear() {
        trie.clear()
        counts.clear()
        display.clear()
        byLength = emptyMap()
    }

    /** Records one more committed use of [normalized], keeping its latest display spelling. */
    @Synchronized
    fun addOrIncrement(normalized: String, surface: String) {
        val existed = counts.containsKey(normalized)
        display[normalized] = surface
        counts[normalized] = (counts[normalized] ?: 0) + 1
        trie.insert(normalized)
        if (!existed) {
            val length = normalized.length
            byLength = byLength + (length to ((byLength[length].orEmpty()) + normalized))
        }
    }

    /** Display forms of exact-prefix completions, most frequent first (trie order). */
    @Synchronized
    fun prefixSuggestions(prefix: String, limit: Int): List<String> =
        trie.suggest(prefix, limit).map { displayForm(it) }

    /** Resolves (and remembers) the display spelling for a normalized word. */
    @Synchronized
    fun displayForm(normalized: String, fallback: String? = null): String {
        val resolved = fallback?.takeIf { it.isNotBlank() }
            ?: display[normalized]
            ?: normalized
        display[normalized] = resolved
        return resolved
    }

    /**
     * Candidate (word, count) pairs worth fuzzy-scoring for a typed length: the
     * full-word length buckets within ±[maxDistance], plus longer buckets for
     * near-prefix matches. Scanning only these buckets (instead of the whole
     * vocabulary) keeps per-keystroke fuzzy work proportional to plausible words.
     * The returned list is a detached copy; scoring it needs no lock.
     */
    @Synchronized
    fun fuzzyPool(typedLength: Int, maxDistance: Int): List<Pair<String, Int>> {
        if (maxDistance <= 0 || typedLength <= 0) return emptyList()
        val lengths = HashSet<Int>()
        for (length in (typedLength - maxDistance)..(typedLength + maxDistance)) {
            lengths += length
        }
        if (typedLength >= FuzzyWordPolicy.MIN_PREFIX_TYPED_LENGTH) {
            for (length in (typedLength + 1)..(typedLength + FuzzyWordPolicy.PREFIX_EXTRA_LENGTH)) {
                lengths += length
            }
        }
        val pool = ArrayList<Pair<String, Int>>()
        for (length in lengths) {
            byLength[length]?.forEach { word ->
                counts[word]?.let { pool += word to it }
            }
        }
        return pool
    }
}
