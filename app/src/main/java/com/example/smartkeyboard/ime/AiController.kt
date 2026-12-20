package com.example.smartkeyboard.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import com.example.smartkeyboard.R
import com.example.smartkeyboard.ai.AiProvider
import com.example.smartkeyboard.ai.AiTask
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.toolbar.AiPreviewCard
import com.example.smartkeyboard.toolbar.SuggestionToolbar
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Coordinates AI writing tasks, verified editor-range replacement/undo,
 * optional SSE streaming preview updates, and opt-in one-tap proofread prompts
 * (no silent network send ever occurs without an explicit user tap).
 */
internal class AiController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val aiProvider: AiProvider,
    private val appSettings: AppSettings,
    private val inputConnection: () -> InputConnection?,
    private val toolbar: () -> SuggestionToolbar?,
    private val previewCard: () -> AiPreviewCard?,
    private val editorPolicy: () -> InputHelper.Policy,
    private val isInputActive: () -> Boolean,
    private val currentGeneration: () -> Long,
    private val selectionStart: () -> Int,
    private val selectionEnd: () -> Int,
    private val updateSelection: (Int, Int) -> Unit,
    private val clipboardText: () -> String,
    private val dismissClipboardChip: () -> Unit,
    private val hideEmoji: () -> Unit,
    private val refreshSuggestions: () -> Unit
) {
    data class AiTarget(
        val aiInput: String,
        val fieldText: String,
        val start: Int,
        val end: Int,
        val hadSelection: Boolean,
        val session: Long,
        val cursor: Int? = null
    )

    private data class PendingUndo(
        val original: String,
        val start: Int,
        val inserted: String,
        val session: Long
    )

    private data class AutoProofRequest(
        val session: Long,
        val start: Int,
        val end: Int,
        val text: String
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var aiJob: Job? = null
    private var autoProofJob: Job? = null
    private var aiRequestId = 0L
    private var currentTarget: AiTarget? = null
    private var currentTask: AiTask? = null
    private var pendingUndo: PendingUndo? = null
    private var pendingAutoProof: AutoProofRequest? = null
    private var lastAutoProofKey: String? = null
    var lastAiResult: String? = null
        private set
    var autoProofSuppressed: Boolean = false

    fun canUseAi(automatic: Boolean): Boolean {
        if (!isInputActive() || !appSettings.aiToolsEnabled) return false
        val policy = editorPolicy()
        return if (automatic) {
            appSettings.autoProofreadEnabled && !policy.automaticAiBlocked
        } else {
            !policy.manualAiBlocked
        }
    }

    fun isPreviewVisible(): Boolean = previewCard()?.visibility == android.view.View.VISIBLE

    fun cancelAutoProof() {
        autoProofJob?.cancel()
        autoProofJob = null
        pendingAutoProof = null
    }

    fun clearLastAutoProofKey() {
        lastAutoProofKey = null
    }

    fun cancelAll() {
        aiRequestId++
        aiJob?.cancel()
        aiJob = null
        cancelAutoProof()
    }

    fun resetState() {
        currentTarget = null
        currentTask = null
        pendingUndo = null
        lastAiResult = null
        pendingAutoProof = null
        autoProofSuppressed = false
        lastAutoProofKey = null
        previewCard()?.hideCard()
        toolbar()?.clearMessage()
    }

    fun onManualAiBlocked() {
        aiRequestId++
        aiJob?.cancel()
        aiJob = null
        currentTarget = null
        currentTask = null
        lastAiResult = null
        previewCard()?.hideCard()
    }

    fun regenerate() {
        currentTask?.let { startTask(it, currentTarget) }
    }

    fun startTask(
        task: AiTask,
        previous: AiTarget? = null,
        fromClipboard: Boolean = false
    ) {
        hideEmoji()
        if (!canUseAi(automatic = false)) {
            val message = when {
                editorPolicy().sensitive -> context.getString(R.string.error_sensitive_field)
                !appSettings.aiToolsEnabled -> "أدوات الذكاء الاصطناعي متوقفة من الإعدادات."
                else -> "لا يمكن استخدام AI في هذا الحقل."
            }
            toolbar()?.showMessage(message, isError = true)
            return
        }
        cancelAutoProof()
        val session = currentGeneration()
        if (previous != null && previous.session != session) return

        val target: AiTarget = previous ?: if (task is AiTask.ReplyToClipboard || fromClipboard) {
            if (task is AiTask.ReplyToClipboard &&
                (selectionStart() != selectionEnd() || !inputConnection()?.getSelectedText(0).isNullOrEmpty())
            ) {
                toolbar()?.showMessage("أزل التحديد أو استخدم «رد على النص» بدل رد الحافظة.", true)
                return
            }
            val clip = clipboardText()
            if (clip.isBlank()) {
                toolbar()?.showMessage(context.getString(R.string.error_no_clipboard), isError = true)
                return
            }
            AiTarget(clip, clip, -1, -1, hadSelection = false, session = session)
        } else {
            captureTarget() ?: run {
                toolbar()?.showMessage("لا يوجد نص صالح للمعالجة.", isError = true)
                return
            }
        }
        if (target.session != session) return
        if (target.aiInput.length > AiProvider.MAX_INPUT_CHARS) {
            toolbar()?.showMessage("حدّد نصاً أقصر من ٦٠٠٠ حرف لتجنب اقتطاعه.", true)
            return
        }

        val requestId = ++aiRequestId
        currentTarget = target
        currentTask = task
        if (previous == null) pendingUndo = null
        lastAiResult = null
        previewCard()?.hideCard()
        toolbar()?.showMessage(context.getString(R.string.generating), autoHideMs = 0)

        val useStreaming = appSettings.aiStreamingEnabled
        val lastStreamUiMs = AtomicLong(0L)
        aiJob?.cancel()
        aiJob = scope.launch {
            try {
                val result = if (useStreaming) {
                    aiProvider.runStreaming(task, target.aiInput) { partial ->
                        val now = System.currentTimeMillis()
                        val prev = lastStreamUiMs.get()
                        if (now - prev >= STREAM_THROTTLE_MS && lastStreamUiMs.compareAndSet(prev, now)) {
                            mainHandler.post {
                                if (isCurrentGeneration(session) && requestId == aiRequestId &&
                                    canUseAi(automatic = false)
                                ) {
                                    toolbar()?.clearMessage()
                                    dismissClipboardChip()
                                    previewCard()?.showStreaming(target.fieldText, partial)
                                }
                            }
                        }
                    }
                } else {
                    aiProvider.run(task, target.aiInput)
                }
                if (!isCurrentGeneration(session) || requestId != aiRequestId ||
                    !canUseAi(automatic = false)
                ) return@launch
                result.onSuccess { text ->
                    if (text.isBlank()) {
                        previewCard()?.hideCard()
                        toolbar()?.showMessage("لم يُرجع الخادم نصاً صالحاً.", isError = true)
                    } else {
                        lastAiResult = text
                        toolbar()?.clearMessage()
                        dismissClipboardChip()
                        previewCard()?.showReady(target.fieldText, text)
                    }
                }.onFailure { error ->
                    previewCard()?.hideCard()
                    toolbar()?.showMessage(error.message ?: "حدث خطأ غير متوقع", isError = true)
                }
            } catch (_: CancellationException) {
                // Cancelled by a newer request, session switch, or closing the IME.
            }
        }
    }

    /**
     * Opt-in punctuation prompt: never transmits text automatically over the network.
     * Instead it surfaces a one-tap confirmation prompt in the toolbar (§5 compliant).
     */
    fun scheduleAutoProof(textBefore: String) {
        if (!canUseAi(automatic = true) || autoProofSuppressed ||
            !AutoProofPolicy.shouldSchedule(textBefore)
        ) {
            autoProofJob?.cancel()
            return
        }
        val sentence = AutoProofPolicy.currentSentence(textBefore) ?: return
        val cursor = selectionEnd()
        val start = cursor - textBefore.length + sentence.start
        val end = start + sentence.text.length
        if (cursor < 0 || start < 0 || end != cursor) return
        val request = AutoProofRequest(currentGeneration(), start, end, sentence.text)
        val key = "${request.session}:$start:${sentence.text}"
        if (lastAutoProofKey == key) return
        lastAutoProofKey = key
        pendingAutoProof = request
        autoProofJob?.cancel()
        autoProofJob = scope.launch {
            delay(AUTO_PROOF_DELAY_MS)
            if (pendingAutoProof != request ||
                !isCurrentGeneration(request.session) || !canUseAi(automatic = true)
            ) return@launch
            val ic = inputConnection() ?: return@launch
            val latest = ic.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString() ?: return@launch
            val current = AutoProofPolicy.currentSentence(latest) ?: return@launch
            val currentStart = selectionEnd() - latest.length + current.start
            if (selectionStart() != selectionEnd() || selectionEnd() != request.end ||
                currentStart != request.start || current.text != request.text
            ) return@launch
            if (readFieldRange(request.start, request.end) != request.text) return@launch
            val target = AiTarget(
                aiInput = request.text,
                fieldText = request.text,
                start = request.start,
                end = request.end,
                hadSelection = false,
                session = request.session,
                cursor = request.end
            )
            toolbar()?.showActionPrompt(
                text = "تدقيق الجملة؟ اضغط للتأكيد",
                onAction = {
                    if (isCurrentGeneration(request.session) && canUseAi(automatic = false) &&
                        selectionStart() == request.end && selectionEnd() == request.end &&
                        readFieldRange(request.start, request.end) == request.text
                    ) {
                        startTask(AiTask.Proofread, target)
                    } else {
                        toolbar()?.showMessage("تغيّر النص قبل بدء التدقيق.", isError = true)
                    }
                }
            )
        }
    }

    fun applyResult() {
        val target = currentTarget ?: return
        val newText = lastAiResult?.takeIf { it.isNotBlank() } ?: return
        if (!isCurrentGeneration(target.session) || !canUseAi(automatic = false)) return
        val ic = inputConnection() ?: return
        val previousUndo = pendingUndo
        autoProofSuppressed = true
        cancelAutoProof()

        ic.beginBatchEdit()
        try {
            if (target.start >= 0 && target.end > target.start) {
                val selected = ic.getSelectedText(0)?.toString()
                val curStart = selectionStart()
                val curEnd = selectionEnd()
                val liveSelection = target.hadSelection && selected == target.fieldText &&
                    min(curStart, curEnd) == target.start && max(curStart, curEnd) == target.end
                val selectionChanged = !target.hadSelection &&
                    (curStart != curEnd || !selected.isNullOrEmpty())
                val cursorChanged = !target.hadSelection && target.cursor != null &&
                    (curStart != target.cursor || curEnd != target.cursor)
                if (target.hadSelection && !liveSelection || selectionChanged || cursorChanged ||
                    !target.hadSelection && readFieldRange(target.start, target.end) != target.fieldText
                ) {
                    toolbar()?.showMessage(
                        "تغيّر النص أو التحديد. أعد تحديد النص الأصلي أو انسخ النتيجة.", true
                    )
                    return
                }
                if ((!liveSelection && !ic.setSelection(target.start, target.end)) ||
                    !ic.commitText(newText, 1)
                ) {
                    toolbar()?.showMessage("رفض المحرّر الاستبدال. يمكنك نسخ النتيجة.", true)
                    return
                }
                val newCursor = target.start + newText.length
                ic.setSelection(newCursor, newCursor)
                updateSelection(newCursor, newCursor)
                val original = if (previousUndo != null &&
                    previousUndo.session == target.session &&
                    previousUndo.start == target.start &&
                    previousUndo.inserted == target.fieldText
                ) previousUndo.original else target.fieldText
                pendingUndo = PendingUndo(original, target.start, newText, target.session)
            } else {
                val cursor = selectionEnd()
                if (cursor < 0 || selectionStart() != selectionEnd() ||
                    !ic.getSelectedText(0).isNullOrEmpty() || !ic.commitText(newText, 1)
                ) {
                    toolbar()?.showMessage("ضع المؤشر في موضع الإدراج ثم أعد المحاولة.", true)
                    return
                }
                val newCursor = cursor + newText.length
                updateSelection(newCursor, newCursor)
                pendingUndo = PendingUndo("", cursor, newText, target.session)
            }
        } finally {
            ic.endBatchEdit()
        }

        pendingUndo?.let { undo ->
            currentTarget = target.copy(
                fieldText = newText,
                start = undo.start,
                end = undo.start + newText.length,
                hadSelection = false,
                cursor = undo.start + newText.length
            )
        }
        dismissClipboardChip()
        previewCard()?.showApplied(target.fieldText, newText)
        toolbar()?.clearMessage()
        refreshSuggestions()
    }

    fun undoReplacement() {
        val undo = pendingUndo ?: run {
            previewCard()?.hideCard()
            return
        }
        if (!isCurrentGeneration(undo.session)) return
        val ic = inputConnection() ?: return
        val insertedLength = undo.inserted.length
        autoProofSuppressed = true
        cancelAutoProof()
        ic.beginBatchEdit()
        try {
            val current = if (insertedLength > 0) {
                readFieldRange(undo.start, undo.start + insertedLength)
            } else ""
            if (current != undo.inserted) {
                toolbar()?.showMessage("تعذر التراجع: تغيّر النص بعد التطبيق.", isError = true)
                return
            }
            if (!ic.setSelection(undo.start, undo.start + insertedLength) ||
                !ic.commitText(undo.original, 1)
            ) {
                toolbar()?.showMessage("رفض المحرّر التراجع.", true)
                return
            }
            val newCursor = undo.start + undo.original.length
            ic.setSelection(newCursor, newCursor)
            updateSelection(newCursor, newCursor)
        } finally {
            ic.endBatchEdit()
        }
        pendingUndo = null
        currentTarget = null
        currentTask = null
        lastAiResult = null
        previewCard()?.hideCard()
        toolbar()?.clearMessage()
        refreshSuggestions()
    }

    fun dismissPreview() {
        aiRequestId++
        aiJob?.cancel()
        aiJob = null
        previewCard()?.hideCard()
        currentTarget = null
        currentTask = null
        lastAiResult = null
        toolbar()?.clearMessage()
    }

    private fun captureTarget(): AiTarget? {
        if (!isInputActive() || editorPolicy().manualAiBlocked) return null
        val ic = inputConnection() ?: return null
        val session = currentGeneration()
        val selected = ic.getSelectedText(0)?.toString()
        var curStart = selectionStart()
        var curEnd = selectionEnd()
        if (!selected.isNullOrEmpty() || curStart != curEnd) {
            if (selected.isNullOrBlank()) return null
            if (min(curStart, curEnd) < 0 ||
                max(curStart, curEnd) - min(curStart, curEnd) != selected.length
            ) {
                val snapshot = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return null
                if (snapshot.startOffset < 0 ||
                    min(snapshot.selectionStart, snapshot.selectionEnd) < 0 ||
                    abs(snapshot.selectionEnd - snapshot.selectionStart) != selected.length
                ) return null
                curStart = snapshot.startOffset + snapshot.selectionStart
                curEnd = snapshot.startOffset + snapshot.selectionEnd
                updateSelection(curStart, curEnd)
            }
            val start = min(curStart, curEnd)
            val end = max(curStart, curEnd)
            if (readFieldRange(start, end) != selected) return null
            return AiTarget(selected, selected, start, end, hadSelection = true, session = session)
        }

        val before = ic.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(InputHelper.CONTEXT_MAX, 0)?.toString().orEmpty()
        if (before.isBlank() && after.isBlank()) return null
        val cursor = selectionEnd()
        if (cursor < 0) return null
        val start = cursor - before.length
        val end = cursor + after.length
        if (start < 0 || end < start) return null
        val fieldText = before + after
        if (readFieldRange(start, end) != fieldText) return null
        return AiTarget(
            fieldText, fieldText, start, end, hadSelection = false,
            session = session, cursor = cursor
        )
    }

    private fun readFieldRange(start: Int, end: Int): String? {
        val ic = inputConnection() ?: return null
        return try {
            EditorRange.read(
                start, end, selectionStart(), selectionEnd(), ic.getSelectedText(0)?.toString(),
                { ic.getTextBeforeCursor(it, 0)?.toString() },
                { ic.getTextAfterCursor(it, 0)?.toString() }
            )
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun isCurrentGeneration(generation: Long): Boolean =
        isInputActive() && generation == currentGeneration()

    companion object {
        private const val AUTO_PROOF_DELAY_MS = 1200L
        private const val STREAM_THROTTLE_MS = 50L
    }
}
