package com.example.smartkeyboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardChipPolicyTest {
    @Test
    fun dismissalSurvivesLaterVisibilityChecksUntilANewClipArrives() {
        val policy = ClipboardChipPolicy()
        assertTrue(policy.visible())

        policy.dismiss() // paste, explicit hide, typing, or opening a panel
        assertFalse(policy.visible())
        assertFalse(policy.visible())

        policy.onNewClipboardItem() // same text is still a new copy generation
        assertTrue(policy.visible())
    }

    @Test
    fun newClipNeverBypassesEditorOrSettingRestrictions() {
        val policy = ClipboardChipPolicy()
        policy.onNewClipboardItem()
        assertFalse(policy.shouldShow(true, inputViewActive = false, clipboardAllowed = true,
            quickActionEnabled = true))
        assertFalse(policy.shouldShow(true, inputViewActive = true, clipboardAllowed = false,
            quickActionEnabled = true))
        assertFalse(policy.shouldShow(true, inputViewActive = true, clipboardAllowed = true,
            quickActionEnabled = false))
        assertFalse(policy.shouldShow(false, inputViewActive = true, clipboardAllowed = true,
            quickActionEnabled = true))
    }

    private fun ClipboardChipPolicy.visible() = shouldShow(
        hasClipboardText = true,
        inputViewActive = true,
        clipboardAllowed = true,
        quickActionEnabled = true
    )
}
