package com.example.smartkeyboard.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.FrameLayout
import com.example.smartkeyboard.R
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.toolbar.SuggestionToolbar
import kotlinx.coroutines.CoroutineScope

/** Manages clipboard reading, sensitive-extra filtering, quick-paste chip and ClipPanel. */
internal class ClipboardController(
    private val context: Context,
    scope: CoroutineScope,
    private val prefs: SecurePrefs,
    private val appSettings: AppSettings,
    private val clipboard: ClipboardManager,
    private val container: () -> FrameLayout?,
    private val toolbar: () -> SuggestionToolbar?,
    private val isInputActive: () -> Boolean,
    private val isClipboardBlocked: () -> Boolean,
    private val isSensitiveField: () -> Boolean,
    private val onBeforeOpenPanel: () -> Unit,
    private val onPanelClosed: () -> Unit,
    private val onPasteToEditor: (String) -> Unit,
    private val onEditorModeChanged: (PanelEditorHost, Boolean) -> Unit,
    private val onVisibilityChanged: () -> Unit
) {
    val history = ClipHistory(scope, prefs)
    private val chipPolicy = ClipboardChipPolicy()
    var panel: ClipPanel? = null
        private set

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        chipPolicy.onNewClipboardItem()
        captureClip()
        updateChip()
    }

    init {
        history.onChange = { panel?.render() }
    }

    fun startListening() {
        clipboard.addPrimaryClipChangedListener(clipListener)
    }

    fun stopListening() {
        clipboard.removePrimaryClipChangedListener(clipListener)
    }

    suspend fun reloadHistory() {
        history.reload()
    }

    fun clipboardTexts(): List<String> {
        if (!isInputActive() || isClipboardBlocked()) return emptyList()
        return try {
            val clip = clipboard.primaryClip ?: return emptyList()
            if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
                return emptyList()
            }
            (0 until clip.itemCount)
                .mapNotNull { clip.getItemAt(it).text?.toString() }
                .filter { it.isNotEmpty() }
        } catch (_: RuntimeException) {
            emptyList()
        }
    }

    fun getClipboardText(): String = clipboardTexts().joinToString("\n")

    fun captureClip() {
        if (!isInputActive() || isClipboardBlocked() || !prefs.historyEnabled) return
        clipboardTexts().forEach(history::add)
    }

    fun copyText(text: String?) {
        if (!isInputActive()) return
        if (isSensitiveField() || text.isNullOrEmpty()) {
            toolbar()?.showMessage(
                if (isSensitiveField()) context.getString(R.string.error_sensitive_field)
                else "حدّد نصاً لنسخه.",
                isError = true
            )
            return
        }
        try {
            clipboard.setPrimaryClip(ClipData.newPlainText("text", text))
            toolbar()?.showCopyConfirmation()
        } catch (_: RuntimeException) {
            toolbar()?.showMessage("تعذر النسخ إلى حافظة النظام.", isError = true)
        }
    }

    fun pasteClipboard() {
        if (!isInputActive() || isClipboardBlocked()) return
        val text = getClipboardText()
        if (text.isBlank()) return
        onPasteToEditor(text)
        dismissChip()
    }

    fun dismissChip() {
        chipPolicy.dismiss()
        toolbar()?.setClipboardActionVisible(false)
    }

    fun updateChip() {
        val tb = toolbar() ?: return
        val mayShow = chipPolicy.shouldShow(
            hasClipboardText = true,
            inputViewActive = isInputActive(),
            clipboardAllowed = !isClipboardBlocked(),
            quickActionEnabled = appSettings.clipboardQuickActionEnabled
        )
        val text = if (mayShow) getClipboardText() else ""
        tb.setClipboardActionVisible(text.isNotBlank(), text)
    }

    fun openPanel() {
        if (!isInputActive() || isClipboardBlocked()) {
            toolbar()?.showMessage(context.getString(R.string.error_sensitive_field), isError = true)
            return
        }
        val target = container() ?: return
        dismissChip()
        onBeforeOpenPanel()
        captureClip()
        val created = ClipPanel(
            context = target.context,
            history = history,
            prefs = prefs,
            capture = ::captureClip,
            paste = { text ->
                if (isInputActive() && !isClipboardBlocked()) onPasteToEditor(text)
                closePanel()
            },
            close = ::closePanel
        )
        created.onEditorModeChanged = { active -> onEditorModeChanged(created, active) }
        panel = created
        target.addView(created, FrameLayout.LayoutParams(-1, -1))
        onVisibilityChanged()
    }

    fun closePanel() {
        val existing = panel ?: return
        container()?.removeView(existing)
        panel = null
        onPanelClosed()
        onVisibilityChanged()
    }
}
