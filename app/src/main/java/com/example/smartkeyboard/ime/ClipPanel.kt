package com.example.smartkeyboard.ime

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.smartkeyboard.R
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.toolbar.PanelNavigation

/**
 * Clipboard history panel, styled around compact, independently actionable clipboard cards.
 *
 * Editing and deletion happen inline inside the panel: an IME window has no
 * activity window token for AlertDialog, and the soft keyboard commits text
 * through the service — which routes it here while an editor is active
 * (see SmartKeyboardService.commitKeyText).
 */
internal class ClipPanel(
    context: Context,
    private val history: ClipHistory,
    private val prefs: SecurePrefs,
    private val capture: () -> Unit,
    private val paste: (String) -> Unit,
    private val close: () -> Unit,
    private val onHistoryCleared: () -> Unit = {}
) : LinearLayout(context), PanelEditorHost {
    private val pad = (8 * resources.displayMetrics.density).toInt()
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private var confirming = false
    private var editingEntry: ClipHistory.Entry? = null
    private var pendingDeleteEntry: ClipHistory.Entry? = null
    private var inlineEditor: EditText? = null
    override var onEditorModeChanged: ((Boolean) -> Unit)? = null
    private var unsubscribeHistory: (() -> Unit)? = null
    private val scrollView = ScrollView(context).apply {
        isFillViewport = true
        addView(body)
    }
    private var editingDraftText: String? = null
    private var editingDraftCursor: Int? = null
    private var editingWasFocused = false

    // شريط ضيق ثابت أسفل الترويسة: عدّاد العناصر وإجراءات المسح.
    private val strip = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.bg_clipboard_strip)
    }
    private val countView = TextView(context).apply {
        textSize = 12f
        setTextColor(context.getColor(R.color.kb_key_label))
        setPadding(pad, 0, pad / 2, 0)
        maxLines = 1
    }
    private val clearRecentView = TextView(context).apply {
        text = "مسح الأخيرة"
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.kb_key_special_label))
        setPadding(pad, 0, pad, 0)
        isClickable = true
        isFocusable = true
        applyStripRipple(this)
        setOnClickListener { history.clearRecent(); onHistoryCleared(); render() }
    }
    private val clearAllView = TextView(context).apply {
        text = "مسح الكل"
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.kb_key_special_label))
        setPadding(pad / 2, 0, pad, 0)
        isClickable = true
        isFocusable = true
        applyStripRipple(this)
        setOnClickListener {
            if (confirming) { history.clearAll(); onHistoryCleared(); confirming = false } else confirming = true
            render()
        }
    }

    init {
        orientation = VERTICAL
        isClickable = true
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(context.getColor(R.color.kb_background))
        addView(LayoutInflater.from(context).inflate(R.layout.view_panel_header, this, false))
        PanelNavigation.bind(this, context.getString(R.string.clipboard_panel_title), close)
        strip.addView(countView, LayoutParams(0, -2, 1f))
        strip.addView(clearRecentView, LayoutParams(-2, -1))
        strip.addView(clearAllView, LayoutParams(-2, -1))
        addView(strip, LayoutParams(-1, dp(32)).apply { setMargins(pad, dp(2), pad, dp(2)) })
        addView(scrollView, LayoutParams(-1, 0, 1f))
        unsubscribeHistory = history.subscribe { post { render() } }
        render()
    }

    override fun onDetachedFromWindow() {
        unsubscribeHistory?.invoke()
        unsubscribeHistory = null
        super.onDetachedFromWindow()
    }

    // ——— Soft-keyboard routing while a panel editor is active ———

    private fun activeEditor(): EditText? =
        if (editingEntry != null) inlineEditor else null

    override fun commitToActiveEditor(text: String): Boolean {
        val editor = activeEditor() ?: return false
        val toInsert = if (editor.isSingleLine) text.replace("\n", "") else text
        if (toInsert.isEmpty()) return false
        val start = editor.selectionStart.coerceIn(0, editor.text.length)
        val end = editor.selectionEnd.coerceIn(start, editor.text.length)
        editor.text.replace(start, end, toInsert)
        editor.setSelection(start + toInsert.length)
        return true
    }

    override fun backspaceActiveEditor(): Boolean {
        val editor = activeEditor() ?: return false
        editor.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        return true
    }

    override fun enterActiveEditor(): Boolean {
        if (activeEditor() == null) return false
        commitToActiveEditor("\n")
        return true
    }

    private fun isEditorModeActive(): Boolean = editingEntry != null

    private fun notifyEditorModeChanged() {
        onEditorModeChanged?.invoke(isEditorModeActive())
    }

    /** Height the panel wants in editor mode (top strip), capped at [maxPx]. */
    override fun editorModeHeightPx(maxPx: Int): Int {
        val widthPx = if (measuredWidth > 0) measuredWidth else resources.displayMetrics.widthPixels
        measure(
            MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.AT_MOST)
        )
        return measuredHeight.coerceIn(0, maxPx)
    }

    private fun scrollEditorIntoView(editor: View) {
        val editorLocation = IntArray(2)
        val scrollLocation = IntArray(2)
        editor.getLocationInWindow(editorLocation)
        scrollView.getLocationInWindow(scrollLocation)
        val targetY = scrollView.scrollY + (editorLocation[1] - scrollLocation[1]) - dp(8)
        scrollView.smoothScrollTo(0, targetY.coerceAtLeast(0))
    }

    // ————————————————————————————————————————————————

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun applyStripRipple(view: View) {
        val rippleValue = TypedValue()
        if (context.theme.resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, rippleValue, true
            )
        ) {
            view.foreground = ContextCompat.getDrawable(context, rippleValue.resourceId)
        }
    }

    private fun label(text: String, size: Float = 13f, bold: Boolean = false): TextView = TextView(context).apply {
        this.text = text
        textSize = size
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setTextColor(context.getColor(R.color.kb_key_label))
        setPadding(pad, pad, pad, pad)
    }

    private fun LinearLayout.action(text: String, click: () -> Unit, prominent: Boolean = false) {
        addView(TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(context.getColor(if (prominent) R.color.kb_accent else R.color.kb_key_special_label))
            setPadding(dp(6), dp(6), dp(6), dp(6))
            minHeight = dp(40)
            isClickable = true
            isFocusable = true
            val rippleValue = TypedValue()
            if (context.theme.resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless, rippleValue, true
                )
            ) {
                foreground = ContextCompat.getDrawable(context, rippleValue.resourceId)
            }
            setOnClickListener { click() }
        }, LayoutParams(0, -2, 1f))
    }

    fun render() {
        // Preserve an in-progress inline edit (text, cursor, focus) across rebuilds,
        // e.g. when a newly copied clip arrives while the user is editing another.
        val currentEditor = inlineEditor
        if (editingEntry != null && currentEditor != null) {
            editingDraftText = currentEditor.text.toString()
            editingDraftCursor = currentEditor.selectionStart
            editingWasFocused = currentEditor.hasFocus()
        }
        inlineEditor = null
        body.removeAllViews()
        if (!prefs.historyEnabled) {
            strip.visibility = View.GONE
            body.addView(label("سجل الحافظة متوقف", 17f, true))
            body.addView(label("فعّل السجل لحفظ آخر ٥٠ نصاً والمقاطع المثبّتة بشكل مشفّر على هذا الجهاز. قد تحتوي النصوص المنسوخة على معلومات خاصة."))
            body.addView(LinearLayout(context).apply {
                action("تفعيل سجل الحافظة", { prefs.historyEnabled = true; capture(); render() }, true)
            })
            return
        }

        val all = history.entries
        if (editingEntry != null && all.none { it == editingEntry }) {
            editingEntry = null
            editingDraftText = null
            editingDraftCursor = null
        }
        if (pendingDeleteEntry != null && all.none { it == pendingDeleteEntry }) {
            pendingDeleteEntry = null
        }
        val pinned = all.filter { it.pinned }
        val recent = all.filterNot { it.pinned }
        strip.visibility = View.VISIBLE
        countView.text = "${all.size} / ٥٠ عنصر"
        clearAllView.text = if (confirming) "تأكيد المسح" else "مسح الكل"
        clearAllView.setTextColor(context.getColor(
            if (confirming) R.color.kb_accent else R.color.kb_key_special_label
        ))
        if (confirming) body.addView(label("سيتم حذف سجل الحافظة بالكامل. اضغط تأكيد المسح للمتابعة."))
        if (all.isEmpty()) {
            body.addView(label("لا توجد مقاطع محفوظة بعد. انسخ نصاً ثم افتح الحافظة ليظهر هنا.", 14f))
            return
        }
        if (pinned.isNotEmpty()) section("المثبّتة", pinned, true)
        if (recent.isNotEmpty()) section("الأخيرة", recent, false)
    }

    private fun startEdit(entry: ClipHistory.Entry) {
        editingEntry = entry
        pendingDeleteEntry = null
        editingDraftText = null
        editingDraftCursor = null
        editingWasFocused = false
        render()
        notifyEditorModeChanged()
    }

    private fun finishEdit() {
        editingEntry = null
        editingDraftText = null
        editingDraftCursor = null
        editingWasFocused = false
        notifyEditorModeChanged()
    }

    private fun editorBlock(entry: ClipHistory.Entry): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        val editor = EditText(context).apply {
            val initial = editingDraftText ?: entry.text
            setText(initial)
            setSelection((editingDraftCursor ?: initial.length).coerceIn(0, initial.length))
            textSize = 13f
            minLines = 2
            maxLines = 4
            setPadding(pad, pad / 2, pad, pad / 2)
            setBackgroundResource(R.drawable.bg_clipboard_search)
            setTextColor(context.getColor(R.color.kb_key_label))
            contentDescription = "تحرير نص المقطع"
        }
        inlineEditor = editor
        addView(editor, LayoutParams(-1, -2).apply { setMargins(pad / 2, pad / 2, pad / 2, pad / 2) })
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            action("حفظ التعديل", {
                val newText = editor.text.toString()
                finishEdit()
                history.edit(entry, newText)
                render()
            }, true)
            action("إلغاء", {
                finishEdit()
                render()
            })
        })
        if (editingWasFocused || editingDraftText == null) {
            post {
                editor.requestFocus()
                scrollEditorIntoView(editor)
            }
        }
    }

    private fun cardActions(entry: ClipHistory.Entry, pinned: Boolean): View {
        if (editingEntry == entry) return editorBlock(entry)
        if (pendingDeleteEntry == entry) {
            return LinearLayout(context).apply {
                orientation = VERTICAL
                addView(label("حذف هذا المقطع نهائياً؟", 12f, true))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER
                    action("تأكيد الحذف", {
                        pendingDeleteEntry = null
                        history.delete(entry)
                        render()
                    }, true)
                    action("إلغاء", {
                        pendingDeleteEntry = null
                        render()
                    })
                })
            }
        }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER
            action(if (pinned) "إلغاء التثبيت" else "تثبيت", {
                pendingDeleteEntry = null
                history.pin(entry)
            }, pinned)
            action("تعديل", { startEdit(entry) })
            action("حذف", {
                pendingDeleteEntry = entry
                finishEdit()
                render()
            })
        }
    }

    private fun clipboardCard(entry: ClipHistory.Entry, pinned: Boolean): LinearLayout =
        LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_clipboard_item)
            isClickable = true
            isFocusable = true
            contentDescription = entry.text
            setOnClickListener { paste(entry.text) }
            setOnLongClickListener { startEdit(entry); true }
            addView(TextView(context).apply {
                text = entry.text
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
                textSize = 12f
                gravity = Gravity.TOP or Gravity.START
                setPadding(pad, pad, pad, 0)
                setTextColor(context.getColor(R.color.kb_key_label))
                setOnClickListener { paste(entry.text) }
            }, LayoutParams(-1, 0, 1f))
            addView(cardActions(entry, pinned))
        }

    private fun cardHeightFor(entry: ClipHistory.Entry): Int =
        if (entry == editingEntry || entry == pendingDeleteEntry) {
            LayoutParams.WRAP_CONTENT
        } else {
            dp(96)
        }

    private fun section(title: String, entries: List<ClipHistory.Entry>, pinned: Boolean) {
        body.addView(label("$title  ·  ${entries.size}", 14f, true))
        if (pinned) {
            val cardWidth = dp(112)
            val rowHeight = if (entries.any { it == editingEntry || it == pendingDeleteEntry }) {
                LayoutParams.WRAP_CONTENT
            } else {
                dp(104)
            }
            body.addView(android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                addView(LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    entries.forEach { entry ->
                        addView(clipboardCard(entry, true), LayoutParams(cardWidth, cardHeightFor(entry)).apply {
                            setMargins(pad / 2, pad / 2, pad / 2, pad / 2)
                        })
                    }
                })
            }, LayoutParams(-1, rowHeight))
            return
        }

        entries.chunked(3).forEach { rowEntries ->
            body.addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                rowEntries.forEach { entry ->
                    addView(clipboardCard(entry, false), LayoutParams(0, cardHeightFor(entry), 1f).apply {
                        setMargins(pad / 3, pad / 3, pad / 3, pad / 3)
                    })
                }
                repeat(3 - rowEntries.size) { addView(View(context), LayoutParams(0, 1, 1f)) }
            })
        }
    }

}
