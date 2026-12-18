package com.example.smartkeyboard.ime

import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.smartkeyboard.R
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.toolbar.PanelNavigation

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
    private var confirming = false
    var query = ""
        set(value) { field = value; render() }

    init {
        orientation = VERTICAL
        isClickable = true
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(context.getColor(R.color.kb_background))
        addView(LayoutInflater.from(context).inflate(R.layout.view_panel_header, this, false))
        PanelNavigation.bind(this, context.getString(R.string.clipboard_panel_title), close)
        addView(ScrollView(context).apply { addView(body) }, LayoutParams(-1, 0, 1f))
    }

    private fun LinearLayout.action(label: String, click: () -> Unit) {
        addView(TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(context.getColor(R.color.kb_key_label))
            setPadding(pad, pad, pad, pad)
            minimumHeight = pad * 6
            setOnClickListener { click() }
        }, LayoutParams(0, -2, 1f))
    }

    fun render() {
        body.removeAllViews()
        body.addView(LinearLayout(context).apply {
            if (prefs.historyEnabled) {
                action("مسح الأخير") { history.clearRecent() }
                action(if (confirming) "تأكيد الحذف" else "إيقاف ومسح") {
                    if (confirming) {
                        prefs.historyEnabled = false
                        history.clearAll()
                        confirming = false
                    } else confirming = true
                    render()
                }
            }
        })
        if (!prefs.historyEnabled) {
            body.addView(TextView(context).apply {
                text = "حفظ آخر ٥٠ نصاً كاملاً والمثبّتات مشفّرة على الجهاز، بدءاً من النص الحالي. قد تتضمن النسخ معلومات خاصة."
                setPadding(pad, pad, pad, pad)
                setTextColor(context.getColor(R.color.kb_key_label))
            })
            body.addView(LinearLayout(context).apply {
                action("تفعيل السجل") { prefs.historyEnabled = true; capture(); render() }
            })
            return
        }
        val matches = history.entries.filter { it.text.contains(query, true) }
        if (query.isNotEmpty()) body.addView(LinearLayout(context).apply {
            action("إلغاء البحث: ${query.take(30)}") { query = "" }
        })
        if (matches.isEmpty()) body.addView(TextView(context).apply {
            text = "لا توجد نصوص"; gravity = Gravity.CENTER
            setTextColor(context.getColor(R.color.kb_key_label))
        })
        for (pinned in listOf(false, true)) {
            val group = matches.filter { it.pinned == pinned }
            if (group.isEmpty()) continue
            body.addView(TextView(context).apply {
                text = if (pinned) "المثبّتة" else "الأخيرة"
                setPadding(pad, pad, pad, pad)
                setTextColor(context.getColor(R.color.kb_key_label))
            })
            group.chunked(2).forEach { pair ->
                body.addView(LinearLayout(context).apply {
                    pair.forEach { entry ->
                        addView(LinearLayout(context).apply {
                            orientation = VERTICAL
                            setBackgroundResource(R.drawable.bg_chip)
                            addView(TextView(context).apply {
                                text = entry.text.take(240)
                                setLines(3)
                                setPadding(pad, pad, pad, 0)
                                setTextColor(context.getColor(R.color.kb_key_label))
                                setOnClickListener { paste(entry.text) }
                            })
                            addView(LinearLayout(context).apply {
                                action(if (pinned) "إلغاء" else "تثبيت") { history.pin(entry) }
                                action("حذف") { history.delete(entry) }
                            })
                        }, LayoutParams(0, -2, 1f).apply { setMargins(pad, pad, pad, pad) })
                    }
                })
            }
        }
    }
}
