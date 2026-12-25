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
    fun implicitHideIsClearedByANewInputSession() {
        val policy = ClipboardChipPolicy()
        policy.onNewClipboardItem()
        assertTrue(policy.visible())

        policy.hideImplicitly() // typing, opening a panel, entering a blocked editor
        assertFalse(policy.visible())

        policy.onInputSessionStarted() // switching apps re-offers the still-current clip
        assertTrue(policy.visible())
    }

    @Test
    fun explicitDismissalSurvivesNewSessionsUntilANewClip() {
        val policy = ClipboardChipPolicy()
        policy.onNewClipboardItem()
        policy.dismiss()
        policy.onInputSessionStarted()
        assertFalse(policy.visible())

        policy.onNewClipboardItem()
        assertTrue(policy.visible())
    }

    @Test
    fun endingASessionDoesNotLatchDismissal() {
        val policy = ClipboardChipPolicy()
        policy.onNewClipboardItem()
        policy.onInputSessionEnded()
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
