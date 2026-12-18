package com.example.smartkeyboard.toolbar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.example.smartkeyboard.R
import kotlin.math.roundToInt

/** Dedicated, centered resize affordance; resizing no longer steals touches from keyboard keys. */
internal class KeyboardResizeHandle @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    var readHeightDp: (() -> Int)? = null
    var onHeightChanged: ((Int, Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.kb_handle)
        style = Paint.Style.FILL
    }
    private var startY = 0f
    private var startHeight = 0
    private var active = false

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "اسحب لتغيير ارتفاع لوحة المفاتيح"
        minimumWidth = (40 * density).roundToInt()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = 1.5f * density
        val gap = 6f * density
        for (i in -1..1) canvas.drawCircle(width / 2f + i * gap, height / 2f, radius, dotPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startY = event.rawY
                startHeight = readHeightDp?.invoke() ?: return false
                active = true
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (active) {
                dispatchHeight(event.rawY, false)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (active) {
                dispatchHeight(event.rawY, true)
                active = false
                performClick()
                return true
            }
        }
        return active
    }

    private fun dispatchHeight(rawY: Float, finished: Boolean) {
        val deltaDp = ((startY - rawY) / density).roundToInt()
        onHeightChanged?.invoke((startHeight + deltaDp).coerceIn(180, 420), finished)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
