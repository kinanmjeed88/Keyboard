package com.example.smartkeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSurfaceLayoutPolicyTest {
    @Test
    fun containerHeightAlwaysEqualsKeyboardHeight() {
        // Panels share the exact keyboard height — no toolbar expansion anywhere.
        assertEquals(750, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp = 250, density = 3f
        ))
        assertEquals(540, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp = 180, density = 3f
        ))
    }

    @Test
    fun heightPolicyClampsKeyboardSettingAndNeverReturnsZero() {
        assertEquals(180, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp = 1, density = 1f
        ))
        assertEquals(420, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp = 500, density = 1f
        ))
        assertEquals(1, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            keyboardHeightDp = 180, density = 0f
        ))
    }
}
