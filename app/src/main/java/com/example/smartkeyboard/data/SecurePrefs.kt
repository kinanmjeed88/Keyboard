package com.example.smartkeyboard.data

import android.content.Context
import android.content.res.Configuration
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * تخزين آمن لمفاتيح API وإعدادات الكيبورد الحساسة.
 * — الوثيقة §5: تشفير المفاتيح محلياً باستخدام Android Keystore.
 * — الكود التأسيسي §8.1 مع تطبيق ملاحظة §9 (التحقق من HTTPS عند الاستخدام).
 */
class SecurePrefs(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "smart_kb_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var apiKey: String
        get() = prefs.getString("api_key", "") ?: ""
        set(value) = prefs.edit().putString("api_key", value.trim()).apply()

    var baseUrl: String
        get() = prefs.getString("base_url", "https://api.openai.com/v1")
            ?: "https://api.openai.com/v1"
        set(value) = prefs.edit().putString("base_url", value.trim().trimEnd('/')).apply()

    var modelName: String
        get() = prefs.getString("model_name", "gpt-4o-mini") ?: "gpt-4o-mini"
        set(value) = prefs.edit().putString("model_name", value.trim()).apply()

    fun getKeyboardHeightDp(orientation: Int): Int {
        val key = if (orientation == Configuration.ORIENTATION_LANDSCAPE) "h_land" else "h_port"
        val defaultHeight = if (orientation == Configuration.ORIENTATION_LANDSCAPE) 210 else 280
        return prefs.getInt(key, defaultHeight).coerceIn(180, 420)
    }

    fun setKeyboardHeightDp(orientation: Int, dp: Int) {
        val key = if (orientation == Configuration.ORIENTATION_LANDSCAPE) "h_land" else "h_port"
        prefs.edit().putInt(key, dp.coerceIn(180, 420)).apply()
    }

    companion object {
        /**
         * الوثيقة §9: التحقق من Base URL باستخدام HTTPS ومنع الوجهات غير الموثوقة.
         * يعيد رسالة خطأ بالعربية إذا كان العنوان غير صالح.
         */
        fun validateBaseUrl(url: String): String? {
            val trimmed = url.trim().trimEnd('/')
            if (trimmed.isEmpty()) return "عنوان الخادم فارغ."
            if (!trimmed.startsWith("https://", ignoreCase = true)) {
                return "يجب استخدام عنوان HTTPS موثوق فقط."
            }
            val host = trimmed.removePrefix("https://").removePrefix("HTTPS://")
                .substringBefore('/').substringBefore('?')
            if (host.isBlank() || !host.contains('.')) {
                return "عنوان الخادم غير صالح."
            }
            return null
        }
    }
}

/**
 * إعدادات عادية غير حساسة (الثيم، صف الأرقام، نسق الأرقام…).
 * مفصولة عن SecurePrefs لأنها لا تحتاج تشفيراً.
 */
class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences("smart_kb_settings", Context.MODE_PRIVATE)

    /** "auto" | "dark" | "light" — الوثيقة §3.8 */
    var themeMode: String
        get() = prefs.getString("theme_mode", "auto") ?: "auto"
        set(value) = prefs.edit().putString("theme_mode", value).apply()

    /** إظهار صف الأرقام الثابت — الوثيقة §3.12 */
    var showNumberRow: Boolean
        get() = prefs.getBoolean("show_number_row", true)
        set(value) = prefs.edit().putBoolean("show_number_row", value).apply()

    /** نسق الأرقام: "123" أو "١٢٣" — الوثيقة §3.12 */
    var arabicNumerals: Boolean
        get() = prefs.getBoolean("arabic_numerals", false)
        set(value) = prefs.edit().putBoolean("arabic_numerals", value).apply()
}
