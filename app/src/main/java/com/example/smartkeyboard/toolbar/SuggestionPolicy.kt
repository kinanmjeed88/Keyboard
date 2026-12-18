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
