package com.example.smartkeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecondaryPopupPolicyTest {
    @Test
    fun popupIsCenteredAboveTheOriginatingKey() {
        val placement = place(keyLeft = 100f, keyRight = 200f, keyTop = 100f,
            popupWidth = 80, popupHeight = 40)
        assertEquals(SecondaryPopupPolicy.Placement(x = 110, y = 56), placement)
    }

    @Test
    fun horizontalCenterIsClampedAtBothScreenEdges() {
        val left = place(keyLeft = 0f, keyRight = 40f, keyTop = 100f,
            popupWidth = 100, popupHeight = 40)
        assertEquals(0, left.x)
        assertEquals(56, left.y)

        val right = place(keyLeft = 260f, keyRight = 300f, keyTop = 100f,
            popupWidth = 100, popupHeight = 40)
        assertEquals(200, right.x)
        assertEquals(56, right.y)
    }

    @Test
    fun topRowUsesTheSideOfTheSameKeyWhenSpacePermits() {
        val right = place(keyLeft = 100f, keyRight = 140f, keyTop = 0f, keyBottom = 40f,
            popupWidth = 50, popupHeight = 30)
        assertEquals(SecondaryPopupPolicy.Placement(x = 144, y = 5), right)

        val left = place(keyLeft = 160f, keyRight = 200f, keyTop = 0f, keyBottom = 40f,
            popupWidth = 100, popupHeight = 30, viewWidth = 240)
        assertEquals(SecondaryPopupPolicy.Placement(x = 56, y = 5), left)
    }

    @Test
    fun tinyScreenFallbackRemainsBoundedAndAttachedToSameKey() {
        val placement = place(keyLeft = 0f, keyRight = 300f, keyTop = 0f, keyBottom = 40f,
            popupWidth = 300, popupHeight = 280, viewWidth = 300, viewHeight = 300)
        assertEquals(0, placement.x)
        assertEquals(20, placement.y)
        assertTrue(placement.x >= 0 && placement.y >= 0)
    }

    private fun place(
        keyLeft: Float,
        keyRight: Float,
        keyTop: Float,
        keyBottom: Float = keyTop + 50f,
        popupWidth: Int,
        popupHeight: Int,
        viewWidth: Int = 300,
        viewHeight: Int = 300
    ) = SecondaryPopupPolicy.place(
        keyLeft, keyTop, keyRight, keyBottom, popupWidth, popupHeight,
        viewWidth, viewHeight, gap = 4f
    )
}
