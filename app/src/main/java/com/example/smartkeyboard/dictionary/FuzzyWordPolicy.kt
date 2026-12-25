package com.example.smartkeyboard.dictionary

/**
 * Typo-aware matching between a typed (normalized) prefix and learned words.
 *
 * Exact-prefix matching alone misses the most common mobile typo: one wrong key next to the
 * intended one (e.g. ح instead of ج in «السجل» → «السحل», adjacent keys on the top Arabic
 * row). This policy therefore also admits candidates within a small Damerau edit distance —
 * substitution, insertion, deletion or one adjacent transposition — with the threshold
 * growing with word length, plus near-prefix matches for longer words still being typed.
 *
 * Ranking prefers smaller distance, then full-word corrections over prefix completions,
 * then keyboard-neighbour typos, then higher learned counts. Pure Kotlin: unit-testable
 * without Android or Room.
 */
object FuzzyWordPolicy {

    data class Scored(
        val word: String,
        val distance: Int,
        val fullWord: Boolean,
        val neighbourTypo: Boolean,
        val count: Int
    )

    /** Maximum edit distance worth suggesting for a typed length; 0 disables fuzzy matching. */
    fun maxDistance(typedLength: Int): Int = when {
        typedLength < 3 -> 0
        typedLength <= 7 -> 1
        else -> 2
    }

    fun scored(typedNormalized: String, candidates: List<Pair<String, Int>>): List<Scored> {
        val typed = typedNormalized
        val limit = maxDistance(typed.length)
        if (limit == 0 || typed.isEmpty()) return emptyList()
        val result = ArrayList<Scored>()
        for ((word, count) in candidates) {
            if (word == typed || word.isEmpty()) continue
            val full = scoreFullWord(typed, word, limit)
            if (full != null) {
                result += Scored(word, full, fullWord = true, neighbourTypo(typed, word), count)
                continue
            }
            // Still typing a longer word: allow one wrong letter inside the typed prefix.
            if (typed.length >= 4 && word.length > typed.length) {
                val prefix = word.substring(0, typed.length)
                val prefixDistance = damerauDistance(typed, prefix, limit)
                if (prefixDistance <= limit) {
                    result += Scored(
                        word = word,
                        distance = prefixDistance,
                        fullWord = false,
                        neighbourTypo = neighbourTypo(typed, prefix),
                        count = count
                    )
                }
            }
        }
        return result.sortedWith(
            compareBy<Scored> { it.distance }
                .thenByDescending { it.fullWord }
                .thenByDescending { it.neighbourTypo }
                .thenByDescending { it.count }
                .thenBy { it.word }
        )
    }

    /** Ranked normalized fuzzy matches for [typedNormalized] among (word, count) candidates. */
    fun rank(typedNormalized: String, candidates: List<Pair<String, Int>>, limit: Int): List<String> {
        if (limit <= 0) return emptyList()
        return scored(typedNormalized, candidates).take(limit).map { it.word }
    }

    private fun scoreFullWord(typed: String, word: String, limit: Int): Int? {
        if (kotlin.math.abs(word.length - typed.length) > limit) return null
        val distance = damerauDistance(typed, word, limit)
        return distance.takeIf { it <= limit }
    }

