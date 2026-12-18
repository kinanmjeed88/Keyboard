package com.example.smartkeyboard.ime

/**
 * Small, dependency-free extended-grapheme approximation for Backspace.
 * It covers the clusters relevant to keyboard input (combining marks, emoji
 * ZWJ sequences, flags, keycaps, Hangul and CRLF) and returns UTF-16 lengths,
 * which is the unit used by InputConnection.deleteSurroundingText.
 */
internal object BackspacePolicy {
    private const val CR = 0x0D
    private const val LF = 0x0A
    private const val ZWJ = 0x200D

    private data class CodePoint(val start: Int, val value: Int)

    fun deletionLength(beforeCursor: String): Int {
        if (beforeCursor.isEmpty()) return 0
        val points = ArrayList<CodePoint>()
        var index = 0
        while (index < beforeCursor.length) {
            val value = Character.codePointAt(beforeCursor, index)
            points += CodePoint(index, value)
            index += Character.charCount(value)
        }
        if (points.isEmpty()) return 0

        var clusterStart = 0
        var regionalRun = if (isRegionalIndicator(points[0].value)) 1 else 0
        for (i in 1 until points.size) {
            val previous = points[i - 1].value
            val current = points[i].value
            val joins = when {
                previous == CR && current == LF -> true
                isControl(previous) || isControl(current) -> false
                isExtend(current) || isSpacingMark(current) || current == ZWJ -> true
                isPrepend(previous) -> true
                // Treat a ZWJ sequence as one user-perceived character. The
                // broad pictographic check is intentional for emoji fonts that
                // add new code points before Android's Unicode data updates.
                previous == ZWJ -> true
                isRegionalIndicator(previous) && isRegionalIndicator(current) ->
                    regionalRun % 2 == 1
                isHangulL(previous) &&
                    (isHangulL(current) || isHangulV(current) ||
                        isHangulLV(current) || isHangulLVT(current)) -> true
                (isHangulLV(previous) || isHangulV(previous)) &&
                    (isHangulV(current) || isHangulT(current)) -> true
                isHangulLVT(previous) && isHangulT(current) -> true
                else -> false
            }
            if (!joins) clusterStart = i
            regionalRun = if (isRegionalIndicator(current)) {
                if (isRegionalIndicator(previous)) regionalRun + 1 else 1
            } else 0
        }
        return beforeCursor.length - points[clusterStart].start
    }

    private fun isControl(codePoint: Int): Boolean =
        codePoint == CR || codePoint == LF || codePoint == 0x2028 || codePoint == 0x2029 ||
            codePoint == 0x200B || Character.getType(codePoint) == Character.CONTROL.toInt()

    private fun isExtend(codePoint: Int): Boolean {
        val type = Character.getType(codePoint)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt() ||
            codePoint in 0xFE00..0xFE0F || codePoint in 0xE0100..0xE01EF ||
            codePoint in 0x1F3FB..0x1F3FF || codePoint == 0x20E3
    }

    private fun isSpacingMark(codePoint: Int): Boolean =
        Character.getType(codePoint) == Character.COMBINING_SPACING_MARK.toInt()

    private fun isPrepend(codePoint: Int): Boolean =
        codePoint in 0x0600..0x0605 || codePoint == 0x06DD || codePoint == 0x070F ||
            codePoint == 0x08E2 || codePoint == 0x110BD || codePoint == 0x110CD

    private fun isRegionalIndicator(codePoint: Int): Boolean =
        codePoint in 0x1F1E6..0x1F1FF

    private fun isHangulL(cp: Int) = cp in 0x1100..0x115F || cp in 0xA960..0xA97C
    private fun isHangulV(cp: Int) = cp in 0x1160..0x11A7 || cp in 0xD7B0..0xD7C6
    private fun isHangulT(cp: Int) = cp in 0x11A8..0x11FF || cp in 0xD7CB..0xD7FB
    private fun isHangulLV(cp: Int) = cp in 0xAC00..0xD7A3 && (cp - 0xAC00) % 28 == 0
    private fun isHangulLVT(cp: Int) = cp in 0xAC00..0xD7A3 && (cp - 0xAC00) % 28 != 0
}
