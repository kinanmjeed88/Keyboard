package com.example.smartkeyboard.ime

/**
 * الارتفاع المُهيأ يُقاس من أعلى شريط أيقونات الكيبورد (بداية الكيبورد)،
 * ولا يبدأ من صف الأرقام/المفاتيح: الشريط العلوي والاقتراحات جزء من
 * الارتفاع الكلي، ومنطقة المفاتيح هي ما تبقى تحتهما.
 *
 * عند فتح صفحة كاملة (أدوات/ذكاء/حافظة/إيموجي/معاينة/صوت) يختفي الشريط
 * العلوي، فتحتل الصفحة الارتفاع الكلي كاملاً — فيبقى ارتفاع نافذة
 * الكيبورد ثابتاً في كل الحالات ولا تقفز الصفحات أطول من الكيبورد.
 */
internal object KeyboardSurfaceLayoutPolicy {

    /** الارتفاع الكلي لنافذة الكيبورد من أعلى شريط الأيقونات إلى الأسفل. */
    fun totalHeightPx(totalHeightDp: Int, density: Float): Int =
        (totalHeightDp.coerceIn(180, 420) * density).toInt().coerceAtLeast(1)

    /**
     * ارتفاع منطقة المحتوى تحت الشريط: الكلي ناقص ارتفاع الشريط المرئي
     * حالياً (صفر عند فتح صفحة كاملة لأن الشريط مختفٍ، فتأخذ الصفحة الكلي).
     */
    fun containerHeightPx(totalHeightDp: Int, density: Float, toolbarHeightPx: Int): Int =
        (totalHeightPx(totalHeightDp, density) - toolbarHeightPx.coerceAtLeast(0))
            .coerceAtLeast(1)
}
