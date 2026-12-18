package com.example.smartkeyboard.toolbar

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.smartkeyboard.R

internal class ToolPanel(context: Context, title: String, columns: Int,
                         actions: List<Action>, back: () -> Unit) : LinearLayout(context) {
    class Action(val symbol: String, val label: String, val run: () -> Unit)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun label(value: String, size: Float) = TextView(context).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.kb_key_label))
    }

    init {
        orientation = VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(context.getColor(R.color.kb_background))
        isClickable = true
        addView(LinearLayout(context).apply {
            addView(label("‹", 30f).apply {
                contentDescription = "رجوع"
                setOnClickListener { back() }
            }, LayoutParams(dp(48), dp(48)))
            addView(label(title, 17f), LayoutParams(0, dp(48), 1f))
            addView(View(context), LayoutParams(dp(48), dp(48)))
        })
        val rows = LinearLayout(context).apply { orientation = VERTICAL }
        actions.chunked(columns).forEach { group ->
            val row = LinearLayout(context).apply { weightSum = columns.toFloat() }
            group.forEach { item ->
                val cell = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    minimumHeight = dp(if (columns == 4) 82 else 62)
                    contentDescription = item.label
                    setOnClickListener { item.run() }
                    addView(label(item.symbol, if (columns == 4) 23f else 13f).apply {
                        setTextColor(context.getColor(R.color.kb_accent))
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(context.getColor(R.color.kb_key_bg))
                        }
                    }, LayoutParams(dp(38), dp(38)))
                    addView(label(item.label, 12f))
                }
                row.addView(cell, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            rows.addView(row)
        }
        addView(ScrollView(context).apply { addView(rows) }, LayoutParams(-1, 0, 1f))
    }
}
