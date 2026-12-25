package com.example.smartkeyboard.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * تخزين آمن لمفاتيح API وإعدادات الكيبورد الحساسة.
 * — يعتمد مباشرة على Android Keystore بـ AES-256-GCM عبر [KeystoreVault]
 *   بدلاً من مكتبة `security-crypto` المتقادمة (alpha).
 * — يفشل بشكل مغلق عند تعذر التشفير أو فك التشفير ولا يعود إلى نص عادي أبداً.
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

    // Fresh store name avoids colliding with legacy EncryptedSharedPreferences entries.
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(SECURE_STORE_NAME, Context.MODE_PRIVATE)

    // Non-secret UI values share one observable store across activity and IME instances.
    private val heights: SharedPreferences =
        context.applicationContext.getSharedPreferences(HEIGHTS_STORE_NAME, Context.MODE_PRIVATE)

    /** Persistent encrypted clipboard history is opt-in (off by default). */
    var historyEnabled: Boolean
        get() = prefs.getBoolean(KEY_HISTORY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_HISTORY_ENABLED, value).apply()

    val clipData: String
        get() = readEncrypted(KEY_CLIP_DATA, "[]")

    /**
     * SHA-256 fingerprint (hex) of the last primary clip stored into history.
     * Persisted so a deleted clip is not resurrected by a capture poll after
     * the IME process restarts. This is a hash, never the clip text itself.
     */
    var clipFingerprintHash: String
        get() = readEncrypted(KEY_CLIP_FP_HASH, "")
        set(value) {
            val editor = prefs.edit()
            if (putEncrypted(editor, KEY_CLIP_FP_HASH, value)) {
                editor.commit()
            }
        }

    suspend fun readClipData(): String = withContext(Dispatchers.IO) {
        ClipboardStorage.mutex.withLock { clipData }
    }

    /** Returns false without publishing a successful write when encryption or commit fails. */
    suspend fun writeClipData(value: String): Boolean = withContext(Dispatchers.IO) {
        ClipboardStorage.mutex.withLock {
            val editor = prefs.edit()
            if (!putEncrypted(editor, KEY_CLIP_DATA, value)) return@withLock false
            editor.commit()
        }
    }

    /** Stores encrypted API credentials; returns false if encryption or commit fails. */
    fun saveConnection(key: String, url: String, model: String): Boolean {
        val editor = prefs.edit()
        if (!putEncrypted(editor, KEY_API_KEY, key)) return false
        if (!putEncrypted(editor, KEY_BASE_URL, url)) return false
        if (!putEncrypted(editor, KEY_MODEL_NAME, model)) return false
        return editor.commit()
    }

    val apiKey: String
        get() = readEncrypted(KEY_API_KEY, "")

    val baseUrl: String
        get() = readEncrypted(KEY_BASE_URL, DEFAULT_BASE_URL).ifBlank { DEFAULT_BASE_URL }

    val modelName: String
        get() = readEncrypted(KEY_MODEL_NAME, DEFAULT_MODEL_NAME).ifBlank { DEFAULT_MODEL_NAME }

    fun getKeyboardHeightDp(orientation: Int): Int {
        val key = if (orientation == Configuration.ORIENTATION_LANDSCAPE) "h_land" else "h_port"
        val defaultHeight = if (orientation == Configuration.ORIENTATION_LANDSCAPE) 210 else 280
        return heights.getInt(key, defaultHeight).coerceIn(180, 420)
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
        prefs.edit().remove(KEY_API_KEY).apply()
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
        val secureEditor = prefs.edit().putBoolean(KEY_HISTORY_ENABLED, state.historyEnabled)
        if (!putEncrypted(secureEditor, KEY_CLIP_DATA, state.clipData)) return false
        if (!putEncrypted(secureEditor, KEY_API_KEY, state.apiKey)) return false
        if (!putEncrypted(secureEditor, KEY_BASE_URL, state.baseUrl)) return false
        if (!putEncrypted(secureEditor, KEY_MODEL_NAME, state.modelName)) return false
        val secureWritten = secureEditor.commit()
        val heightsWritten = heights.edit()
            .putInt("h_port", state.heightPortraitDp.coerceIn(180, 420))
            .putInt("h_land", state.heightLandscapeDp.coerceIn(180, 420))
            .commit()
        return secureWritten && heightsWritten
    }

    private fun readEncrypted(key: String, defaultValue: String): String {
        val blob = prefs.getString(key, null) ?: return defaultValue
        return KeystoreVault.decrypt(blob) ?: defaultValue
    }

    private fun putEncrypted(
        editor: SharedPreferences.Editor,
        key: String,
        plainValue: String
    ): Boolean {
        if (plainValue.isEmpty()) {
            editor.remove(key)
            return true
        }
        val encrypted = KeystoreVault.encrypt(plainValue) ?: return false
        editor.putString(key, encrypted)
        return true
    }

    companion object {
        const val SECURE_STORE_NAME = "smart_kb_secure_store"
        const val HEIGHTS_STORE_NAME = "keyboard_heights"
        private const val KEY_HISTORY_ENABLED = "history_enabled"
        private const val KEY_CLIP_DATA = "clip_data"
        private const val KEY_CLIP_FP_HASH = "clip_fp_hash"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL_NAME = "model_name"
        private const val DEFAULT_BASE_URL = "https://api.openai.com/v1"
        private const val DEFAULT_MODEL_NAME = "gpt-4o-mini"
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

    private val prefs =
        context.applicationContext.getSharedPreferences("smart_kb_settings", Context.MODE_PRIVATE)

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

    /**
     * Opt-in prompt after sentence punctuation. When enabled, the IME surfaces
     * a one-tap confirmation chip instead of sending text silently.
     */
    var autoProofreadEnabled: Boolean
        get() = prefs.getBoolean("auto_proofread", false)
        set(value) = prefs.edit().putBoolean("auto_proofread", value).apply()

    /** Optional SSE streaming for AI responses (falls back cleanly to JSON). */
    var aiStreamingEnabled: Boolean
        get() = prefs.getBoolean("ai_streaming_enabled", false)
        set(value) = prefs.edit().putBoolean("ai_streaming_enabled", value).apply()

    /** Explicit policy switch for delegating system paste into sensitive fields. */
    var allowSensitivePaste: Boolean
        get() = prefs.getBoolean("allow_sensitive_paste", false)
        set(value) = prefs.edit().putBoolean("allow_sensitive_paste", value).apply()

    /** Last selected translation target language codes (most recent first). */
    var recentTranslateLanguages: List<String>
        get() = prefs.getString("recent_translate_langs", "")
            ?.split(",")?.filter { it.isNotBlank() }.orEmpty()
        set(value) = prefs.edit().putString("recent_translate_langs", value.joinToString(",")).apply()

    /** Selected source language label for translation ("كشف تلقائي" by default). */
    var translateSourceLanguage: String
        get() = prefs.getString("translate_source_lang", DEFAULT_TRANSLATE_SOURCE)
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_TRANSLATE_SOURCE
        set(value) = prefs.edit().putString("translate_source_lang", value).apply()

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
        const val DEFAULT_TRANSLATE_SOURCE = "كشف تلقائي"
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
