package com.example.smartkeyboard.keyboard

/**
 * Physical horizontal geometry shared by drawing and hit-testing.
 * Layout arrays are already in physical left-to-right order (Arabic 101: ض، ص، ث…);
 * RTL text input must not mirror those arrays a second time.
 */
internal object KeyboardPlacementPolicy {
    data class HorizontalCell(val left: Float, val right: Float)

    fun placeRow(width: Float, horizontalPadding: Float, weights: List<Float>): List<HorizontalCell> {
        require(width > 0f && horizontalPadding >= 0f && weights.isNotEmpty())
        require(weights.all { it > 0f && it.isFinite() })
        val usable = (width - 2f * horizontalPadding).coerceAtLeast(0f)
        val totalWeight = weights.sumOf { it.toDouble() }.toFloat()
        require(totalWeight > 0f && totalWeight.isFinite())
        var cumulative = 0f
        return weights.map { weight ->
            val cellWidth = usable * weight / totalWeight
            val left = horizontalPadding + cumulative
            cumulative += cellWidth
            HorizontalCell(left, left + cellWidth)
        }
    }
}