    /**
     * Bounded optimal-string-alignment (Damerau) distance: returns a value greater than
     * [limit] as soon as the true distance is known to exceed it.
     */
    fun damerauDistance(a: String, b: String, limit: Int): Int {
        if (limit < 0) return 1
        if (a == b) return 0
        val aLen = a.length
        val bLen = b.length
        if (kotlin.math.abs(aLen - bLen) > limit) return limit + 1
        if (aLen == 0) return bLen
        if (bLen == 0) return aLen

        var prevPrev: IntArray? = null
        var prev = IntArray(bLen + 1) { it }
        var curr = IntArray(bLen + 1)
        var consecutiveRowsOverLimit = 0
        for (i in 1..aLen) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..bLen) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var value = minOf(
                    prev[j] + 1,          // deletion
                    curr[j - 1] + 1,      // insertion
                    prev[j - 1] + cost    // substitution / match
                )
                val pp = prevPrev
                if (pp != null && i > 1 && j > 1 &&
                    a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]
                ) {
                    value = minOf(value, pp[j - 2] + 1) // adjacent transposition
                }
                curr[j] = value
                if (value < rowMin) rowMin = value
            }
            // A transposition can jump over a single row, so only bail out once two
            // consecutive rows exceed the limit (then no later row can come back under it).
            consecutiveRowsOverLimit = if (rowMin > limit) consecutiveRowsOverLimit + 1 else 0
            if (consecutiveRowsOverLimit >= 2) return limit + 1
            // Rotate three distinct arrays: the next curr reuses the oldest row, which is
            // no longer prevPrev — reusing prev itself would clobber prevPrev while filling it.
            val reused = prevPrev
            prevPrev = prev
            prev = curr
            curr = reused ?: IntArray(bLen + 1)
        }
        return prev[bLen]
    }

    private fun neighbourTypo(a: String, b: String): Boolean {
        if (a.length == b.length) {
            var diffIndex = -1
            var diffs = 0
            for (i in a.indices) {
                if (a[i] != b[i]) {
                    diffs++
                    diffIndex = i
                    if (diffs > 1) break
                }
            }
            if (diffs == 1 && diffIndex >= 0) {
                return areNeighbours(a[diffIndex], b[diffIndex])
            }
            // Adjacent transposition that happens to involve neighbouring keys.
            if (diffs == 2) {
                for (i in 0 until a.length - 1) {
                    if (a[i] == b[i + 1] && a[i + 1] == b[i] && areNeighbours(a[i], a[i + 1])) {
                        return true
                    }
                }
            }
            return false
        }
        return false
    }

    fun areNeighbours(first: Char, second: Char): Boolean {
        if (first == second) return false
        val x = first.lowercaseChar()
        val y = second.lowercaseChar()
        if (NEIGHBOUR_PAIRS.contains(x to y) || NEIGHBOUR_PAIRS.contains(y to x)) return true
        val pair = minOf(x, y) to maxOf(x, y)
        return CONFUSION_PAIRS.contains(pair)
    }

    // Adjacency derived from the app's own logical rows (Layouts.AR_ROW*/EN_ROW*, left to
    // right), normalized the same way dictionary keys are (ArabicNormalizer rules), plus
    // same-column keys of consecutive rows as approximate vertical neighbours.
    private val NEIGHBOUR_PAIRS: Set<Pair<Char, Char>> = buildNeighbourPairs()

    private fun buildNeighbourPairs(): Set<Pair<Char, Char>> {
        val arabicRows = listOf(
            listOf('ض', 'ص', 'ث', 'ق', 'ف', 'غ', 'ع', 'ه', 'خ', 'ح', 'ج'),
            listOf('ش', 'س', 'ي', 'ب', 'ل', 'ا', 'ت', 'ن', 'م', 'ك', 'ط'),
            listOf('ذ', 'ء', 'و', 'ر', 'ي', 'ه', 'و', 'ز', 'ظ', 'د')
        )
        val latinRows = listOf(
            listOf('q', 'w', 'e', 'r', 't', 'y', 'u', 'i', 'o', 'p'),
            listOf('a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l'),
            listOf('z', 'x', 'c', 'v', 'b', 'n', 'm')
        )
        val pairs = HashSet<Pair<Char, Char>>()
        fun addRows(rows: List<List<Char>>) {
            for (row in rows) {
                for (i in 0 until row.size - 1) {
                    pairs += row[i] to row[i + 1]
                    pairs += row[i + 1] to row[i]
                }
            }
            for (r in 0 until rows.size - 1) {
                val cols = minOf(rows[r].size, rows[r + 1].size)
                for (c in 0 until cols) {
                    pairs += rows[r][c] to rows[r + 1][c]
                    pairs += rows[r + 1][c] to rows[r][c]
                }
            }
        }
        addRows(arabicRows)
        addRows(latinRows)
        return pairs
    }

    // Letter pairs users routinely confuse in Arabic spelling (bonus only; any single
    // substitution is already admissible within the distance threshold).
    private val CONFUSION_PAIRS: Set<Pair<Char, Char>> = setOf(
        'ت' to 'ه', 'د' to 'ض', 'س' to 'ص', 'ز' to 'ذ', 'ز' to 'ظ',
        'ط' to 'ت', 'ض' to 'د', 'غ' to 'خ', 'ع' to 'غ', 'ف' to 'ق'
    ).map { (a, b) -> minOf(a, b) to maxOf(a, b) }.toSet()
}
