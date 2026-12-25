package com.example.smartkeyboard.ime

import android.content.ClipDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.FrameLayout
import com.example.smartkeyboard.R
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.toolbar.SuggestionToolbar
import kotlinx.coroutines.CoroutineScope

/**
 * Manages clipboard reading, sensitive-extra filtering, quick-paste chip and ClipPanel.
 *
 * Capture and display are deliberately gated differently:
 *  - **Capturing** into history depends only on the clip itself (not marked sensitive by its
 *    source, history enabled). It must not depend on whether this keyboard happens to be
 *    visible or on which editor was last focused: copies made in other apps — including
 *    while the keyboard is hidden or another app is in front — are read at listener time,
 *    because the system clipboard only retains the newest clip. Polling at input-session
 *    start recovers the newest clip when a listener event was missed entirely.
 *  - **Showing/pasting** stays gated by the destination editor (active input, not a
 *    sensitive/blocked field), exactly as before.
 */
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

    /** Fingerprint of the last clip actually stored in history; see [ClipboardCapturePolicy]. */
    private var lastStoredFingerprint: String? = null

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        chipPolicy.onNewClipboardItem()
        capturePrimaryClip(force = true)
        updateChip()
    }

    init {
        history.onChange = { panel?.render() }
    }

    fun startListening() {
        clipboard.addPrimaryClipChangedListener(clipListener)
        pollPrimaryClip()
    }

    fun stopListening() {
        clipboard.removePrimaryClipChangedListener(clipListener)
    }

    suspend fun reloadHistory() {
        history.reload()
    }

    /**
     * Raw primary-clip texts with no input/editor gating. Only the source's sensitive-extra
     * marker (and unreadable/non-text clips) rejects a clip here.
     */
    private fun readPrimaryClipTexts(): List<String> {
        return try {
            val clip = clipboard.primaryClip ?: return emptyList()
            if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
                return emptyList()
            }
            val perItem = (0 until clip.itemCount)
                .mapNotNull { clip.getItemAt(it).text?.toString() }
                .filter { it.isNotEmpty() }
            if (perItem.isNotEmpty()) {
                perItem
            } else if (
                clip.description.hasMimeType(ClipDescription.MIME_TYPE_TEXT_PLAIN) ||
                clip.description.hasMimeType(ClipDescription.MIME_TYPE_TEXT_HTML)
            ) {
                // HTML-only (or otherwise text-coercible) clips carry no item.text.
                clip.coerceToText(context)?.toString()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { listOf(it) }
                    ?: emptyList()
            } else {
                emptyList()
            }
        } catch (_: RuntimeException) {
            emptyList()
        }
    }

    /** Texts available to show/paste into the current editor (destination-gated). */
    fun clipboardTexts(): List<String> {
        if (!isInputActive() || isClipboardBlocked()) return emptyList()
        return readPrimaryClipTexts()
    }

    fun getClipboardText(): String = clipboardTexts().joinToString("\n")

    /**
     * Store the current primary clip if history is enabled. Listener events force the store
     * (a fresh copy always counts, even of identical text); polls store only when the clip
     * differs from the last stored one. See [ClipboardCapturePolicy].
     */
    private fun capturePrimaryClip(force: Boolean) {
        val texts = readPrimaryClipTexts().filter { it.isNotBlank() }
        if (texts.isEmpty() || !prefs.historyEnabled) return
        val toStore = if (force) {
            texts
        } else {
            ClipboardCapturePolicy.textsToStoreOnPoll(texts, lastStoredFingerprint)
        }
        if (toStore.isEmpty()) return
        lastStoredFingerprint = ClipboardCapturePolicy.fingerprint(texts)
        toStore.forEach(history::add)
    }

    /** Poll-style capture used when the panel opens or history is (just) enabled. */
    fun captureClip() = capturePrimaryClip(force = false)

    /** Recover the newest clip at input-session start; a no-op if it is already stored. */
    fun pollPrimaryClip() = capturePrimaryClip(force = false)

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
            // Record immediately instead of relying solely on the change listener (which
            // is also forced when it fires; history de-duplicates by text).
            chipPolicy.onNewClipboardItem()
            capturePrimaryClip(force = true)
            updateChip()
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

    /** Explicit dismissal (× button / consumed paste): sticks for this clip generation. */
    fun dismissChip() {
        chipPolicy.dismiss()
        toolbar()?.setClipboardActionVisible(false)
    }

    /** Transient hiding (typing, panels, blocked editors): cleared by the next session. */
    fun hideChipImplicitly() {
        chipPolicy.hideImplicitly()
        toolbar()?.setClipboardActionVisible(false)
    }

    /** New input session: re-offer the current clip and recover any missed newest clip. */
    fun onInputSessionStarted() {
        chipPolicy.onInputSessionStarted()
        pollPrimaryClip()
        updateChip()
    }

    /** Session ended: hide without latching dismissal for the current clip generation. */
    fun onInputSessionEnded() {
        chipPolicy.onInputSessionEnded()
        updateChip()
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
        hideChipImplicitly()
        onBeforeOpenPanel()
        pollPrimaryClip()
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
