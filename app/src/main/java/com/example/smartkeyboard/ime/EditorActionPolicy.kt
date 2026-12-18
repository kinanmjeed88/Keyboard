package com.example.smartkeyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Decides what Enter must do for the current editor, including its label. */
internal object EditorActionPolicy {
    data class Resolution(val editorAction: Int?, val label: String)

    private val newline = Resolution(null, "↵")

    fun resolve(info: EditorInfo?): Resolution {
        if (info == null) return newline
        return resolve(
            imeOptions = info.imeOptions,
            inputType = info.inputType,
            actionLabel = info.actionLabel?.toString(),
            actionId = info.actionId
        )
    }

    fun resolve(
        imeOptions: Int,
        inputType: Int,
        actionLabel: String? = null,
        actionId: Int = 0
    ): Resolution {
        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val multiLine = (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0

        val hasExplicitAction = action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED
        val hasCustomAction = action == EditorInfo.IME_ACTION_UNSPECIFIED && actionId != 0 &&
            !actionLabel.isNullOrBlank()

        // NO_ENTER_ACTION is an explicit request to keep Enter as a newline.
        // NONE and an unspecified action without a custom labelled action also
        // mean newline. An explicit DONE/SEND/SEARCH action still wins for a
        // multiline editor when NO_ENTER_ACTION was not set (Compose editors).
        if (noEnterAction || action == EditorInfo.IME_ACTION_NONE ||
            !hasExplicitAction && !hasCustomAction || multiLine && !hasExplicitAction
        ) return newline

        val resolvedAction = if (hasExplicitAction) action else actionId
        if (resolvedAction == EditorInfo.IME_ACTION_NONE ||
            resolvedAction == EditorInfo.IME_ACTION_UNSPECIFIED
        ) return newline

        val defaultLabel = when (resolvedAction) {
            EditorInfo.IME_ACTION_DONE -> "✓"
            EditorInfo.IME_ACTION_GO -> "→"
            EditorInfo.IME_ACTION_SEARCH -> "⌕"
            EditorInfo.IME_ACTION_SEND -> "➤"
            EditorInfo.IME_ACTION_NEXT -> "⇥"
            EditorInfo.IME_ACTION_PREVIOUS -> "⇤"
            else -> "•"
        }
        val customLabel = actionLabel?.trim()?.take(12)?.trimEnd()?.ifEmpty { null }
        return Resolution(resolvedAction, customLabel ?: defaultLabel)
    }
}
