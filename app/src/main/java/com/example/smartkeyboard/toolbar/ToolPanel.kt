package com.example.smartkeyboard.toolbar

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.smartkeyboard.R

/** Scrollable reference-style tool list/cards with real icons, descriptions and toggle state. */
internal class ToolPanel(
    context: Context,
    title: String,
    columns: Int,
    actions: List<Action>,
    back: () -> Unit
) : LinearLayout(context) {

    data class Action(
        val symbol: String,
        val label: String,
        val run: () -> Unit,
        val icon: Int? = null,
        val detail: String? = null,
        val group: String? = null,
        val selected: Boolean? = null,
        /**
         * When set, this is a toggle: the panel stays open after [run] and
         * re-renders itself with the actions returned here, so the new
         * enabled/disabled state (accent vs. gray, check mark, state text)
         * is visible immediately. Null means a plain action that closes
         * the panel first (handled by the service's wrapping).
         */
        val refresh: (() -> List<Action>)? = null,
        /** Stable registry id enabling drag-to-strip swapping; null items are not draggable. */
        val id: String? = null
    )

    var onActionDragStart: ((Action, View) -> Unit)? = null
    var onActionDragMove: ((Float, Float) -> Unit)? = null
    var onActionDragEnd: (() -> Unit)? = null
    var onActionDragCancel: (() -> Unit)? = null
    private var draggingAction: Action? = null

    private val listStyle = columns == 1
    private val content = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(12))
    }
    private val scrollView = ScrollView(context).apply {
        setFillViewport(true)
        clipToPadding = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun text(
        value: String,
        size: Float,
        color: Int = context.getColor(R.color.kb_key_label)
    ) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun applyRipple(view: View) {
        val value = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)) {
            view.foreground = ContextCompat.getDrawable(context, value.resourceId)
        }
    }

    /** Accent while enabled, neutral gray while disabled — the icon itself shows the state. */
    private fun stateColor(selected: Boolean?): Int =
        if (selected == false) {
            context.getColor(R.color.preview_before)
        } else {
            context.getColor(R.color.kb_accent)
        }

    private fun icon(action: Action, size: Int): View {
        val tint = stateColor(action.selected)
        val iconResource = action.icon
        return if (iconResource != null) {
            ImageView(context).apply {
                setImageResource(iconResource)
                setColorFilter(tint)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setBackgroundResource(R.drawable.bg_tool_icon)
                val iconPadding = dp(if (size >= 40) 6 else 5)
                setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        } else {
            text(action.symbol, 22f, tint).apply {
                gravity = Gravity.CENTER
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_tool_icon)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }.also { view ->
            view.layoutParams = LayoutParams(dp(size), dp(size))
        }
    }

    init {
        orientation = VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(context.getColor(R.color.kb_background))
        isClickable = true
        addView(LayoutInflater.from(context).inflate(R.layout.view_panel_header, this, false))
        PanelNavigation.bind(this, title, back)
        rebuildContent(actions)
        scrollView.addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Re-renders with fresh actions (toggle states) while preserving the scroll position. */
    fun setActions(actions: List<Action>) {
        rebuildContent(actions)
        val scrollY = scrollView.scrollY
        scrollView.post { scrollView.scrollTo(0, scrollY) }
    }

    private fun rebuildContent(actions: List<Action>) {
        content.removeAllViews()
        if (listStyle) buildList(content, actions) else buildGrid(content, actions)
    }

    /** Long-press picks the item up; subsequent movement drags it (scrolling is disallowed meanwhile). */
    private fun attachDrag(view: View, action: Action) {
        if (action.id == null) return
        view.setOnLongClickListener {
            draggingAction = action
            var parent = view.parent
            while (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true)
                parent = parent.parent
            }
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onActionDragStart?.invoke(action, view)
            true
        }
        view.setOnTouchListener { _, event ->
            if (draggingAction?.id != action.id) {
                false
            } else when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    onActionDragMove?.invoke(event.rawX, event.rawY)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    onActionDragMove?.invoke(event.rawX, event.rawY)
                    draggingAction = null
                    onActionDragEnd?.invoke()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    draggingAction = null
                    onActionDragCancel?.invoke()
                    true
                }
                else -> false
            }
        }
    }

    private fun onActionClicked(action: Action) {
        action.run()
        action.refresh?.invoke()?.let { setActions(it) }
    }

    private fun buildList(content: LinearLayout, actions: List<Action>) {
        var group: String? = null
        actions.forEachIndexed { index, action ->
            if (action.group != group) {
                group = action.group
                if (!group.isNullOrBlank()) {
                    content.addView(text(group!!, 13f, context.getColor(R.color.kb_accent)).apply {
                        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                        setPadding(dp(12), dp(if (index == 0) 8 else 18), dp(12), dp(6))
                    })
                }
            }
            content.addView(listRow(action))
            if (index != actions.lastIndex) {
                content.addView(View(context).apply {
                    setBackgroundColor(context.getColor(R.color.preview_border))
                    alpha = 0.55f
                }, LayoutParams(LayoutParams.MATCH_PARENT, dp(1)).apply {
                    marginStart = dp(60)
                    marginEnd = dp(12)
                })
            }
        }
    }

    private fun listRow(action: Action): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(64)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        isClickable = true
        isFocusable = true
        val stateDescription = action.selected?.let {
            context.getString(if (it) R.string.tool_enabled else R.string.tool_disabled)
        }
        contentDescription = listOfNotNull(action.label, action.detail, stateDescription)
            .joinToString("، ")
        applyRipple(this)
        setOnClickListener { onActionClicked(action) }
        attachDrag(this, action)

        addView(icon(action, 48))
        val labels = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(action.label, 15f).apply {
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val detail = listOfNotNull(action.detail, stateDescription)
                .joinToString(" • ")
            if (detail.isNotBlank()) {
                addView(text(detail, 12f, context.getColor(R.color.preview_before)).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }
        addView(labels, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(12)
            marginEnd = dp(8)
        })

        if (action.selected == true) {
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_kb_check)
                setColorFilter(context.getColor(R.color.kb_accent))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LayoutParams(dp(28), dp(28)))
        } else if (action.selected == null) {
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_kb_chevron)
                setColorFilter(context.getColor(R.color.preview_before))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LayoutParams(dp(28), dp(28)))
        }
    }

    private fun buildGrid(content: LinearLayout, actions: List<Action>) {
        // Keep one continuous, source-ordered grid; headings would break the visual stacking.
        val safeColumns = if (resources.configuration.screenWidthDp >= 390) 6 else 5
        actions.chunked(safeColumns).forEach { rowActions ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
            }
            rowActions.forEach { action ->
                val cell = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    minimumHeight = dp(76)
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                    isClickable = true
                    isFocusable = true
                    val stateDescription = action.selected?.let {
                        context.getString(if (it) R.string.tool_enabled else R.string.tool_disabled)
                    }
                    contentDescription = listOfNotNull(action.label, action.detail, stateDescription)
                        .joinToString("، ")
                    applyRipple(this)
                    setOnClickListener { onActionClicked(action) }
                    attachDrag(this, action)
                    addView(icon(action, 44))
                    val labelColor = if (action.selected == false) {
                        context.getColor(R.color.preview_before)
                    } else {
                        context.getColor(R.color.kb_key_label)
                    }
                    addView(text(
                        if (action.selected == true) "${action.label}  ✓" else action.label,
                        11f,
                        labelColor
                    ).apply {
                        gravity = Gravity.CENTER
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(0, dp(4), 0, 0)
                    })
                }
                row.addView(cell, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                })
            }
            repeat(safeColumns - rowActions.size) {
                row.addView(Space(context), LayoutParams(0, dp(1), 1f))
            }
            content.addView(row)
        }
    }

}
