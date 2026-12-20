package com.example.smartkeyboard.ime

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.smartkeyboard.R
import com.example.smartkeyboard.ai.TRANSLATE_LANGUAGES
import com.example.smartkeyboard.ai.TranslationPolicy
import com.example.smartkeyboard.toolbar.PanelNavigation

/**
 * Enhanced translation panel:
 * - Search bar routed from the soft keyboard (keeps the IME open below when searching).
 * - Independent source language selector (defaults to auto-detect).
 * - Pinned recent target languages.
 * - One-tap clipboard translation toggle without pasting clipboard text into the editor.
 */
internal class TranslationPanel(
    context: Context,
    initialSourceLanguage: String,
    private val initialRecentCodes: List<String>,
    private val clipboardAvailable: Boolean,
    private val onSourceChanged: (String) -> Unit,
    private val onSelectTarget: (sourceLanguage: String, targetCode: String, targetLanguage: String, useClipboard: Boolean) -> Unit,
    private val onBack: () -> Unit
) : LinearLayout(context), PanelEditorHost {

    override var onEditorModeChanged: ((Boolean) -> Unit)? = null

    private var selectedSource: String = initialSourceLanguage.ifBlank { TranslationPolicy.AUTO_DETECT_SOURCE }
    private var recentCodes: List<String> = initialRecentCodes
    private var translateClipboard: Boolean = false
    private var searchActive: Boolean = false
    private var query: String = ""

    private val sourceRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(2), dp(4), dp(2))
    }
    private val clipboardToggle = TextView(context).apply {
        textSize = 12f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(6), dp(10), dp(6))
        isClickable = true
        isFocusable = true
        applyRipple(this)
        setOnClickListener {
            translateClipboard = !translateClipboard
            updateClipboardToggleChrome()
        }
    }
    private val searchInput = EditText(context).apply {
        hint = "ابحث عن لغة (مثال: الفرنسية أو EN)"
        textSize = 13f
        isSingleLine = true
        showSoftInputOnFocus = false
        setTextColor(context.getColor(R.color.kb_key_label))
        setHintTextColor(context.getColor(R.color.preview_before))
        setBackgroundResource(R.drawable.bg_clipboard_search)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setOnFocusChangeListener { _, hasFocus -> setSearchMode(hasFocus) }
        setOnClickListener { setSearchMode(true) }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                renderLanguages()
            }
        })
    }
    private val clearSearchBtn = TextView(context).apply {
        text = "✕"
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.preview_before))
        setPadding(dp(8), dp(4), dp(8), dp(4))
        isClickable = true
        isFocusable = true
        applyRipple(this)
        setOnClickListener {
            searchInput.setText("")
            searchInput.clearFocus()
            setSearchMode(false)
        }
    }
    private val listContainer = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(12))
    }
    private val scrollView = ScrollView(context).apply {
        isFillViewport = true
        addView(listContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    init {
        orientation = VERTICAL
        isClickable = true
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(context.getColor(R.color.kb_background))

        addView(LayoutInflater.from(context).inflate(R.layout.view_panel_header, this, false))
        PanelNavigation.bind(this, "الترجمة", onBack)

        val searchRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(searchInput, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(clearSearchBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            if (clipboardAvailable) {
                addView(clipboardToggle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                })
            }
        }
        addView(searchRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val sourceLabel = TextView(context).apply {
            text = "من:"
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(context.getColor(R.color.preview_before))
            setPadding(dp(8), dp(2), dp(4), dp(2))
        }
        val sourceScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(sourceRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        val sourceBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(4))
            addView(sourceLabel)
            addView(sourceScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(sourceBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        updateClipboardToggleChrome()
        renderSourceChips()
        renderLanguages()
    }

    private fun setSearchMode(active: Boolean) {
        if (searchActive == active) return
        searchActive = active
        clearSearchBtn.visibility = if (active || query.isNotEmpty()) View.VISIBLE else View.GONE
        onEditorModeChanged?.invoke(active)
    }

    private fun updateClipboardToggleChrome() {
        clipboardToggle.text = if (translateClipboard) "الحافظة ✓" else "ترجمة الحافظة"
        clipboardToggle.setBackgroundResource(
            if (translateClipboard) R.drawable.bg_chip_clipboard else R.drawable.bg_action_button
        )
        clipboardToggle.setTextColor(
            context.getColor(if (translateClipboard) R.color.kb_accent else R.color.kb_key_label)
        )
    }

    private fun renderSourceChips() {
        sourceRow.removeAllViews()
        val options = listOf(TranslationPolicy.AUTO_DETECT_SOURCE) + TRANSLATE_LANGUAGES.values
        options.forEach { label ->
            val selected = label == selectedSource
            val chip = TextView(context).apply {
                text = label
                textSize = 12f
                setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(
                    context.getColor(if (selected) R.color.kb_accent else R.color.kb_key_label)
                )
                setBackgroundResource(
                    if (selected) R.drawable.bg_chip_clipboard else R.drawable.bg_action_button
                )
                setPadding(dp(10), dp(5), dp(10), dp(5))
                isClickable = true
                isFocusable = true
                applyRipple(this)
                setOnClickListener {
                    selectedSource = label
                    onSourceChanged(label)
                    renderSourceChips()
                }
            }
            sourceRow.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6)
            })
        }
    }

    private fun renderLanguages() {
        clearSearchBtn.visibility = if (searchActive || query.isNotEmpty()) View.VISIBLE else View.GONE
        listContainer.removeAllViews()
        val filtered = TranslationPolicy.filterLanguages(query)
        if (filtered.isEmpty()) {
            listContainer.addView(TextView(context).apply {
                text = "لا توجد لغة مطابقة للبحث."
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.preview_before))
                setPadding(dp(12), dp(20), dp(12), dp(20))
            })
            return
        }
        val columns = if (resources.configuration.screenWidthDp >= 390) 5 else 4
        if (query.isBlank()) {
            val (recent, others) = TranslationPolicy.orderedLanguages(recentCodes)
            if (recent.isNotEmpty()) {
                addSectionTitle("الأخيرة")
                addGrid(recent, columns)
                addSectionTitle("كل اللغات")
            }
            addGrid(others, columns)
        } else {
            addGrid(filtered, columns)
        }
    }

    private fun addSectionTitle(title: String) {
        listContainer.addView(TextView(context).apply {
            text = title
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(context.getColor(R.color.kb_accent))
            setPadding(dp(6), dp(6), dp(6), dp(2))
        })
    }

    private fun addGrid(entries: List<Pair<String, String>>, columns: Int) {
        entries.chunked(columns).forEach { rowItems ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
            }
            rowItems.forEach { (code, name) ->
                val cell = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    minimumHeight = dp(68)
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                    isClickable = true
                    isFocusable = true
                    contentDescription = "الترجمة إلى $name"
                    applyRipple(this)
                    setOnClickListener {
                        recentCodes = TranslationPolicy.recordRecent(recentCodes, code)
                        setSearchMode(false)
                        onSelectTarget(selectedSource, code, name, translateClipboard)
                    }
                    addView(TextView(context).apply {
                        text = code
                        textSize = 14f
                        gravity = Gravity.CENTER
                        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                        setTextColor(context.getColor(R.color.kb_accent))
                        setBackgroundResource(R.drawable.bg_tool_icon)
                    }, LayoutParams(dp(42), dp(42)))
                    addView(TextView(context).apply {
                        text = name
                        textSize = 11f
                        gravity = Gravity.CENTER
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(context.getColor(R.color.kb_key_label))
                        setPadding(0, dp(3), 0, 0)
                    })
                }
                row.addView(cell, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            repeat(columns - rowItems.size) {
                row.addView(Space(context), LayoutParams(0, dp(1), 1f))
            }
            listContainer.addView(row)
        }
    }

    // ——— PanelEditorHost (soft-keyboard routing while searching) ———

    override fun commitToActiveEditor(text: String): Boolean {
        if (!searchActive) return false
        val clean = text.replace("\n", "")
        if (clean.isEmpty()) return false
        val start = searchInput.selectionStart.coerceIn(0, searchInput.text.length)
        val end = searchInput.selectionEnd.coerceIn(start, searchInput.text.length)
        searchInput.text.replace(start, end, clean)
        searchInput.setSelection(start + clean.length)
        return true
    }

    override fun backspaceActiveEditor(): Boolean {
        if (!searchActive) return false
        searchInput.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        return true
    }

    override fun enterActiveEditor(): Boolean {
        if (!searchActive) return false
        searchInput.clearFocus()
        setSearchMode(false)
        return true
    }

    override fun editorModeHeightPx(maxPx: Int): Int {
        val desired = dp(164)
        return desired.coerceAtMost(maxPx)
    }

    private fun applyRipple(view: View) {
        val value = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)) {
            view.foreground = ContextCompat.getDrawable(context, value.resourceId)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
