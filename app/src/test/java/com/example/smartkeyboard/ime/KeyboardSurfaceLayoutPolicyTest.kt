package com.example.smartkeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSurfaceLayoutPolicyTest {
    @Test
    fun hidingToolbarExtendsPanelToItsTopWithoutMovingBottomEdge() {
        val density = 3f
        val keyboardHeightDp = 250
        val toolbarHeightPx = 71 * density.toInt()

        val keyboardOnlyHeight = KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp, density, toolbarVisible = true, toolbarHeightPx = toolbarHeightPx
        )
        val expandedPanelHeight = KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp, density, toolbarVisible = false, toolbarHeightPx = toolbarHeightPx
        )

        assertEquals(750, keyboardOnlyHeight)
        assertEquals(963, expandedPanelHeight)
        assertEquals(213, expandedPanelHeight - keyboardOnlyHeight)
    }

    @Test
    fun heightPolicyClampsKeyboardSettingAndNeverReturnsZero() {
        assertEquals(180, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp = 1, density = 1f, toolbarVisible = true, toolbarHeightPx = 0
        ))
        assertEquals(421, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp = 500, density = 1f, toolbarVisible = false, toolbarHeightPx = 1
        ))
    }
}
