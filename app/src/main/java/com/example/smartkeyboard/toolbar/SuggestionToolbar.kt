package com.example.smartkeyboard.toolbar

import android.content.Context
import android.graphics.Paint
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.TextView
import com.example.smartkeyboard.R
import com.example.smartkeyboard.ai.AiTool
import com.example.smartkeyboard.ai.TRANSLATE_LANGUAGES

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
    var onAiToolSelected: ((AiTool, String) -> Unit)? = null
    var onClipboardAction: (() -> Unit)? = null

    private val chipContainer: LinearLayout
    private val aiToolsButton: TextView
    private val messageView: TextView
    private val suggestionsScroll: View

    private var clipboardChipVisible = false
    private var lastSuggestions: List<String> = emptyList()
    private var messageActive = false
    private var languagePopup: PopupWindow? = null
    private val hideMessageRunnable = Runnable { showMessageInternal(null) }

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_suggestion_toolbar, this, true)
        chipContainer = findViewById(R.id.suggestions_chip_container)
        aiToolsButton = findViewById(R.id.ai_tools_button)
        messageView = findViewById(R.id.toolbar_message)
        suggestionsScroll = findViewById(R.id.suggestions_scroll)

        aiToolsButton.setOnClickListener { showAiMenu() }
    }

    // ————— الاقتراحات —————

    fun setSuggestions(items: List<String>) {
        lastSuggestions = items
        renderChips()
    }

    /** إظهار/إخفاء إجراء الحافظة «رد ذكي» (§3.2) */
    fun setClipboardActionVisible(visible: Boolean) {
        if (clipboardChipVisible == visible) return
        clipboardChipVisible = visible
        renderChips()
    }

    private fun renderChips() {
        // لا نقتحم حالة رسالة/تقدم نشطة أو منتقي لغات مفتوح (§3.10 استقرار الشريط)
        if (messageActive || languagePopup?.isShowing == true) return
        removeCallbacks(hideMessageRunnable)
        messageView.visibility = GONE
        suggestionsScroll.visibility = VISIBLE
        chipContainer.removeAllViews()

        if (clipboardChipVisible && lastSuggestions.isEmpty()) {
            chipContainer.addView(
                buildChip(
                    context.getString(R.string.clipboard_reply_chip),
                    R.drawable.bg_chip_clipboard
                ) { onClipboardAction?.invoke() }
            )
        }
        for (s in lastSuggestions.take(MAX_SUGGESTIONS)) {
            val suggestion = buildChip(s, R.drawable.bg_chip) { onSuggestionSelected?.invoke(s) }
            suggestion.background = null
            suggestion.textSize = 18f
            chipContainer.addView(suggestion, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
    }

    private fun buildChip(text: String, bgRes: Int, onClick: () -> Unit): TextView {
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
        languagePopup?.dismiss()
        languagePopup = null
        messageView.visibility = GONE
        suggestionsScroll.visibility = VISIBLE
        aiToolsButton.visibility = VISIBLE
        renderChips()
    }

    // ————— قائمة أدوات الذكاء (§3.1–3.4) —————

    private fun showAiMenu() {
        val popup = PopupMenu(context, aiToolsButton)
        for (tool in AiTool.entries) {
            popup.menu.add(0, tool.ordinal, tool.ordinal, tool.title)
        }
        popup.setOnMenuItemClickListener { item ->
            val tool = AiTool.entries[item.itemId]
            if (tool == AiTool.TRANSLATE) {
                showLanguagePicker { lang -> onAiToolSelected?.invoke(AiTool.TRANSLATE, lang) }
            } else {
                onAiToolSelected?.invoke(tool, "")
            }
            true
        }
        popup.show()
    }

    /** قائمة لغات قابلة للبحث للترجمة (§3.4) عبر AutoComplete + قائمة */
    private fun showLanguagePicker(onPick: (String) -> Unit) {
        val ctx = context
        val density = resources.displayMetrics.density

        val column = LinearLayout(ctx).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_preview_card)
            val p = (10 * density).toInt()
            setPadding(p, p, p, p)
        }

        val adapter = ArrayAdapter(ctx, android.R.layout.simple_list_item_1, TRANSLATE_LANGUAGES)
        val search = AutoCompleteTextView(ctx).apply {
            hint = "ابحث عن لغة…"
            setAdapter(adapter)
            threshold = 1
            isSingleLine = true
            setTextColor(ctx.getColor(R.color.chip_text))
            setHintTextColor(ctx.getColor(R.color.preview_before))
        }
        val list = ListView(ctx).apply {
            this.adapter = adapter
            dividerHeight = (1 * density).toInt()
            setOnItemClickListener { _, _, position, _ ->
                val lang = adapter.getItem(position) ?: return@setOnItemClickListener
                dismissLanguagePicker()
                onPick(lang)
            }
        }

        column.addView(
            search,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        column.addView(
            list,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (230 * density).toInt()
            )
        )

        val popup = PopupWindow(
            column,
            (280 * density).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            elevation = 10f * density
        }
        languagePopup = popup
        popup.showAsDropDown(aiToolsButton)
        search.requestFocus()
    }

    private fun dismissLanguagePicker() {
        languagePopup?.dismiss()
        languagePopup = null
    }

    companion object {
        private const val MAX_SUGGESTIONS = 3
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
