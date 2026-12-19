package com.example.smartkeyboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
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

    /** اختيار اقتراح من نافذة الاقتراحات فوق الحرف المضغوط */
    var onSuggestionSelected: ((String) -> Unit)? = null

    /** أداء زر وظيفي */
    var onAction: ((KeyboardAction) -> Unit)? = null

    /** Label supplied by EditorActionPolicy for the current editor action. */
    var enterLabel: String = "↵"
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    var language: String = Layouts.LANG_AR
        set(value) {
            if (field == value) return
            field = value
            currencyLocale = Locale.forLanguageTag(value)
            shiftController.reset()
            pageLetters = true
            symbolsShifted = false
            layoutDirection =
                if (value == Layouts.LANG_AR) LAYOUT_DIRECTION_RTL else LAYOUT_DIRECTION_LTR
            rebuild()
        }

    private var currencyLocale: Locale = Locale.forLanguageTag(Layouts.LANG_AR)

    /** Uses the active IME subtype, not the device's unrelated display locale. */
    fun setKeyboardLocale(value: Locale) {
        if (currencyLocale == value) return
        currencyLocale = value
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
    private var symbolsShifted = false
    private val shiftController = ShiftController()

    private data class PlacedKey(
        val key: Layouts.KeyDef,
        val visual: RectF,
        val cell: RectF
    )

    private var rows: List<List<Layouts.KeyDef>> = emptyList()
    private var placed: List<PlacedKey> = emptyList()
    private var halfGap = 0f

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

    // ——— حالة اللمس ———
    private var pressed: PlacedKey? = null
    private var spaceDownX = 0f
    private var spaceSwiped = false
    private var suppressUpCommit = false
    private var popup: PopupWindow? = null
    private var suggestionPopup: PopupWindow? = null
    private var lastCharacterAnchor: RectF? = null
    private var activePointerId = -1
    private var backspaceConsumedOnDown = false
    private var backspaceRepeated = false

    private val longPressRunnable = Runnable { showSecondaryPopup() }

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (pressed?.key?.kind == Layouts.Kind.BACKSPACE) {
                backspaceRepeated = true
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

    fun toggleShift() {
        if (!pageLetters) {
            // On symbol pages Shift is the reference "more symbols" toggle, not caps lock.
            symbolsShifted = !symbolsShifted
            shiftController.reset()
        } else {
            shiftController.onShiftClick(SystemClock.uptimeMillis())
        }
        rebuild()
    }

    /** Call after committing text so one-shot Shift does not remain latched. */
    fun onCharacterCommitted() {
        val before = shiftController.snapshot()
        val after = shiftController.onCharacterCommitted()
        if (before != after) rebuild()
    }

    fun togglePage() {
        pageLetters = !pageLetters
        symbolsShifted = false
        shiftController.reset()
        rebuild()
    }

    fun isLettersPage(): Boolean = pageLetters

    fun isShiftedSymbolsPage(): Boolean = !pageLetters && symbolsShifted

    private fun rebuild() {
        dismissSuggestionPopup()
        val desiredDirection = if (language == Layouts.LANG_AR) {
            LAYOUT_DIRECTION_RTL
        } else {
            LAYOUT_DIRECTION_LTR
        }
        if (layoutDirection != desiredDirection) layoutDirection = desiredDirection
        val shiftState = shiftController.snapshot()
        rows = Layouts.buildRows(
            lang = language,
            pageLetters = pageLetters,
            showNumberRow = showNumberRow,
            arabicNumerals = arabicNumerals,
            shift = shiftState.shifted,
            capsLock = shiftState.capsLocked,
            enterLabel = enterLabel,
            symbolsShifted = symbolsShifted,
            currency = CurrencyPolicy.forLocale(currencyLocale)
        )
        // A language, page or numeral change does not necessarily trigger onSizeChanged.
        computePlaced()
        requestLayout()
        invalidate()
    }

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        computePlaced()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val desiredWidth = max(suggestedMinimumWidth, (320 * density).toInt())
        val desiredHeight = max(suggestedMinimumHeight, (280 * density).toInt())
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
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

        halfGap = 2f * density
        val padH = 3f * density
        val padV = 2.5f * density

        val rowsTop = padV
        val rowsBottom = h - padV
        val rowHeight = (rowsBottom - rowsTop) / rows.size
        // Logical arrays use physical left-to-right key positions for both languages.
        // In particular, Arabic 101 starts with ض on the left; RTL must not mirror it again.
        val result = ArrayList<PlacedKey>(rows.sumOf { it.size })
        for ((rowIndex, row) in rows.withIndex()) {
            val rowTop = rowsTop + rowIndex * rowHeight
            val cells = KeyboardPlacementPolicy.placeRow(w, padH, row.map { it.weight })
            for ((keyIndex, key) in row.withIndex()) {
                val bounds = cells[keyIndex]
                val cell = RectF(bounds.left, rowTop, bounds.right, rowTop + rowHeight)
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
            canvas.drawRoundRect(r, radius, radius, paint)
            canvas.drawRoundRect(r, radius, radius, outline)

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
                cancelKeyCallbacks()
                if (popup != null) dismissPopup()
                dismissSuggestionPopup()
                lastCharacterAnchor = null
                pressed = null
                activePointerId = event.getPointerId(0)
                suppressUpCommit = false
                backspaceConsumedOnDown = false
                backspaceRepeated = false
                val key = keyAt(event.x, event.y) ?: return false
                pressed = key
                spaceSwiped = false
                spaceDownX = event.x
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                when (key.key.kind) {
                    Layouts.Kind.BACKSPACE -> {
                        backspaceConsumedOnDown = true
                        onAction?.invoke(KeyboardAction.BACKSPACE)
                        postDelayed(backspaceRepeatRunnable, BACKSPACE_REPEAT_DELAY_MS)
                    }
                    else -> if (key.key.secondaries.isNotEmpty()) {
                        postDelayed(longPressRunnable, LONG_PRESS_MS)
                    }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger cancels the gesture rather than creating ghost keys.
                cancelKeyCallbacks()
                pressed = null
                suppressUpCommit = true
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val pointerIndex = event.findPointerIndex(activePointerId)
                if (pointerIndex < 0 || popup != null) return true
                val x = event.getX(pointerIndex)
                val y = event.getY(pointerIndex)
                val cur = pressed ?: return true

                if (cur.key.kind == Layouts.Kind.SPACE && !spaceSwiped) {
                    if (abs(x - spaceDownX) > 40f * density) {
                        spaceSwiped = true
                        suppressUpCommit = true
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onAction?.invoke(KeyboardAction.SWITCH_LANGUAGE)
                    }
                    return true
                }

                val over = keyAt(x, y)
                if (over === cur) return true
                cancelKeyCallbacks()
                backspaceConsumedOnDown = false
                backspaceRepeated = false
                pressed = over
                if (over != null) {
                    when (over.key.kind) {
                        Layouts.Kind.BACKSPACE ->
                            postDelayed(backspaceRepeatRunnable, BACKSPACE_REPEAT_DELAY_MS)
                        else -> if (over.key.secondaries.isNotEmpty()) {
                            postDelayed(longPressRunnable, LONG_PRESS_MS)
                        }
                    }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    cancelKeyCallbacks()
                    pressed = null
                    activePointerId = -1
                    suppressUpCommit = true
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                cancelKeyCallbacks()
                val key = pressed
                pressed = null
                activePointerId = -1
                invalidate()
                if (key != null && !suppressUpCommit && popup == null) {
                    when (key.key.kind) {
                        Layouts.Kind.SPACE -> onKeyOutput?.invoke(" ")
                        Layouts.Kind.CHAR -> {
                            lastCharacterAnchor = RectF(key.visual)
                            onKeyOutput?.invoke(key.key.output)
                        }
                        Layouts.Kind.BACKSPACE -> {
                            if (!backspaceConsumedOnDown && !backspaceRepeated) {
                                onAction?.invoke(KeyboardAction.BACKSPACE)
                            }
                        }
                        Layouts.Kind.ENTER -> onAction?.invoke(KeyboardAction.ENTER)
                        Layouts.Kind.SHIFT -> onAction?.invoke(KeyboardAction.SHIFT)
                        Layouts.Kind.SWITCH_LANGUAGE ->
                            onAction?.invoke(KeyboardAction.SWITCH_LANGUAGE)
                        Layouts.Kind.SWITCH_PAGE -> onAction?.invoke(KeyboardAction.SWITCH_PAGE)
                        Layouts.Kind.EMOJI -> onAction?.invoke(KeyboardAction.EMOJI)
                        Layouts.Kind.MIC -> onAction?.invoke(KeyboardAction.MIC)
                    }
                }
                backspaceConsumedOnDown = false
                backspaceRepeated = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelKeyCallbacks()
                pressed = null
                activePointerId = -1
                backspaceConsumedOnDown = false
                backspaceRepeated = false
                suppressUpCommit = true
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
        val requestedColumns = key.key.secondaryColumns
        val columns = (if (requestedColumns > 0) requestedColumns else min(options.size, 5))
            .coerceIn(1, options.size)
        val availableWidth = (width - 2 * pad).coerceAtLeast(1)
        val cellWidth = min((52 * density).toInt(), availableWidth / columns).coerceAtLeast(1)
        val cellHeight = (48 * density).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // Option rows use the same physical order as their source list.
            layoutDirection = LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_preview_card)
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        options.chunked(columns).forEachIndexed { rowIndex, chunk ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = LAYOUT_DIRECTION_LTR
                gravity = Gravity.CENTER
            }
            chunk.forEachIndexed { columnIndex, output ->
                val optionIndex = rowIndex * columns + columnIndex
                val label = key.key.secondaryLabel(optionIndex)
                val tv = TextView(context).apply {
                    text = if (label == "\n") "↵" else label
                    contentDescription = if (label == "\n") "سطر جديد" else label
                    textSize = 20f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setTextColor(colors.label)
                    setPadding((2 * density).toInt(), 0, (2 * density).toInt(), 0)
                    setBackgroundResource(R.drawable.bg_key_popup_state)
                    setOnClickListener {
                        lastCharacterAnchor = RectF(key.visual)
                        dismissPopup()
                        onKeyOutput?.invoke(output)
                    }
                }
                row.addView(tv, LinearLayout.LayoutParams(cellWidth, cellHeight))
            }
            content.addView(row)
        }

        content.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST)
        )
        val popupW = content.measuredWidth.coerceIn(1, width.coerceAtLeast(1))
        val popupH = content.measuredHeight.coerceIn(1, height.coerceAtLeast(1))

        val gap = 4 * density
        val placement = SecondaryPopupPolicy.place(
            keyLeft = key.visual.left,
            keyTop = key.visual.top,
            keyRight = key.visual.right,
            keyBottom = key.visual.bottom,
            popupWidth = popupW,
            popupHeight = popupH,
            viewWidth = width,
            viewHeight = height,
            gap = gap
        )

        val win = PopupWindow(content, popupW, popupH, true)
        win.isOutsideTouchable = true
        win.elevation = 10f * density
        win.setOnDismissListener {
            if (popup === win) popup = null
            pressed = null
            suppressUpCommit = true
            invalidate()
        }
        popup = win
        val location = IntArray(2)
        getLocationOnScreen(location)
        try {
            win.showAtLocation(
                this,
                Gravity.NO_GRAVITY,
                location[0] + placement.x,
                location[1] + placement.y
            )
        } catch (_: RuntimeException) {
            dismissPopup()
        }
    }

    private fun dismissPopup() {
        val old = popup
        popup = null
        old?.setOnDismissListener(null)
        old?.dismiss()
        pressed = null
        suppressUpCommit = true
        invalidate()
    }

    /**
     * يعرض الاقتراحات مجمّعة داخل بطاقة فوق آخر حرف مضغوط مباشرة،
     * بدل الاكتفاء بشريط الاقتراحات البعيد أعلى الكيبورد.
     */
    fun showSuggestionsAboveLastKey(suggestions: List<String>) {
        val anchor = lastCharacterAnchor ?: return
        val items = suggestions.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8)
        if (items.isEmpty()) {
            dismissSuggestionPopup()
            return
        }
        if (!isAttachedToWindow) return

        val density = resources.displayMetrics.density
        val pad = (8 * density).toInt()
        val cellHeight = (44 * density).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_preview_card)
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        items.chunked(3).forEach { chunk ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            chunk.forEach { item ->
                val tv = TextView(context).apply {
                    text = item
                    contentDescription = item
                    textSize = 15f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    minWidth = (64 * density).toInt()
                    maxWidth = (120 * density).toInt()
                    setTextColor(colors.label)
                    setPadding((8 * density).toInt(), 0, (8 * density).toInt(), 0)
                    setBackgroundResource(R.drawable.bg_key_popup_state)
                    setOnClickListener {
                        dismissSuggestionPopup()
                        lastCharacterAnchor = null
                        onSuggestionSelected?.invoke(item)
                    }
                }
                row.addView(tv, LinearLayout.LayoutParams(-2, cellHeight))
            }
            content.addView(row)
        }

        val maxWidth = (resources.displayMetrics.widthPixels - 2 * pad).coerceAtLeast(1)
        val maxHeight = (resources.displayMetrics.heightPixels * 0.45f).toInt().coerceAtLeast(1)
        content.measure(
            MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
        )
        val popupW = content.measuredWidth.coerceIn(1, maxWidth)
        val popupH = content.measuredHeight.coerceIn(1, maxHeight)

        dismissSuggestionPopup()
        val win = PopupWindow(content, popupW, popupH, true)
        win.isOutsideTouchable = true
        win.elevation = 10f * density
        win.setOnDismissListener { if (suggestionPopup === win) suggestionPopup = null }
        suggestionPopup = win

        val location = IntArray(2)
        getLocationOnScreen(location)
        val gap = (4 * density).roundToInt()
        val maxX = (resources.displayMetrics.widthPixels - popupW).coerceAtLeast(0)
        val popupX = (location[0] + anchor.centerX() - popupW / 2f).roundToInt().coerceIn(0, maxX)
        val aboveY = (location[1] + anchor.top - popupH - gap).roundToInt()
        val popupY = if (aboveY >= 0) aboveY
            else (location[1] + anchor.bottom + gap).roundToInt().coerceAtLeast(0)
        try {
            win.showAtLocation(this, Gravity.NO_GRAVITY, popupX, popupY)
        } catch (_: RuntimeException) {
            dismissSuggestionPopup()
        }
    }

    fun dismissSuggestionPopup() {
        val old = suggestionPopup
        suggestionPopup = null
        old?.setOnDismissListener(null)
        old?.dismiss()
    }

    override fun onDetachedFromWindow() {
        cancelKeyCallbacks()
        activePointerId = -1
        dismissPopup()
        dismissSuggestionPopup()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val LONG_PRESS_MS = 400L
        private const val BACKSPACE_REPEAT_DELAY_MS = 400L
        private const val BACKSPACE_REPEAT_MS = 60L
    }
}
