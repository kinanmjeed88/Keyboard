package com.example.smartkeyboard.ime

/** Pure policies for opt-in, debounced proofreading of the current sentence. */
internal object AutoProofPolicy {
    private val sentenceEnds = setOf('.', '!', '?', '؟', '…')

    fun shouldSchedule(textBeforeCursor: String): Boolean =
        textBeforeCursor.length >= 3 &&
            textBeforeCursor.lastOrNull() in sentenceEnds &&
            textBeforeCursor.any { it.isLetter() }

    data class Sentence(val start: Int, val text: String)

    /** Returns a trimmed sentence and its absolute start in textBeforeCursor. */
    fun currentSentence(textBeforeCursor: String, maxChars: Int = InputHelper.CONTEXT_MAX): Sentence? {
        if (textBeforeCursor.isBlank() || maxChars <= 0) return null
        val offset = (textBeforeCursor.length - maxChars).coerceAtLeast(0)
        val bounded = textBeforeCursor.substring(offset)
        var start = 0
        for (index in 0 until bounded.length - 1) {
            if (bounded[index] in sentenceEnds || bounded[index] == '\n') start = index + 1
        }
        while (start < bounded.length && bounded[start].isWhitespace()) start++
        var end = bounded.length
        while (end > start && bounded[end - 1].isWhitespace()) end--
        if (end <= start) return null
        val candidate = bounded.substring(start, end)
        if (candidate.length < 3 || candidate.none { it.isLetter() }) return null
        return Sentence(offset + start, candidate)
    }
}
