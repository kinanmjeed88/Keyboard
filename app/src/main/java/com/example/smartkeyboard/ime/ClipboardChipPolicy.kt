package com.example.smartkeyboard.ime

/**
 * A chip belongs to one clipboard-change generation. Dismissal survives typing, panel
 * navigation and editor changes; only a new primary-clip callback rearms it. Comparing
 * text would be wrong because copying the same text again is still a new copy action.
 */
class ClipboardChipPolicy {
    private var dismissed = false

    fun onNewClipboardItem() {
        dismissed = false
    }

    fun dismiss() {
        dismissed = true
    }

    fun shouldShow(
        hasClipboardText: Boolean,
        inputViewActive: Boolean,
        clipboardAllowed: Boolean,
        quickActionEnabled: Boolean
    ): Boolean = hasClipboardText && inputViewActive && clipboardAllowed &&
        quickActionEnabled && !dismissed
}
