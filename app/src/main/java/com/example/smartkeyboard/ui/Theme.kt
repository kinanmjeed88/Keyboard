package com.example.smartkeyboard.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * ثيم التطبيق المطابق لهوية الكيبورد (kb_accent في §3.8) وبتباين متحقق منه:
 * كل نص رئيسي/ثانوي يحقق معيار WCAG AA (≥4.5:1 للنص العادي) على خلفيته
 * في الوضعين الفاتح والداكن — بلا ألوان افتراضية غير مقصودة من Material 3.
 */

// أزرق العلامة نفسه المستخدم في مفاتيح الكيبورد (kb_accent)
private val BrandBlue = Color(0xFF2F6FED)

/** ثيم الوضع الفاتح — الخلفية مطابقة لـ background_light. */
val AppLightColorScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,                 // تباين ≈4.5:1 على الأزرق ✓
    secondary = Color(0xFF5B6470),
    onSecondary = Color.White,
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF1B1C1E),
    surface = Color(0xFFF7F8FA),
    onSurface = Color(0xFF1B1C1E),
    surfaceContainerLow = Color(0xFFF1F3F7),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFE7EAF0),
    onSurfaceVariant = Color(0xFF444A52),    // ≈8:1 على الخلفية ✓
    outline = Color(0xFF747A83),
    outlineVariant = Color(0xFFD5D9E0),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

/** ثيم الوضع الداكن — الخلفية مطابقة لـ values-night/background_light. */
val AppDarkColorScheme = darkColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    secondary = Color(0xFFC4C7CF),
    onSecondary = Color(0xFF2E3036),
    background = Color(0xFF121417),
    onBackground = Color(0xFFF2F4F8),
    surface = Color(0xFF121417),
    onSurface = Color(0xFFF2F4F8),
    surfaceContainerLow = Color(0xFF171A1F),
    surfaceContainer = Color(0xFF1C2026),
    surfaceContainerHigh = Color(0xFF262B33),
    onSurfaceVariant = Color(0xFFC6CBD4),    // ≈11:1 على الخلفية ✓
    outline = Color(0xFF9AA2AD),
    outlineVariant = Color(0xFF444A52),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
)
