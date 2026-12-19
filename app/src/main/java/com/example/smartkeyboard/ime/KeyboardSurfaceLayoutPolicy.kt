package com.example.smartkeyboard.ime

/** Expands full-screen panels into the toolbar's space while preserving the IME bottom edge. */
internal object KeyboardSurfaceLayoutPolicy {
    fun containerHeightPx(
        keyboardHeightDp: Int,
        density: Float,
        expandForPanel: Boolean,
        toolbarHeightPx: Int
    ): Int {
        val keyboardPx = (keyboardHeightDp.coerceIn(180, 420) * density).toInt()
        val toolbarPx = if (expandForPanel) toolbarHeightPx.coerceAtLeast(0) else 0
        return (keyboardPx + toolbarPx).coerceAtLeast(1)
    }
}
