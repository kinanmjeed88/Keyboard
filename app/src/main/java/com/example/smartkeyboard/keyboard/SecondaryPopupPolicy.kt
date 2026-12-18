package com.example.smartkeyboard.keyboard

import kotlin.math.roundToInt

/** Screen-bound placement relative to the originating key, never to an unrelated row. */
internal object SecondaryPopupPolicy {
    data class Placement(val x: Int, val y: Int)

    fun place(
        keyLeft: Float,
        keyTop: Float,
        keyRight: Float,
        keyBottom: Float,
        popupWidth: Int,
        popupHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        gap: Float
    ): Placement {
        require(keyRight >= keyLeft && keyBottom >= keyTop)
        require(popupWidth >= 0 && popupHeight >= 0 && viewWidth >= 0 && viewHeight >= 0)
        require(gap >= 0f)

        val maxX = (viewWidth - popupWidth).coerceAtLeast(0)
        val maxY = (viewHeight - popupHeight).coerceAtLeast(0)
        val centeredX = ((keyLeft + keyRight) / 2f - popupWidth / 2f)
            .roundToInt().coerceIn(0, maxX)
        val aboveY = (keyTop - popupHeight - gap).roundToInt()
        if (aboveY >= 0) return Placement(centeredX, aboveY.coerceAtMost(maxY))

        // A top-row key has no room above. Prefer a side aligned to that same key.
        val centeredY = ((keyTop + keyBottom) / 2f - popupHeight / 2f)
            .roundToInt().coerceIn(0, maxY)
        val rightX = (keyRight + gap).roundToInt()
        if (rightX + popupWidth <= viewWidth) return Placement(rightX, centeredY)
        val leftX = (keyLeft - gap - popupWidth).roundToInt()
        if (leftX >= 0) return Placement(leftX, centeredY)

        // Very narrow screens may fit neither side; stay attached below the same key.
        val belowY = (keyBottom + gap).roundToInt().coerceIn(0, maxY)
        return Placement(centeredX, belowY)
    }
}
