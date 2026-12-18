package com.example.smartkeyboard.toolbar

import android.content.Context
import android.graphics.Paint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.example.smartkeyboard.R

/** Fixed-height tools plus a plain, horizontally scrollable suggestion strip. */
class SuggestionToolbar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onSuggestionSelected: ((String) -> Unit)? = null
    var onOpenAi: (() -> Unit)? = null
    var onClipboardAction: (() -> Unit)? = null
    var onClipboardAiAction: (() -> Unit)? = null
    var onClipboardDismiss: (() -> Unit)? = null

    private val chipContainer: LinearLayout
    private val aiToolsButton: ImageButton
    private val messageView: TextView
    private val suggestionsScrolls: List<View>
    private val resizeHandle: View
    private val secondaryChipContainer: LinearLayout
    private val suggestionsRow: View

    private var suggestionStripEnabled = true
    private var clipboardChipVisible = false
    private var clipboardPreview: String = ""
    private var lastSuggestions: List<String> = emptyList()
    private var messageActive = false
    private val hideMessageRunnable = Runnable { showMessageInternal(null) }

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_suggestion_toolbar, this, true)
        chipContainer = findViewById(R.id.suggestions_chip_container)
        secondaryChipContainer = findViewById(R.id.suggestions_chip_container_secondary)
        aiToolsButton = findViewById(R.id.ai_tools_button)
        messageView = findViewById(R.id.toolbar_message)
        suggestionsScrolls = listOf(
            findViewById(R.id.suggestions_scroll_secondary),
            findViewById(R.id.suggestions_scroll)
        )
        resizeHandle = findViewById(R.id.keyboard_resize_handle)
        suggestionsRow = findViewById(R.id.suggestions_row)
        aiToolsButton.setOnClickListener { onOpenAi?.invoke() }
    }

    fun setSuggestions(items: List<String>) {
        lastSuggestions = SuggestionPolicy.sanitize(items)
        renderChips()
    }

    /** Suggestions and quick-paste chips belong to the main keyboard only. */
    fun setSuggestionStripVisible(visible: Boolean) {
        val targetVisibility = if (visible) VISIBLE else GONE
        if (suggestionStripEnabled == visible &&
            visibility == targetVisibility && suggestionsRow.visibility == targetVisibility
        ) return
        suggestionStripEnabled = visible
        visibility = if (visible) VISIBLE else GONE
        suggestionsRow.visibility = if (visible) VISIBLE else GONE
    }

    fun setAiToolsEnabled(enabled: Boolean) {
        aiToolsButton.isEnabled = enabled
        aiToolsButton.alpha = if (enabled) 1f else 0.45f
    }

    fun setClipboardActionVisible(visible: Boolean, preview: String = "") {
        val normalizedPreview = if (visible) preview else ""
        if (clipboardChipVisible == visible && clipboardPreview == normalizedPreview) return
        clipboardChipVisible = visible
        clipboardPreview = normalizedPreview
        renderChips()
    }

    private fun renderChips() {
        if (messageActive) return
        removeCallbacks(hideMessageRunnable)
        messageView.visibility = INVISIBLE
        resizeHandle.visibility = VISIBLE
        suggestionsScrolls.forEach { it.visibility = VISIBLE }
        chipContainer.removeAllViews()
        secondaryChipContainer.removeAllViews()

        val rendered = mutableListOf<Pair<View, Int>>()
        if (clipboardChipVisible) {
            val preview = clipboardPreview.lineSequence().firstOrNull()?.trim().orEmpty()
            val label = if (preview.isEmpty()) {
                context.getString(R.string.clipboard_paste_chip)
            } else {
                context.getString(R.string.clipboard_paste_preview, preview.take(28))
            }
            val chip = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_chip_clipboard)
                contentDescription = context.getString(R.string.clipboard_chip_description)
            }
            val paste = buildChip(label, onClick = { onClipboardAction?.invoke() },
                onLongClick = { onClipboardAiAction?.invoke() })
            paste.maxWidth = dp(180)
            paste.textSize = 13f
            paste.ellipsize = TextUtils.TruncateAt.END
            chip.addView(paste, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT
            ))
            chip.addView(TextView(context).apply {
                text = "×"
                textSize = 12f
                gravity = Gravity.CENTER
                minWidth = dp(40)
                minHeight = dp(23)
                setTextColor(context.getColor(R.color.chip_text))
                contentDescription = context.getString(R.string.clipboard_hide_description)
                applyPressFeedback(this)
                setOnClickListener { onClipboardDismiss?.invoke() }
            }, LayoutParams(dp(48), LayoutParams.MATCH_PARENT))
            rendered += chip to 8
        }

        // Keep source order while balancing suggestions on both sides of the fixed center handle.
        for (suggestionText in lastSuggestions) {
            val suggestion = buildChip(suggestionText, onClick = {
                onSuggestionSelected?.invoke(suggestionText)
            }).apply {
                textSize = 14f
                minWidth = dp(40)
                contentDescription = suggestionText
            }
            rendered += suggestion to 4
        }

        val rightCount = (rendered.size + 1) / 2
        rendered.forEachIndexed { index, (chip, spacing) ->
            val target = if (index < rightCount) chipContainer else secondaryChipContainer
            target.addView(chip, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT
            ).apply { marginEnd = dp(spacing) })
        }
    }

    private fun setSuggestionScrollsVisible(visible: Boolean) {
        val target = if (visible) VISIBLE else GONE
        suggestionsScrolls.forEach { it.visibility = target }
    }

    private fun buildChip(
        text: String,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null
    ): TextView {
        val tv = TextView(context).apply {
            this.text = text
            setTextColor(context.getColor(R.color.chip_text))
            textSize = 15f
            gravity = Gravity.CENTER
            val padH = dp(12)
            setPadding(padH, 0, padH, 0)
            isSingleLine = true
            maxLines = 1
            applyPressFeedback(this)
            setOnClickListener { onClick() }
            if (onLongClick != null) {
                setOnLongClickListener {
                    onLongClick.invoke()
                    true
                }
            }
        }
        tv.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        return tv
    }

    /** Borderless ripple supplies press feedback without a resting chip background/border. */
    private fun applyPressFeedback(view: View) {
        val value = TypedValue()
        if (context.theme.resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, value, true
            )
        ) {
            view.setBackgroundResource(value.resourceId)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /** Non-destructive copy feedback: the suggestion and quick-paste strips stay untouched. */
    fun showCopyConfirmation() {
        android.widget.Toast.makeText(
            context, R.string.text_copied, android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    fun showMessage(text: String, isError: Boolean = false, autoHideMs: Long = 2500) {
        removeCallbacks(hideMessageRunnable)
        messageActive = true
        setSuggestionScrollsVisible(false)
        resizeHandle.visibility = GONE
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
            messageView.visibility = INVISIBLE
            resizeHandle.visibility = VISIBLE
            setSuggestionScrollsVisible(true)
            renderChips()
        }
    }

    fun clearMessage() {
        removeCallbacks(hideMessageRunnable)
        messageActive = false
        messageView.visibility = INVISIBLE
        resizeHandle.visibility = VISIBLE
        setSuggestionScrollsVisible(true)
        aiToolsButton.visibility = VISIBLE
        renderChips()
    }

    companion object {
        const val MAX_SUGGESTIONS = SuggestionPolicy.MAX_SUGGESTIONS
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

    var onVisibilityChanged: ((Boolean) -> Unit)? = null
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
        PanelNavigation.bind(
            this,
            context.getString(R.string.ai_preview_panel_title),
            onBack = { onCancel?.invoke() }
        )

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
        setCardVisible(true)
    }

    /** مرحلة ما بعد التطبيق: يصبح التراجع متاحاً */
    fun showApplied(original: String, applied: String) {
        beforeText.text = original
        afterText.text = applied
        applyBtn.visibility = GONE
        undoBtn.visibility = VISIBLE
        closeBtn.visibility = VISIBLE
        regenBtn.visibility = VISIBLE
        setCardVisible(true)
    }

    fun hideCard() {
        setCardVisible(false)
    }

    private fun setCardVisible(visible: Boolean) {
        val next = if (visible) VISIBLE else GONE
        if (visibility == next) return
        visibility = next
        onVisibilityChanged?.invoke(visible)
    }

}
