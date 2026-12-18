package com.example.smartkeyboard.ime

import android.content.Context
import android.graphics.Typeface
import android.app.AlertDialog
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.smartkeyboard.R
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.toolbar.PanelNavigation

/** Clipboard history panel, styled around compact, independently actionable clipboard cards. */
internal class ClipPanel(
    context: Context,
    private val history: ClipHistory,
    private val prefs: SecurePrefs,
    private val capture: () -> Unit,
    private val paste: (String) -> Unit,
    private val close: () -> Unit
) : LinearLayout(context) {
    private val pad = (8 * resources.displayMetrics.density).toInt()
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val searchField = EditText(context).apply {
        hint = "البحث في الحافظة"
        textSize = 14f
        isSingleLine = true
        setPadding(pad, pad / 2, pad, pad / 2)
        setBackgroundResource(R.drawable.bg_clipboard_search)
    }
    private var syncingSearch = false
    private var confirming = false
    var query = ""
        set(value) {
            field = value
            if (searchField.text.toString() != value) {
                syncingSearch = true
                searchField.setText(value)
                searchField.setSelection(searchField.text.length)
                syncingSearch = false
            }
            render()
        }

    init {
        orientation = VERTICAL
        isClickable = true
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(context.getColor(R.color.kb_background))
        addView(LayoutInflater.from(context).inflate(R.layout.view_panel_header, this, false))
        PanelNavigation.bind(this, context.getString(R.string.clipboard_panel_title), close)
        addView(searchField, LayoutParams(-1, -2).apply { setMargins(pad, pad / 2, pad, pad / 2) })
        searchField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!syncingSearch) query = s?.toString().orEmpty()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        addView(ScrollView(context).apply {
            isFillViewport = true
            addView(body)
        }, LayoutParams(-1, 0, 1f))
        history.onChange = { post { render() } }
        render()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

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
            textSize = 10f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(context.getColor(if (prominent) R.color.kb_accent else R.color.kb_key_special_label))
            setPadding(pad / 8, pad / 3, pad / 8, pad / 3)
            minHeight = pad * 3
            isClickable = true
            isFocusable = true
            setOnClickListener { click() }
        }, LayoutParams(0, -2, 1f))
    }

    fun render() {
        body.removeAllViews()
        if (!prefs.historyEnabled) {
            body.addView(label("سجل الحافظة متوقف", 17f, true))
            body.addView(label("فعّل السجل لحفظ آخر ٥٠ نصاً والمقاطع المثبّتة بشكل مشفّر على هذا الجهاز. قد تحتوي النصوص المنسوخة على معلومات خاصة."))
            body.addView(LinearLayout(context).apply {
                action("تفعيل سجل الحافظة", { prefs.historyEnabled = true; capture(); render() }, true)
            })
            return
        }

        val all = history.entries
        val matching = all.filter { it.text.contains(query, ignoreCase = true) }
        val pinned = matching.filter { it.pinned }
        val recent = matching.filterNot { it.pinned }
        body.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("${all.size} / ٥٠ عنصر", 12f), LayoutParams(0, -2, 1f))
            action("مسح الأخيرة", { history.clearRecent(); render() })
            action(if (confirming) "تأكيد المسح" else "مسح الكل", {
                if (confirming) { history.clearAll(); confirming = false }
                else confirming = true
                render()
            })
        })
        if (confirming) body.addView(label("سيتم حذف سجل الحافظة بالكامل. اضغط تأكيد المسح للمتابعة."))
        if (query.isNotEmpty()) body.addView(LinearLayout(context).apply {
            action("إلغاء البحث · ${query.take(28)}", { query = "" })
        })
        if (matching.isEmpty()) {
            body.addView(label(if (query.isEmpty()) "لا توجد مقاطع محفوظة بعد. انسخ نصاً ثم افتح الحافظة ليظهر هنا." else "لا توجد نتائج مطابقة للبحث.", 14f))
            return
        }
        if (pinned.isNotEmpty()) section("المثبّتة", pinned, true)
        if (recent.isNotEmpty()) section("الأخيرة", recent, false)
    }

    private fun editEntry(entry: ClipHistory.Entry) {
        val editor = EditText(context).apply {
            setText(entry.text)
            setSelection(text.length)
            minLines = 3
            setPadding(pad * 2, pad, pad * 2, pad)
        }
        AlertDialog.Builder(context)
            .setTitle("تعديل المقطع")
            .setView(editor)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ") { _, _ -> history.edit(entry, editor.text.toString()) }
            .show()
    }

    private fun clipboardCard(entry: ClipHistory.Entry, pinned: Boolean): LinearLayout =
        LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_clipboard_item)
            isClickable = true
            isFocusable = true
            contentDescription = entry.text
            setOnClickListener { paste(entry.text) }
            setOnLongClickListener { editEntry(entry); true }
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
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                action(if (pinned) "إلغاء" else "تثبيت", { history.pin(entry) }, pinned)
                action("تعديل", { editEntry(entry) })
                action("حذف", { history.delete(entry) })
            })
        }

    private fun section(title: String, entries: List<ClipHistory.Entry>, pinned: Boolean) {
        body.addView(label("$title  ·  ${entries.size}", 14f, true))
        if (pinned) {
            val cardWidth = dp(112)
            body.addView(android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                addView(LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    entries.forEach { entry ->
                        addView(clipboardCard(entry, true), LayoutParams(cardWidth, dp(96)).apply {
                            setMargins(pad / 2, pad / 2, pad / 2, pad / 2)
                        })
                    }
                })
            }, LayoutParams(-1, dp(104)))
            return
        }

        entries.chunked(3).forEach { rowEntries ->
            body.addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                rowEntries.forEach { entry ->
                    addView(clipboardCard(entry, false), LayoutParams(0, dp(96), 1f).apply {
                        setMargins(pad / 3, pad / 3, pad / 3, pad / 3)
                    })
                }
                repeat(3 - rowEntries.size) { addView(View(context), LayoutParams(0, 1, 1f)) }
            })
        }
    }

}
