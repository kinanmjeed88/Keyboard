package com.example.smartkeyboard.toolbar

/** Display policy kept independent from Android views so its bounds are unit-testable. */
object SuggestionPolicy {
    const val MAX_SUGGESTIONS = 8

    fun sanitize(items: List<String>): List<String> = items
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MAX_SUGGESTIONS)
}

/**
 * One-line preview of the copied text for the quick-paste chip: the text itself, nothing else.
 *
 * Whitespace (including newlines) collapses to single spaces. One or two words are shown
 * verbatim; longer copies show only the first two words followed by "...", so a whole
 * sentence never stretches the suggestion strip. A single very long token (e.g. a URL) is
 * capped with the same ellipsis.
 */
object ClipboardPreviewPolicy {
    const val MAX_WORDS = 2
    const val MAX_CHARS = 48
    const val ELLIPSIS = "..."

    fun preview(rawText: String): String {
        val words = rawText.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return ""
        val collapsed = if (words.size > MAX_WORDS) {
            words.take(MAX_WORDS).joinToString(" ") + ELLIPSIS
        } else {
            words.joinToString(" ")
        }
        if (collapsed.length <= MAX_CHARS) return collapsed
        val head = collapsed.take(MAX_CHARS - ELLIPSIS.length).trimEnd()
        return if (head.isEmpty()) ELLIPSIS else head + ELLIPSIS
    }
}
