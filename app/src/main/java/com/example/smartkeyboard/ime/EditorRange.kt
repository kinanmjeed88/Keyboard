package com.example.smartkeyboard.ime

/** InputConnection excludes the selection from both surrounding text calls. */
internal object EditorRange {
    fun read(start: Int, end: Int, anchor: Int, focus: Int, selected: String?,
             before: (Int) -> String?, after: (Int) -> String?): String? {
        val left = minOf(anchor, focus)
        val right = maxOf(anchor, focus)
        if (start < 0 || end < start || left < 0) return null
        if (right - left != (selected?.length ?: 0)) return null
        val prefixSize = (left - start).coerceAtLeast(0)
        val suffixSize = (end - right).coerceAtLeast(0)
        if (prefixSize > 12000 || suffixSize > 12000) return null
        val prefix = if (prefixSize == 0) "" else before(prefixSize) ?: return null
        val suffix = if (suffixSize == 0) "" else after(suffixSize) ?: return null
        if (prefix.length != prefixSize || suffix.length != suffixSize) return null
        val offset = minOf(start, left)
        return (prefix + selected.orEmpty() + suffix).substring(start - offset, end - offset)
    }
}
