package com.example.smartkeyboard.ime

/**
 * Contract implemented by IME panels that host an inline EditText routed from
 * the soft keyboard (e.g., clipboard editing and translation language search).
 */
internal interface PanelEditorHost {
    var onEditorModeChanged: ((Boolean) -> Unit)?
    fun commitToActiveEditor(text: String): Boolean
    fun backspaceActiveEditor(): Boolean
    fun enterActiveEditor(): Boolean
    fun editorModeHeightPx(maxPx: Int): Int
}
