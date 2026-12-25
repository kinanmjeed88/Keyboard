package com.example.smartkeyboard.ime

/**
 * A chip belongs to one clipboard-change generation, with two independent kinds of hiding:
 *
 *  - [dismiss] is **explicit** (the × button or a successful paste). It survives typing,
 *    panel navigation and input-session changes; only a new primary-clip callback rearms it.
 *    Copying the same text again is still a new copy action, hence a new generation.
 *  - [hideImplicitly] is transient (typing, opening another panel, entering a blocked
 *    editor, ...). It only silences the chip for the current input session and is cleared
 *    by [onInputSessionStarted], so switching apps re-offers the still-current copied text
 *    in the new editor instead of losing it until the next copy.
 *
 * Comparing text would be wrong for the same reason: generations, not contents, decide.
 */
class ClipboardChipPolicy {
    private var explicitlyDismissed = false
    private var implicitlyHidden = false

    fun onNewClipboardItem() {
        explicitlyDismissed = false
        implicitlyHidden = false
    }

    /** A new input session (new editor/app) re-offers the current clip unless explicitly dismissed. */
    fun onInputSessionStarted() {
        implicitlyHidden = false
    }

    /** Ends the session without latching dismissal: visibility is already gated by input activity. */
    fun onInputSessionEnded() = Unit

    /** Explicit dismissal: the × button or a consumed paste, for this clipboard generation. */
    fun dismiss() {
        explicitlyDismissed = true
    }

    /** Transient hiding for the current session only (typing, panels, blocked editors). */
    fun hideImplicitly() {
        implicitlyHidden = true
    }

    fun shouldShow(
        hasClipboardText: Boolean,
        inputViewActive: Boolean,
        clipboardAllowed: Boolean,
        quickActionEnabled: Boolean
    ): Boolean = hasClipboardText && inputViewActive && clipboardAllowed &&
        quickActionEnabled && !explicitlyDismissed && !implicitlyHidden
}
