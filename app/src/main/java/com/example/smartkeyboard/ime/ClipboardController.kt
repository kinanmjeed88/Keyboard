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

    /**
     * Single decision point for history capture. The persisted fingerprint hash survives
     * process death, so polls never resurrect a deleted clip. See [ClipboardCaptureCoordinator].
     */
    private val captureCoordinator = ClipboardCaptureCoordinator(
        initialFingerprintHash = prefs.clipFingerprintHash.takeIf { it.isNotEmpty() },
        persistHash = { hash -> prefs.clipFingerprintHash = hash.orEmpty() }
    )

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        chipPolicy.onNewClipboardItem()
        captureCurrentClip(CaptureSource.LISTENER)
        refreshChip()
    }

    init {
        history.onChange = { panel?.render() }
    }

    fun startListening() {
        clipboard.addPrimaryClipChangedListener(clipListener)
        captureCurrentClip(CaptureSource.POLL)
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
            val hasTextMime = clip.description.hasMimeType("text/plain") ||
                clip.description.hasMimeType("text/html")
            (0 until clip.itemCount).mapNotNull { index ->
                val item = clip.getItemAt(index)
                item.text?.toString()?.takeIf { it.isNotEmpty() }
                    // HTML-only clips carry no item.text; recover their plain text.
                    ?: if (hasTextMime) {
                        item.htmlText?.let(HtmlTextConverter::toPlainText)?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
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

    /** Observe the current primary clip for [source] and store whatever the coordinator admits. */
    private fun captureCurrentClip(source: CaptureSource) {
        val toStore = captureCoordinator.decide(
            readPrimaryClipTexts(), source, prefs.historyEnabled
        )
        toStore.forEach(history::add)
    }

    /** Record text this keyboard just copied, without re-reading the system clipboard. */
    private fun captureOwnCopy(text: String) {
        val toStore = captureCoordinator.decide(
            listOf(text), CaptureSource.OWN_COPY, prefs.historyEnabled
        )
        toStore.forEach(history::add)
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
            // Record through the coordinator now; the listener echo it triggers is
            // recognised there and not stored twice.
            chipPolicy.onNewClipboardItem()
            captureOwnCopy(text)
            refreshChip()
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
        onPasteConsumed()
    }

    // ——— Semantic chip events (the only chip API other components should call) ———

    /** User typed/committed text: hide the chip for this session only. */
    fun onUserTyped() = hideChipNow()

    /** Another panel/preview is opening: hide the chip for this session only. */
    fun onPanelOpening() = hideChipNow()

    /** Current editor blocks clipboard access: hide until a usable editor/session. */
    fun onBlockedEditor() = hideChipNow()

    /** The × button: sticks for this clip generation across sessions. */
    fun onExplicitDismiss() = dismissChipNow()

    /** The clip was consumed by a paste: sticks for this clip generation. */
    fun onPasteConsumed() = dismissChipNow()

    private fun dismissChipNow() {
        chipPolicy.dismiss()
        toolbar()?.setClipboardActionVisible(false)
    }

    private fun hideChipNow() {
        chipPolicy.hideImplicitly()
        toolbar()?.setClipboardActionVisible(false)
    }

    /** New input session: re-offer the current clip and recover any missed newest clip. */
    fun onInputSessionStarted() {
        chipPolicy.onInputSessionStarted()
        captureCurrentClip(CaptureSource.POLL)
        refreshChip()
    }

    /** Session ended: hide without latching dismissal for the current clip generation. */
    fun onInputSessionEnded() {
        refreshChip()
    }

    fun refreshChip() {
        val tb = toolbar() ?: return
        val text = if (isInputActive() && !isClipboardBlocked()) getClipboardText() else ""
        val mayShow = chipPolicy.shouldShow(
            hasClipboardText = text.isNotBlank(),
            inputViewActive = isInputActive(),
            clipboardAllowed = !isClipboardBlocked(),
            quickActionEnabled = appSettings.clipboardQuickActionEnabled
        )
        tb.setClipboardActionVisible(mayShow, if (mayShow) text else "")
    }

    fun openPanel() {
        if (!isInputActive() || isClipboardBlocked()) {
            toolbar()?.showMessage(context.getString(R.string.error_sensitive_field), isError = true)
            return
        }
        val target = container() ?: return
        onPanelOpening()
        onBeforeOpenPanel()
        captureCurrentClip(CaptureSource.POLL)
        val created = ClipPanel(
            context = target.context,
            history = history,
            prefs = prefs,
            capture = { captureCurrentClip(CaptureSource.POLL) },
            onHistoryCleared = {
                captureCoordinator.onHistoryCleared(readPrimaryClipTexts())
            },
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
