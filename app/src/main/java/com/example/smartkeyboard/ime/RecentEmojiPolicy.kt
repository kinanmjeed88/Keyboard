package com.example.smartkeyboard.ime

/** Pure persistence/list policy for the Emoji2 recent category. */
object RecentEmojiPolicy {
    const val MAX_RECENT = 24

    /** A full first-use grid instead of Emoji2's empty-recent placeholder and blank space. */
    val STARTER_EMOJIS = listOf(
        "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🙂", "🙃",
        "😉", "😊", "😇", "🥰", "😍", "🤩", "😘", "😗", "😚",
        "😙", "😋", "😛", "😜", "🤪", "🤗", "🤔"
    )

    fun decode(stored: String?): List<String> = stored.orEmpty()
        .split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MAX_RECENT)

    fun record(current: List<String>, selected: String): List<String> {
        val sanitized = current.filter { it.isNotBlank() && !it.contains('\n') && !it.contains('\r') }
        if (selected.isBlank() || selected.contains('\n') || selected.contains('\r')) {
            return sanitized.distinct().take(MAX_RECENT)
        }
        return (listOf(selected) + sanitized.filter { it != selected })
            .distinct()
            .take(MAX_RECENT)
    }

    fun visible(recent: List<String>): List<String> {
        val actual = recent.filter { it.isNotBlank() }.distinct().take(MAX_RECENT)
        return actual.ifEmpty { STARTER_EMOJIS }
    }
}
