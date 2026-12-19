package com.example.smartkeyboard.ime

/**
 * ارتفاع حاوية السطح ثابت دائماً: صفحات الأدوات والذكاء الاصطناعي والحافظة
 * والإيموجي والمعاينة والصوت تشارك المفاتيح الارتفاع نفسه تماماً، بدل أن
 * تتمدد بارتفاع الشريط العلوي فتصبح أطول من الكيبورد العادي.
 */
internal object KeyboardSurfaceLayoutPolicy {
    fun containerHeightPx(keyboardHeightDp: Int, density: Float): Int =
        (keyboardHeightDp.coerceIn(180, 420) * density).toInt().coerceAtLeast(1)
}
