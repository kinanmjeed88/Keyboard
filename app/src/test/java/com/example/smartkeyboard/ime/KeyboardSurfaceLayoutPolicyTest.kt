package com.example.smartkeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSurfaceLayoutPolicyTest {

    @Test
    fun totalHeightIsMeasuredFromTopIconStrip() {
        assertEquals(840, KeyboardSurfaceLayoutPolicy.totalHeightPx(
            totalHeightDp = 280, density = 3f
        ))
        assertEquals(540, KeyboardSurfaceLayoutPolicy.totalHeightPx(
            totalHeightDp = 180, density = 3f
        ))
    }

    @Test
    fun containerSubtractsVisibleStripButPanelsTakeFullTotal() {
        // Main surface: 280dp total - 71dp strip (icons + suggestions) = 209dp of keys.
        assertEquals(627, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            totalHeightDp = 280, density = 3f, toolbarHeightPx = 213
        ))
        // Full panel: strip hidden (0px), so the panel takes the whole total —
        // the overall IME height never changes between states.
        assertEquals(840, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            totalHeightDp = 280, density = 3f, toolbarHeightPx = 0
        ))
    }

    @Test
    fun heightPolicyClampsSettingAndNeverReturnsZero() {
        assertEquals(180, KeyboardSurfaceLayoutPolicy.totalHeightPx(
            totalHeightDp = 1, density = 1f
        ))
        assertEquals(420, KeyboardSurfaceLayoutPolicy.totalHeightPx(
            totalHeightDp = 500, density = 1f
        ))
        assertEquals(1, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            totalHeightDp = 180, density = 0f, toolbarHeightPx = 0
        ))
        assertEquals(1, KeyboardSurfaceLayoutPolicy.containerHeightPx(
            totalHeightDp = 180, density = 1f, toolbarHeightPx = 9999
        ))
    }
}
