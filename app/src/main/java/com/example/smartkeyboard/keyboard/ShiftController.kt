package com.example.smartkeyboard.keyboard

/** One-shot Shift, double-tap Caps Lock, and deterministic reset behavior. */
internal class ShiftController(private val doubleTapWindowMs: Long = 300L) {
    data class State(val shifted: Boolean, val capsLocked: Boolean)

    private var shifted = false
    private var capsLocked = false
    private var lastShiftTapAt: Long? = null

    fun snapshot() = State(shifted, capsLocked)

    fun onShiftClick(nowMs: Long): State {
        val lastTap = lastShiftTapAt
        when {
            capsLocked -> {
                shifted = false
                capsLocked = false
                lastShiftTapAt = null
            }
            shifted && lastTap != null && nowMs - lastTap in 0..doubleTapWindowMs -> {
                shifted = true
                capsLocked = true
                lastShiftTapAt = null
            }
            else -> {
                shifted = !shifted
                lastShiftTapAt = if (shifted) nowMs else null
            }
        }
        return snapshot()
    }

    fun onCharacterCommitted(): State {
        if (shifted && !capsLocked) {
            shifted = false
            lastShiftTapAt = null
        }
        return snapshot()
    }

    fun reset(): State {
        shifted = false
        capsLocked = false
        lastShiftTapAt = null
        return snapshot()
    }
}
