package com.example.smartkeyboard.toolbar

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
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
    var onActionSelectionTap: ((Action) -> Unit)? = null
    private var selectedActionId: String? = null
    private var selectedViewRef: View? = null
    private var selectedPrevForeground: android.graphics.drawable.Drawable? = null
    private var dragCandidateView: View? = null
    private var dragCandidateAction: Action? = null
    private var dragDownTimeMs = 0L
    private var dragDownX = 0f
    private var dragDownY = 0f
    private var dragLastRawX = 0f
    private var dragLastRawY = 0f
    private var dragActive = false
    private val draggableViews = mutableListOf<View>()
    private val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val touchSlopPx: Int = ViewConfiguration.get(context).scaledTouchSlop
    /** Beyond this travel before the pickup timeout the gesture is a scroll, not a drag. */
    private val scrollIntentPx: Int =
        maxOf(touchSlopPx * 3, (48 * resources.displayMetrics.density).toInt())

    private val dragPickupRunnable = Runnable {
        if (!dragActive && dragCandidateAction != null) {
            startDragCandidate(dragLastRawX, dragLastRawY)
        }
    }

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
        val keepSelection = selectedActionId
        selectedViewRef = null
        selectedPrevForeground = null
        content.removeAllViews()
        if (listStyle) buildList(content, actions) else buildGrid(content, actions)
        draggableViews.clear()
        collectDraggableViews(content)
        if (keepSelection != null) setSelectedActionId(keepSelection)
    }

    private fun collectDraggableViews(view: View) {
        if ((view.tag as? Action)?.id != null) draggableViews.add(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) collectDraggableViews(view.getChildAt(i))
        }
    }

    /**
     * Drag-to-strip is driven here, above the inner ScrollView.
     *
     * Pressing a tagged item disallows ScrollView interception while pickup
     * is pending, so slow drift during the hold cannot cancel it. At the
     * long-press timeout the item lifts (ghost + haptic) even before any
     * movement; travelling past a generous threshold before the timeout
     * declares a scroll instead. Once lifted, the panel intercepts the
     * stream and forwards raw coordinates until drop/cancel.
     * Rows/cells carry their [Action] as their view tag.
     */
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(dragPickupRunnable)
                dragActive = false
                clearDragCandidate()
                dragDownTimeMs = ev.eventTime
                dragDownX = ev.x
                dragDownY = ev.y
                dragLastRawX = ev.rawX
                dragLastRawY = ev.rawY
                val hit = findCandidateAt(ev.rawX, ev.rawY)
                dragCandidateView = hit
                dragCandidateAction = (hit?.tag as? Action)?.takeIf { it.id != null }
                if (dragCandidateAction != null) {
                    scrollView.requestDisallowInterceptTouchEvent(true)
                    postDelayed(dragPickupRunnable, longPressTimeoutMs)
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragCandidateAction != null || dragActive) {
                    dragLastRawX = ev.rawX
                    dragLastRawY = ev.rawY
                }
                if (dragActive) return true
                if (dragCandidateAction != null) {
                    if (ev.eventTime - dragDownTimeMs >= longPressTimeoutMs) {
                        startDragCandidate(ev.rawX, ev.rawY)
                        return true
                    }
                    val dx = ev.x - dragDownX
                    val dy = ev.y - dragDownY
                    if (dx * dx + dy * dy > scrollIntentPx * scrollIntentPx) {
                        // Travelled far before the pickup timeout: this is a scroll.
                        clearDragCandidate()
                    }
                }
                return false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (dragActive) return true
                clearDragCandidate()
                return false
            }
            MotionEvent.ACTION_UP -> {
                if (dragActive) return true
                val heldLongEnough = ev.eventTime - dragDownTimeMs >= longPressTimeoutMs
                return if (dragCandidateAction != null && heldLongEnough) {
                    startDragCandidate(ev.rawX, ev.rawY)
                    finishDrag(ev.rawX, ev.rawY, cancelled = false)
                    true
                } else {
                    clearDragCandidate()
                    false
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                clearDragCandidate()
                return dragActive
            }
            else -> return dragActive
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragActive) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> onActionDragMove?.invoke(event.rawX, event.rawY)
            MotionEvent.ACTION_UP -> finishDrag(event.rawX, event.rawY, cancelled = false)
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN ->
                finishDrag(event.rawX, event.rawY, cancelled = true)
        }
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(dragPickupRunnable)
        val wasActive = dragActive
        dragActive = false
        clearDragCandidate()
        if (wasActive) onActionDragCancel?.invoke()
    }

    private fun startDragCandidate(rawX: Float, rawY: Float) {
        val action = dragCandidateAction ?: return
        val view = dragCandidateView ?: return
        dragActive = true
        removeCallbacks(dragPickupRunnable)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onActionDragStart?.invoke(action, view)
        onActionDragMove?.invoke(rawX, rawY)
    }

    private fun finishDrag(rawX: Float, rawY: Float, cancelled: Boolean) {
        if (!cancelled) onActionDragMove?.invoke(rawX, rawY)
        dragActive = false
        clearDragCandidate()
        if (cancelled) onActionDragCancel?.invoke() else onActionDragEnd?.invoke()
    }

    private fun clearDragCandidate() {
        removeCallbacks(dragPickupRunnable)
        scrollView.requestDisallowInterceptTouchEvent(false)
        dragCandidateView = null
        dragCandidateAction = null
    }

    /** Framework-geometry hit test over registered tagged rows/cells (scroll-safe). */
    private fun findCandidateAt(rawX: Float, rawY: Float): View? {
        val rect = Rect()
        for (view in draggableViews) {
            if (view.getGlobalVisibleRect(rect) &&
                rect.contains(rawX.toInt(), rawY.toInt())
            ) {
                return view
            }
        }
        return null
    }

    /** Highlights the selected tool cell (tap-to-swap); null clears the highlight. */
    fun setSelectedActionId(id: String?) {
        selectedActionId = id
        selectedViewRef?.let { it.foreground = selectedPrevForeground }
        selectedViewRef = null
        selectedPrevForeground = null
        if (id == null) return
        val target = draggableViews.firstOrNull { (it.tag as? Action)?.id == id } ?: return
        selectedViewRef = target
        selectedPrevForeground = target.foreground
        val accent = context.getColor(R.color.kb_accent)
        target.foreground = ColorDrawable(
            Color.argb(90, Color.red(accent), Color.green(accent), Color.blue(accent))
        )
    }

    private fun onActionClicked(action: Action) {
        if (selectedActionId != null && action.id != null) {
            onActionSelectionTap?.invoke(action)
            return
        }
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
        tag = action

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
                    tag = action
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
