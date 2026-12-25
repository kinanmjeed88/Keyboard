package com.example.smartkeyboard.ime

/**
 * Decides which primary-clip texts a non-listener capture (input-session start, panel open,
 * history just enabled) should add to the encrypted history.
 *
 * The system clipboard only ever retains the newest clip, so a *poll* can only recover that
 * newest text. To avoid re-adding the same clip on every app switch (which would bump it to
 * the top and refresh its timestamp forever — and resurrect it after an explicit delete),
 * polls compare against the fingerprint of the last text actually added to history.
 * Listener-driven captures are forced instead: a fresh copy event always counts, even when
 * the text is identical to the previous copy.
 *
 * The fingerprint only advances when history actually stores the text. A clip copied while
 * history was disabled therefore stays "new" and is captured by the first poll after the
 * user enables history — without ever being persisted while disabled.
 */
object ClipboardCapturePolicy {

    /** Stable identity for one primary clip's texts (order and boundaries preserved). */
    fun fingerprint(texts: List<String>): String =
        texts.joinToString(separator = "\u0000") { it.trim() }

    /**
     * Texts a poll should store, given the fingerprint of the last stored clip.
     * Empty when the primary clip is unchanged since it was stored.
     */
    fun textsToStoreOnPoll(
        currentTexts: List<String>,
        lastStoredFingerprint: String?
    ): List<String> {
        val current = currentTexts.filter { it.isNotBlank() }
        if (current.isEmpty()) return emptyList()
        if (lastStoredFingerprint != null && fingerprint(current) == lastStoredFingerprint) {
            return emptyList()
        }
        return current
    }
}
