package com.example.smartkeyboard.ime

/** Maintains the same bottom edge and total IME footprint when the top toolbar is hidden. */
internal object KeyboardSurfaceLayoutPolicy {
    fun containerHeightPx(
        keyboardHeightDp: Int,
        density: Float,
        toolbarVisible: Boolean,
        toolbarHeightPx: Int
    ): Int {
        val keyboardPx = (keyboardHeightDp.coerceIn(180, 420) * density).toInt()
        val toolbarPx = if (toolbarVisible) 0 else toolbarHeightPx.coerceAtLeast(0)
        return (keyboardPx + toolbarPx).coerceAtLeast(1)
    }
}
