package com.example.smartkeyboard.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * تخزين آمن لمفاتيح API وإعدادات الكيبورد الحساسة.
 * — الوثيقة §5: تشفير المفاتيح محلياً باستخدام Android Keystore.
 * — الكود التأسيسي §8.1 مع تطبيق ملاحظة §9 (التحقق من HTTPS عند الاستخدام).
 */
internal data class SecurePrefsState(
    val historyEnabled: Boolean,
    val clipData: String,
    val apiKey: String,
    val baseUrl: String,
    val modelName: String,
    val heightPortraitDp: Int,
    val heightLandscapeDp: Int
)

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

    var historyEnabled: Boolean
        get() = prefs.getBoolean("history_enabled", true)
        set(value) = prefs.edit().putBoolean("history_enabled", value).apply()

    val clipData: String
        get() = prefs.getString("clip_data", "[]") ?: "[]"

    suspend fun readClipData(): String = withContext(Dispatchers.IO) {
        ClipboardStorage.mutex.withLock { clipData }
    }

    /** Returns false without publishing a successful write when Android rejects the commit. */
    suspend fun writeClipData(value: String): Boolean = withContext(Dispatchers.IO) {
        ClipboardStorage.mutex.withLock {
            prefs.edit().putString("clip_data", value).commit()
        }
    }

    fun saveConnection(key: String, url: String, model: String) {
        prefs.edit().putString("api_key", key).putString("base_url", url)
            .putString("model_name", model).apply()
    }

    val apiKey: String
        get() = prefs.getString("api_key", "") ?: ""

    val baseUrl: String
        get() = prefs.getString("base_url", "https://api.openai.com/v1")
            ?: "https://api.openai.com/v1"

    val modelName: String
        get() = prefs.getString("model_name", "gpt-4o-mini") ?: "gpt-4o-mini"

    // Non-secret UI values share one observable store across activity and IME instances.
    private val heights = context.getSharedPreferences("keyboard_heights", Context.MODE_PRIVATE)

    fun getKeyboardHeightDp(orientation: Int): Int {
        val key = if (orientation == Configuration.ORIENTATION_LANDSCAPE) "h_land" else "h_port"
        val defaultHeight = if (orientation == Configuration.ORIENTATION_LANDSCAPE) 210 else 280
        return heights.getInt(key, prefs.getInt(key, defaultHeight)).coerceIn(180, 420)
    }

    fun observeHeight(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        heights.registerOnSharedPreferenceChangeListener(listener)

    fun stopObservingHeight(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        heights.unregisterOnSharedPreferenceChangeListener(listener)

    fun setKeyboardHeightDp(orientation: Int, dp: Int) {
        val key = if (orientation == Configuration.ORIENTATION_LANDSCAPE) "h_land" else "h_port"
        heights.edit().putInt(key, dp.coerceIn(180, 420)).apply()
    }

    fun removeKey() {
        prefs.edit().remove("api_key").apply()
    }

    /** Internal synchronous snapshot used only by verified export/restore, never serialized whole. */
    internal fun captureState() = SecurePrefsState(
        historyEnabled = historyEnabled,
        clipData = clipData,
        apiKey = apiKey,
        baseUrl = baseUrl,
        modelName = modelName,
        heightPortraitDp = getKeyboardHeightDp(Configuration.ORIENTATION_PORTRAIT),
        heightLandscapeDp = getKeyboardHeightDp(Configuration.ORIENTATION_LANDSCAPE)
    )

    /** Commit both stores on the IO dispatcher; the backup repository verifies and rolls back on failure. */
    internal fun restoreState(state: SecurePrefsState): Boolean {
        val secureWritten = prefs.edit()
            .putBoolean("history_enabled", state.historyEnabled)
            .putString("clip_data", state.clipData)
            .putString("api_key", state.apiKey)
            .putString("base_url", state.baseUrl)
            .putString("model_name", state.modelName)
            .commit()
        val heightsWritten = heights.edit()
            .putInt("h_port", state.heightPortraitDp.coerceIn(180, 420))
            .putInt("h_land", state.heightLandscapeDp.coerceIn(180, 420))
            .commit()
        return secureWritten && heightsWritten
    }
}

data class AppSettingsSnapshot(
    val themeMode: String,
    val haptics: Boolean,
    val showNumberRow: Boolean,
    val arabicNumerals: Boolean,
    val learningEnabled: Boolean,
    val suggestionsEnabled: Boolean,
    val aiToolsEnabled: Boolean,
    val clipboardQuickActionEnabled: Boolean,
    val autoProofreadEnabled: Boolean
)

/**
 * إعدادات عادية غير حساسة (الثيم، صف الأرقام، نسق الأرقام…).
 * مفصولة عن SecurePrefs لأنها لا تحتاج تشفيراً.
 */
class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences("smart_kb_settings", Context.MODE_PRIVATE)

    fun observe(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun stopObserving(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    /** "auto" | "dark" | "light" — الوثيقة §3.8 */
    var themeMode: String
        get() = prefs.getString("theme_mode", "auto") ?: "auto"
        set(value) = prefs.edit().putString("theme_mode", value).apply()

    /** إظهار صف الأرقام الثابت — الوثيقة §3.12 */
    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(value) = prefs.edit().putBoolean("haptics", value).apply()

    /** حركة اندفاع المفاتيح للخلف عند الضغط (تعمل افتراضيًا). */
    var keyPressAnimationEnabled: Boolean
        get() = prefs.getBoolean("key_press_animation", true)
        set(value) = prefs.edit().putBoolean("key_press_animation", value).apply()

    /** مدة رجوع الزر بعد الضغط بالملي ثانية (80–800). */
    var keyPressReleaseDurationMs: Int
        get() = prefs.getInt("key_press_release_ms", 240).coerceIn(80, 800)
        set(value) = prefs.edit().putInt("key_press_release_ms", value.coerceIn(80, 800)).apply()

    /** ترتيب إجراءات الشريط العلوي (8 خانات) — قابل للتبديل بالسحب من الأدوات. */
    var stripActionOrder: List<String>
        get() = prefs.getString("strip_order", DEFAULT_STRIP_ORDER)
            ?.split(",")?.filter { it.isNotBlank() } ?: DEFAULT_STRIP_ORDER.split(",")
        set(value) = prefs.edit().putString("strip_order", value.joinToString(",")).apply()

    /** ترتيب إجراءات قائمة أدوات الكيبورد (بقية الإجراءات بعد خانات الشريط). */
    var toolsActionOrder: List<String>
        get() = prefs.getString("tools_order", DEFAULT_TOOLS_ORDER)
            ?.split(",")?.filter { it.isNotBlank() } ?: DEFAULT_TOOLS_ORDER.split(",")
        set(value) = prefs.edit().putString("tools_order", value.joinToString(",")).apply()

    var showNumberRow: Boolean
        get() = prefs.getBoolean("show_number_row", true)
        set(value) = prefs.edit().putBoolean("show_number_row", value).apply()

    /** نسق الأرقام: "123" أو "١٢٣" — الوثيقة §3.12 */
    var arabicNumerals: Boolean
        get() = prefs.getBoolean("arabic_numerals", true)
        set(value) = prefs.edit().putBoolean("arabic_numerals", value).apply()

    /** Independent user controls; editor policy can still impose stricter limits. */
    var learningEnabled: Boolean
        get() = prefs.getBoolean("learning_enabled", true)
        set(value) = prefs.edit().putBoolean("learning_enabled", value).apply()

    var suggestionsEnabled: Boolean
        get() = prefs.getBoolean("suggestions_enabled", true)
        set(value) = prefs.edit().putBoolean("suggestions_enabled", value).apply()

    var aiToolsEnabled: Boolean
        get() = prefs.getBoolean("ai_tools_enabled", true)
        set(value) = prefs.edit().putBoolean("ai_tools_enabled", value).apply()

    var clipboardQuickActionEnabled: Boolean
        get() = prefs.getBoolean("clipboard_quick_action_enabled", true)
        set(value) = prefs.edit().putBoolean("clipboard_quick_action_enabled", value).apply()

    /** Automatic network proofreading is opt-in and off after a fresh install. */
    var autoProofreadEnabled: Boolean
        get() = prefs.getBoolean("auto_proofread", false)
        set(value) = prefs.edit().putBoolean("auto_proofread", value).apply()

    fun snapshot() = AppSettingsSnapshot(
        themeMode = themeMode,
        haptics = haptics,
        showNumberRow = showNumberRow,
        arabicNumerals = arabicNumerals,
        learningEnabled = learningEnabled,
        suggestionsEnabled = suggestionsEnabled,
        aiToolsEnabled = aiToolsEnabled,
        clipboardQuickActionEnabled = clipboardQuickActionEnabled,
        autoProofreadEnabled = autoProofreadEnabled
    )

    companion object {
        const val DEFAULT_STRIP_ORDER = "tools,emoji,voice,copy,language,paste,proof,ai"
        const val DEFAULT_TOOLS_ORDER =
            "settings,translate,select_all,cut,undo,redo,number_row,numerals,haptics," +
                "learning,suggestions,ai_enabled,clipboard_quick,auto_proofread"
    }

    /** A single synchronous commit gives restore one verifiable settings generation. */
    fun restore(snapshot: AppSettingsSnapshot): Boolean = prefs.edit()
        .putString("theme_mode", snapshot.themeMode)
        .putBoolean("haptics", snapshot.haptics)
        .putBoolean("show_number_row", snapshot.showNumberRow)
        .putBoolean("arabic_numerals", snapshot.arabicNumerals)
        .putBoolean("learning_enabled", snapshot.learningEnabled)
        .putBoolean("suggestions_enabled", snapshot.suggestionsEnabled)
        .putBoolean("ai_tools_enabled", snapshot.aiToolsEnabled)
        .putBoolean("clipboard_quick_action_enabled", snapshot.clipboardQuickActionEnabled)
        .putBoolean("auto_proofread", snapshot.autoProofreadEnabled)
        .commit()
}
