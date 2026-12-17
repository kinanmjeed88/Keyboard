package com.example.smartkeyboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.smartkeyboard.R
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** أفعال مفاتيح الوظائف */
enum class KeyboardAction {
    BACKSPACE, ENTER, SHIFT, SWITCH_LANGUAGE, SWITCH_PAGE, EMOJI, MIC
}

/**
 * لوحة المفاتيح المخصصة (Views / Custom View — القرار المعتمد §1).
 *
 * تحقق من:
 *  — §3.7 مقبض سحب لتعديل الارتفاع 180–420dp.
 *  — §3.8 ألوان موحّدة للفاتح/الداكن (تُعاد قراءتها من الموارد).
 *  — §3.9 هوامش متساوية وزوايا منتظمة + توسيع Hit Box إلى منتصف الفراغ المجاور.
 *  — §3.12 صف أرقام اختياري مع نسق 123/١٢٣.
 *  — §3.13 تبديل اللغة بزر + سحب أفقي على المسافة، واتجاه RTL/LTR.
 *  — الحروف الثانوية عبر الضغط المطول (نافذة خيارات).
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** إخراج نص (حرف/رقم/مسافة/إيموجي) */
    var onKeyOutput: ((String) -> Unit)? = null

    /** أداء زر وظيفي */
    var onAction: ((KeyboardAction) -> Unit)? = null

    /** الارتفاع الجديد بالـ dp أثناء/بعد السحب (180–420) */
    var onHeightDrag: ((Int, Boolean) -> Unit)? = null

    var language: String = Layouts.LANG_AR
        set(value) {
            if (field == value) return
            field = value
            shift = false
            pageLetters = true
            layoutDirection =
                if (value == Layouts.LANG_AR) LAYOUT_DIRECTION_RTL else LAYOUT_DIRECTION_LTR
            rebuild()
        }

    var showNumberRow: Boolean = true
        set(value) {
            if (field != value) { field = value; rebuild() }
        }

    var arabicNumerals: Boolean = false
        set(value) {
            if (field != value) { field = value; rebuild() }
        }

    private var pageLetters = true
    private var shift = false

    private data class PlacedKey(
        val key: Layouts.KeyDef,
        val visual: RectF,
        val cell: RectF
    )

    private var rows: List<List<Layouts.KeyDef>> = emptyList()
    private var placed: List<PlacedKey> = emptyList()
    private var handleHeight = 0f
    private var halfGap = 0f
    private var lastDragDp = 0

    // ——— الألوان (تُقرأ من الموارد لتوحيد الفاتح/الداكن §3.8) ———
    private class Colors(ctx: Context) {
        val background = ContextCompat.getColor(ctx, R.color.kb_background)
        val keyBg = ContextCompat.getColor(ctx, R.color.kb_key_bg)
        val keyPressed = ContextCompat.getColor(ctx, R.color.kb_key_bg_pressed)
        val special = ContextCompat.getColor(ctx, R.color.kb_key_special_bg)
        val specialPressed = ContextCompat.getColor(ctx, R.color.kb_key_special_bg_pressed)
        val label = ContextCompat.getColor(ctx, R.color.kb_key_label)
        val specialLabel = ContextCompat.getColor(ctx, R.color.kb_key_special_label)
        val accent = ContextCompat.getColor(ctx, R.color.kb_accent)
        val accentPressed = ContextCompat.getColor(ctx, R.color.kb_accent_pressed)
        val accentLabel = ContextCompat.getColor(ctx, R.color.kb_accent_label)
        val handle = ContextCompat.getColor(ctx, R.color.kb_handle)
    }

    private var colors = Colors(context)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
        color = 0x99000000.toInt()
    }
    private val globe = requireNotNull(ContextCompat.getDrawable(context, R.drawable.ic_kb_language)).mutate()
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // ——— حالة اللمس ———
    private var pressed: PlacedKey? = null
    private var draggingHeight = false
    private var startHeightPx = 0
    private var dragStartY = 0f
    private var spaceDownX = 0f
    private var spaceSwiped = false
    private var suppressUpCommit = false
    private var popup: PopupWindow? = null

    private val longPressRunnable = Runnable { showSecondaryPopup() }

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (pressed?.key?.kind == Layouts.Kind.BACKSPACE) {
                onAction?.invoke(KeyboardAction.BACKSPACE)
                postDelayed(this, BACKSPACE_REPEAT_MS)
            }
        }
    }

    init {
        isFocusable = true
        isHapticFeedbackEnabled = true
        layoutDirection = LAYOUT_DIRECTION_RTL
        rebuild()
    }

    /** إعادة قراءة الألوان (عند تغيير وضع الثيم §3.8) */
    fun refreshTheme(themeContext: Context) {
        colors = Colors(themeContext)
        invalidate()
    }

    fun toggleShift() { shift = !shift; rebuild() }

    fun togglePage() { pageLetters = !pageLetters; rebuild() }

    fun isLettersPage(): Boolean = pageLetters

    private fun rebuild() {
        rows = Layouts.buildRows(
            lang = language,
            pageLetters = pageLetters,
            showNumberRow = showNumberRow,
            arabicNumerals = arabicNumerals,
            shift = shift
        )
        requestLayout()
        invalidate()
    }

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        computePlaced()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(suggestedMinimumHeight, heightMeasureSpec)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computePlaced()
    }

    /**
     * حساب مواضع المفاتيح:
     *  — الخانات (cell) تتلاصق تماماً حتى تلتقي الفراغات عند منتصفها،
     *    والشكل المرسوم (visual) مقصوص بمقدار نصف الفراغ من كل جهة،
     *    فـ Hit Box يغطي منتصف الفراغ المجاور ويقلل المناطق الميتة (§3.9).
     */
    private fun computePlaced() {
        if (width <= 0 || height <= 0 || rows.isEmpty()) return
        val density = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()

        handleHeight = 14f * density
        halfGap = 2f * density
        val padH = 3f * density
        val padV = 2.5f * density

        val rowsTop = handleHeight + padV
        val rowsBottom = h - padV
        val rowHeight = (rowsBottom - rowsTop) / rows.size
        // Layouts specifies physical left-to-right positions independently of text direction.

        val result = ArrayList<PlacedKey>(rows.sumOf { it.size })
        for ((rowIndex, row) in rows.withIndex()) {
            val rowTop = rowsTop + rowIndex * rowHeight
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val usable = w - 2f * padH
            var cumulative = 0f
            for (key in row) {
                val cellW = usable * key.weight / totalWeight
                val cellLeft = padH + cumulative
                cumulative += cellW
                val cell = RectF(cellLeft, rowTop, cellLeft + cellW, rowTop + rowHeight)
                val visual = RectF(
                    cell.left + halfGap,
                    cell.top + halfGap * 2,
                    cell.right - halfGap,
                    cell.bottom - halfGap * 2
                )
                if (visual.width() > 2f && visual.height() > 2f) {
                    result.add(PlacedKey(key, visual, cell))
                }
            }
        }
        placed = result
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        canvas.drawColor(colors.background)

        // مقبض سحب الارتفاع (§3.7)
        val handleHalfW = 20f * density
        val handleTop = 4f * density
        val handleBottom = handleTop + 4f * density
        handlePaint.color = colors.handle
        canvas.drawRoundRect(
            RectF(width / 2f - handleHalfW, handleTop, width / 2f + handleHalfW, handleBottom),
            2f * density, 2f * density, handlePaint
        )

        val radius = 7f * density
        for (pk in placed) {
            val k = pk.key
            val r = pk.visual
            val isPressed = pk === pressed
            paint.color = when {
                k.isAccent && isPressed -> colors.accentPressed
                k.isAccent -> colors.accent
                k.isSpecial && isPressed -> colors.specialPressed
                k.isSpecial -> colors.special
                isPressed -> colors.keyPressed
                else -> colors.keyBg
            }
            if (!k.isSpecial || isPressed) {
                canvas.drawRoundRect(r, radius, radius, paint)
                canvas.drawRoundRect(r, radius, radius, outline)
            }

            textPaint.color = when {
                k.isAccent && isPressed -> colors.accentLabel
                k.isSpecial -> colors.specialLabel
                else -> colors.label
            }
            if (k.kind == Layouts.Kind.SWITCH_LANGUAGE) {
                val side = min(r.width(), r.height()) * 0.8f
                globe.setTint(textPaint.color)
                globe.setBounds(0, 0, side.toInt(), side.toInt())
                canvas.save()
                canvas.translate(r.centerX() - side / 2, r.centerY() - side / 2)
                globe.draw(canvas)
                canvas.restore()
                continue
            }
            val base = min(r.height() * 0.50f, r.width() * 0.62f)
            val size = if (k.label.length > 2) base * 0.70f else base
            textPaint.textSize = size.coerceAtLeast(9f * density)
            val measured = textPaint.measureText(k.label)
            if (measured > r.width() * 0.9f) textPaint.textSize *= r.width() * 0.9f / measured
            val textY = r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(k.label, r.centerX(), textY, textPaint)
        }
    }

    private fun keyAt(x: Float, y: Float): PlacedKey? =
        placed.firstOrNull { it.cell.contains(x, y) }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val density = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // منطقة المقبض العلوي: سحب تعديل الارتفاع (§3.7)
                if (event.y <= handleHeight) {
                    draggingHeight = true
                    dragStartY = event.rawY
                    startHeightPx = height
                    lastDragDp = (height / density).roundToInt()
                    return true
                }
                val key = keyAt(event.x, event.y) ?: return false
                pressed = key
                spaceSwiped = false
                suppressUpCommit = false
                spaceDownX = event.x
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                when (key.key.kind) {
                    Layouts.Kind.BACKSPACE ->
                        postDelayed(backspaceRepeatRunnable, BACKSPACE_REPEAT_DELAY_MS)
                    else ->
                        if (key.key.secondaries.isNotEmpty()) {
                            postDelayed(longPressRunnable, LONG_PRESS_MS)
                        }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (draggingHeight) {
                    val dy = dragStartY - event.rawY
                    val newDp = ((startHeightPx + dy) / density).roundToInt().coerceIn(180, 420)
                    if (newDp != lastDragDp) {
                        lastDragDp = newDp
                        onHeightDrag?.invoke(newDp, false)
                    }
                    return true
                }
                val cur = pressed ?: return false

                // سحب أفقي على المسافة = تبديل اللغة (§3.13)
                if (cur.key.kind == Layouts.Kind.SPACE && !spaceSwiped) {
                    if (abs(event.x - spaceDownX) > 40f * density) {
                        spaceSwiped = true
                        suppressUpCommit = true
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onAction?.invoke(KeyboardAction.SWITCH_LANGUAGE)
                    }
                    return true
                }

                val over = keyAt(event.x, event.y)
                if (over === cur) return true
                cancelKeyCallbacks()
                pressed = over
                if (over != null) {
                    when (over.key.kind) {
                        Layouts.Kind.BACKSPACE ->
                            postDelayed(backspaceRepeatRunnable, BACKSPACE_REPEAT_DELAY_MS)
                        else ->
                            if (over.key.secondaries.isNotEmpty()) {
                                postDelayed(longPressRunnable, LONG_PRESS_MS)
                            }
                    }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (draggingHeight) {
                    draggingHeight = false
                    onHeightDrag?.invoke(lastDragDp, true)
                    return true
                }
                cancelKeyCallbacks()
                val key = pressed
                pressed = null
                invalidate()
                if (key != null && !suppressUpCommit) {
                    when (key.key.kind) {
                        Layouts.Kind.SPACE -> onKeyOutput?.invoke(" ")
                        Layouts.Kind.CHAR -> onKeyOutput?.invoke(key.key.output)
                        Layouts.Kind.BACKSPACE -> onAction?.invoke(KeyboardAction.BACKSPACE)
                        Layouts.Kind.ENTER -> onAction?.invoke(KeyboardAction.ENTER)
                        Layouts.Kind.SHIFT -> onAction?.invoke(KeyboardAction.SHIFT)
                        Layouts.Kind.SWITCH_LANGUAGE ->
                            onAction?.invoke(KeyboardAction.SWITCH_LANGUAGE)
                        Layouts.Kind.SWITCH_PAGE -> onAction?.invoke(KeyboardAction.SWITCH_PAGE)
                        Layouts.Kind.EMOJI -> onAction?.invoke(KeyboardAction.EMOJI)
                        Layouts.Kind.MIC -> onAction?.invoke(KeyboardAction.MIC)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (draggingHeight) {
                    draggingHeight = false
                    onHeightDrag?.invoke(lastDragDp, true)
                }
                cancelKeyCallbacks()
                pressed = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun cancelKeyCallbacks() {
        removeCallbacks(backspaceRepeatRunnable)
        removeCallbacks(longPressRunnable)
    }

    /** نافذة الضغط المطول: حروف ثانوية وهمزات (§3.13) */
    private fun showSecondaryPopup() {
        val key = pressed ?: return
        val options = key.key.secondaries
        if (options.isEmpty()) return
        suppressUpCommit = true

        val density = resources.displayMetrics.density
        val pad = (8 * density).toInt()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.bg_preview_card)
            setPadding(pad, pad / 2, pad, pad / 2)
            gravity = Gravity.CENTER_VERTICAL
        }
        for (opt in options) {
            val tv = TextView(context).apply {
                text = opt
                textSize = 20f
                setTextColor(colors.label)
                setPadding(pad, pad / 2, pad, pad / 2)
                setOnClickListener {
                    onKeyOutput?.invoke(opt)
                    dismissPopup()
                }
            }
            row.addView(tv)
        }

        row.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST)
        )
        val popupW = row.measuredWidth
        val popupH = row.measuredHeight

        val x = key.visual.left.roundToInt()
            .coerceIn(0, (width - popupW).coerceAtLeast(0))
        val yAbove = (key.visual.top - popupH - 4 * density).roundToInt()
        val y = yAbove.coerceAtLeast(0)

        val win = PopupWindow(row, popupW, popupH, true).apply {
            isOutsideTouchable = true
            elevation = 10f * density
        }
        popup = win
        win.showAtLocation(this, Gravity.TOP or Gravity.START, x, y)
    }

    private fun dismissPopup() {
        popup?.dismiss()
        popup = null
    }

    override fun onDetachedFromWindow() {
        cancelKeyCallbacks()
        dismissPopup()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val LONG_PRESS_MS = 400L
        private const val BACKSPACE_REPEAT_DELAY_MS = 400L
        private const val BACKSPACE_REPEAT_MS = 60L
    }
}
