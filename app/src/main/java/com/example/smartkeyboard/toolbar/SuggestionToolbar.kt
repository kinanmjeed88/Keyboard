package com.example.smartkeyboard.toolbar

import android.content.Context
import android.graphics.Paint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.example.smartkeyboard.R

/**
 * الشريط العلوي الثابت الارتفاع (§3.10):
 * — صف اقتراحات لا يختفي حتى عند خلو النص.
 * — زر «ذكاء اصطناعي» يفتح قائمة الأدوات (تدقيق/رد/اختصار/إثراء/ترجمة).
 * — رقاقة إجراء «رد ذكي» عند توفر نص في الحافظة (§3.2).
 * — حالة رسالة/تقدم تحل محل الرقاقات دون تغيير الارتفاع.
 */
class SuggestionToolbar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onSuggestionSelected: ((String) -> Unit)? = null
    /** (الأداة، لغة الترجمة — تُملأ لاحقة فقط لـ TRANSLATE) */
    var onOpenAi: (() -> Unit)? = null
    var onClipboardAction: (() -> Unit)? = null
    var onClipboardAiAction: (() -> Unit)? = null

    private val chipContainer: LinearLayout
    private val aiToolsButton: TextView
    private val messageView: TextView
    private val suggestionsScroll: View

    private var clipboardChipVisible = false
    private var clipboardPreview: String = ""
    private var lastSuggestions: List<String> = emptyList()
    private var messageActive = false
    private val hideMessageRunnable = Runnable { showMessageInternal(null) }

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_suggestion_toolbar, this, true)
        chipContainer = findViewById(R.id.suggestions_chip_container)
        aiToolsButton = findViewById(R.id.ai_tools_button)
        messageView = findViewById(R.id.toolbar_message)
        suggestionsScroll = findViewById(R.id.suggestions_scroll)

        aiToolsButton.setOnClickListener { onOpenAi?.invoke() }
    }

    // ————— الاقتراحات —————

    fun setSuggestions(items: List<String>) {
        lastSuggestions = items
        renderChips()
    }

    /** Keep the writing-tools affordance visible but make its availability explicit. */
    fun setAiToolsEnabled(enabled: Boolean) {
        aiToolsButton.isEnabled = enabled
        aiToolsButton.alpha = if (enabled) 1f else 0.45f
    }

    /** إظهار/إخفاء إجراء الحافظة «رد ذكي» (§3.2) */
    fun setClipboardActionVisible(visible: Boolean, preview: String = "") {
        val normalizedPreview = if (visible) preview else ""
        if (clipboardChipVisible == visible && clipboardPreview == normalizedPreview) return
        clipboardChipVisible = visible
        clipboardPreview = normalizedPreview
        renderChips()
    }

    private fun renderChips() {
        // لا نقتحم حالة رسالة/تقدم نشطة أو منتقي لغات مفتوح (§3.10 استقرار الشريط)
        if (messageActive) return
        removeCallbacks(hideMessageRunnable)
        messageView.visibility = GONE
        suggestionsScroll.visibility = VISIBLE
        chipContainer.removeAllViews()

        if (clipboardChipVisible) {
            val preview = clipboardPreview.lineSequence().firstOrNull()?.trim().orEmpty()
            val label = if (preview.isEmpty()) {
                context.getString(R.string.clipboard_paste_chip)
            } else {
                context.getString(R.string.clipboard_paste_preview, preview.take(28))
            }
            val chip = buildChip(label, R.drawable.bg_chip_clipboard,
                onClick = { onClipboardAction?.invoke() },
                onLongClick = { onClipboardAiAction?.invoke() }
            )
            chip.maxWidth = (180 * resources.displayMetrics.density).toInt()
            chip.ellipsize = TextUtils.TruncateAt.END
            chip.contentDescription = context.getString(R.string.clipboard_chip_description)
            chipContainer.addView(chip)
        }
        val suggestionLimit = if (clipboardChipVisible) MAX_SUGGESTIONS - 1 else MAX_SUGGESTIONS
        for (s in lastSuggestions.take(suggestionLimit)) {
            val suggestion = buildChip(
                s,
                R.drawable.bg_chip,
                onClick = { onSuggestionSelected?.invoke(s) }
            )
            suggestion.textSize = 18f
            chipContainer.addView(suggestion, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
    }

    private fun buildChip(
        text: String,
        bgRes: Int,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null
    ): TextView {
        val tv = TextView(context).apply {
            this.text = text
            setTextColor(context.getColor(R.color.chip_text))
            textSize = 15f
            gravity = Gravity.CENTER
            setBackgroundResource(bgRes)
            val padH = (14 * resources.displayMetrics.density).toInt()
            val padV = (7 * resources.displayMetrics.density).toInt()
            setPadding(padH, padV, padH, padV)
            isSingleLine = true
            maxLines = 1
            setOnClickListener { onClick() }
            if (onLongClick != null) {
                setOnLongClickListener {
                    onLongClick.invoke()
                    true
                }
            }
        }
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        lp.marginEnd = (6 * resources.displayMetrics.density).toInt()
        tv.layoutParams = lp
        return tv
    }

    // ————— الرسائل والتقدم —————

    /** رسالة مؤقتة داخل الارتفاع الثابت (مثل «جارٍ التوليد…») */
    fun showMessage(text: String, isError: Boolean = false, autoHideMs: Long = 2500) {
        removeCallbacks(hideMessageRunnable)
        messageActive = true
        suggestionsScroll.visibility = GONE
        messageView.visibility = VISIBLE
        messageView.text = text
        messageView.setTextColor(
            context.getColor(if (isError) R.color.error else R.color.chip_text)
        )
        if (autoHideMs > 0) postDelayed(hideMessageRunnable, autoHideMs)
    }

    private fun showMessageInternal(text: String?) {
        if (text == null) {
            messageActive = false
            messageView.visibility = GONE
            suggestionsScroll.visibility = VISIBLE
            renderChips()
        }
    }

    /** إخفاء رسالة/تقدم واستعادة صف الاقتراحات فوراً */
    fun clearMessage() {
        removeCallbacks(hideMessageRunnable)
        messageActive = false
        messageView.visibility = GONE
        suggestionsScroll.visibility = VISIBLE
        aiToolsButton.visibility = VISIBLE
        renderChips()
    }

    // ————— قائمة أدوات الذكاء (§3.1–3.4) —————

    companion object {
        const val MAX_SUGGESTIONS = 3
    }
}

/**
 * بطاقة معاينة «قبل/بعد» (§3.1):
 * تعرض النتيجة مع أزرار التطبيق/التراجع/إلغاء/إعادة التوليد،
 * ويُطبَّق النص الأصلي عبر زر التراجع.
 */
class AiPreviewCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onApply: (() -> Unit)? = null
    var onUndo: (() -> Unit)? = null
    var onCancel: (() -> Unit)? = null
    var onCopy: (() -> Unit)? = null
    var onRegenerate: (() -> Unit)? = null

    private val beforeText: TextView
    private val afterText: TextView
    private val applyBtn: TextView
    private val undoBtn: TextView
    private val closeBtn: TextView
    private val regenBtn: TextView

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_ai_preview, this, true)
        beforeText = findViewById(R.id.preview_before)
        afterText = findViewById(R.id.preview_after)
        applyBtn = findViewById(R.id.preview_apply)
        undoBtn = findViewById(R.id.preview_undo)
        closeBtn = findViewById(R.id.preview_close)
        regenBtn = findViewById(R.id.preview_regen)

        beforeText.paintFlags = beforeText.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG

        findViewById<View>(R.id.preview_copy).setOnClickListener { onCopy?.invoke() }
        applyBtn.setOnClickListener { onApply?.invoke() }
        undoBtn.setOnClickListener { onUndo?.invoke() }
        closeBtn.setOnClickListener { onCancel?.invoke() }
        regenBtn.setOnClickListener { onRegenerate?.invoke() }
    }

    /** مرحلة المعاينة: قبل التطبيق */
    fun showReady(original: String, suggested: String) {
        beforeText.text = original
        afterText.text = suggested
        findViewById<View>(R.id.preview_scroll).scrollTo(0, 0)
        applyBtn.visibility = VISIBLE
        undoBtn.visibility = GONE
        closeBtn.visibility = VISIBLE
        regenBtn.visibility = VISIBLE
        visibility = VISIBLE
    }

    /** مرحلة ما بعد التطبيق: يصبح التراجع متاحاً */
    fun showApplied(original: String, applied: String) {
        beforeText.text = original
        afterText.text = applied
        applyBtn.visibility = GONE
        undoBtn.visibility = VISIBLE
        closeBtn.visibility = VISIBLE
        regenBtn.visibility = VISIBLE
        visibility = VISIBLE
    }

    fun hideCard() {
        visibility = GONE
    }

}
