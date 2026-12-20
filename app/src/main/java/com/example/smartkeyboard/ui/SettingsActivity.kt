package com.example.smartkeyboard.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.smartkeyboard.R
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.dictionary.LocalPredictor
import com.example.smartkeyboard.dictionary.DictionaryFileException
import com.example.smartkeyboard.dictionary.DictionaryFileImporter
import com.example.smartkeyboard.ime.SmartKeyboardService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.example.smartkeyboard.ai.AiProvider
import com.example.smartkeyboard.ai.ChatEndpoint

/**
 * حالة تفعيل الكيبورد في إعدادات النظام — تُحدَّث مع كل عودة للمقدمة.
 * [isDefault]: null = الحالة غير متاحة على هذا الجهاز
 * (Android 14+ يحمي `default_input_method` لتطبيقات targetSdk ≥34 بلا بديل عام).
 */
private data class ImeSetupState(val isEnabled: Boolean, val isDefault: Boolean?)

/**
 * شاشة الإعدادات — النشاط الرئيسي في التطبيق (§1).
 *
 * تشمل ثلاثة مستويات:
 * 1) مسار التفعيل: الحالة الحية للكيبورد في النظام + أزرار التفعيل واختيار
 *    لوحة المفاتيح الافتراضية (المشكلة: عدم ظهور خيار الاختيار سابقاً).
 * 2) إعدادات BYOK والمظهر والقاموس والصلاحيات (§3/§5).
 * 3) تصميم Material 3 بتباين متحقق منه (WCAG AA) مع حواف آمنة للحالة والتنقل.
 */
class SettingsActivity : ComponentActivity() {

    private lateinit var secure: SecurePrefs
    private lateinit var settings: AppSettings

    // حالة مقروءة من Settings.Secure — تُحدَّث عند onResume وعند عودة
    // التركيز (مثلاً بعد إغلاق قائمة تبديل لوحة المفاتيح).
    private val imeState = mutableStateOf(ImeSetupState(isEnabled = false, isDefault = false))
    private val micGranted = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        secure = SecurePrefs(this)
        settings = AppSettings(this)
        enableEdgeToEdge()

        // خلفية النافذة قبل أول إطار من Compose: توحيد اللون حين يفرض
        // الثيم وضع النظام المعاكس (داكن مفروض على نظام فاتح أو العكس).
        val systemNight =
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        val uiDark = when (settings.themeMode) {
            "dark" -> true
            "light" -> false
            else -> systemNight
        }
        if (uiDark != systemNight) {
            window.setBackgroundDrawableResource(
                if (uiDark) R.color.window_bg_dark else R.color.window_bg_light
            )
        }

        val micPermission = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            micGranted.value = granted
            Toast.makeText(
                this,
                if (granted) "تم منح إذن الميكروفون." else "تم رفض إذن الميكروفون.",
                Toast.LENGTH_SHORT
            ).show()
        }

        refreshSystemState()

        setContent {
            // حالة الثيم مرفوعة هنا كي يُعاد حساب لون الـ Scheme مباشرةً
            // عند التغيير — بلا إعادة إنشاء النشاط (تبقى موضعية التمرير محفوظة).
            var themeMode by remember { mutableStateOf(settings.themeMode) }
            val darkMode = when (themeMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            MaterialTheme(
                colorScheme = if (darkMode) AppDarkColorScheme else AppLightColorScheme
            ) {
                SettingsScreen(
                    secure = secure,
                    settings = settings,
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        settings.themeMode = mode
                        themeMode = mode
                    },
                    imeState = imeState.value,
                    micGranted = micGranted.value,
                    onRequestMic = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                    onBackupRestored = { recreate() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSystemState()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // عودة التركيز بعد نوافذ النظام (قائمة تبديل الكيبورد مثلاً)
        if (hasFocus) refreshSystemState()
    }

    private fun refreshSystemState() {
        imeState.value = readImeState()
        micGranted.value =
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
    }

    /**
     * يقرأ تفعيل الكيبورد وحالته الافتراضية.
     *
     * — التفعيل عبر InputMethodManager.getEnabledInputMethodList(): البديل
     *   الرسمي الوارد في وثائق Google لمفتاح ENABLED_INPUT_METHODS المحظور
     *   على التطبيقات ذات targetSdk ≥ 34 (وهو سبب تعطل سابق عند الفتح).
     * — الافتراضي: DEFAULT_INPUT_METHOD محمي أيضاً على Android 14+ ولا
     *   توجد واجهة عامة بديلة — نُعيد null فتعرض الواجهة حالة محايدة
     *   بدل ادعاء خاطئ.
     */
    private fun readImeState(): ImeSetupState {
        val service = ComponentName(this, SmartKeyboardService::class.java)
        val imm = getSystemService(InputMethodManager::class.java)
        val enabled = imm?.enabledInputMethodList?.any { it.component == service } == true

        val isDefault: Boolean? =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    Settings.Secure.getString(
                        contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
                    )?.let { ComponentName.unflattenFromString(it) == service }
                } catch (e: SecurityException) {
                    null // بعض الأجهزة تفرض الحماية مبكراً
                }
            } else {
                null // Android 14+ — محمي لتطبيقات targetSdk ≥ 34
            }
        return ImeSetupState(isEnabled = enabled, isDefault = isDefault)
    }
}

/** يفتح صفحة تفعيل لوحات المفاتيح في إعدادات النظام (بديل آمن عند غياب الصفحة). */
private fun openImeSettings(context: Context) {
    val primary = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
    val fallback = Intent(Settings.ACTION_SETTINGS)
    try {
        context.startActivity(primary)
    } catch (e: ActivityNotFoundException) {
        try {
            context.startActivity(fallback)
        } catch (e2: ActivityNotFoundException) {
            Toast.makeText(
                context, "تعذّر فتح إعدادات النظام.", Toast.LENGTH_SHORT
            ).show()
        }
    }
}

/** يعرض قائمة تبديل لوحة المفاتيح النظامية لاختيار الكيبورد كافتراضي. */
private fun showImePicker(context: Context) {
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_INPUT_METHODS)) {
        openImeSettings(context)
        return
    }
    val imm = context.getSystemService(InputMethodManager::class.java)
    try {
        imm?.showInputMethodPicker()
            ?: openImeSettings(context)
    } catch (e: Exception) {
        // بعض الأجهزة تمنع النافذة — الانتقال لصفحة التفعيل بديلاً مشروعاً
        openImeSettings(context)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    secure: SecurePrefs,
    settings: AppSettings,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    imeState: ImeSetupState,
    micGranted: Boolean,
    onRequestMic: () -> Unit,
    onBackupRestored: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val predictor = remember { LocalPredictor(context) }

    var apiKey by remember { mutableStateOf(secure.apiKey) }
    var baseUrl by remember { mutableStateOf(secure.baseUrl) }
    var modelName by remember { mutableStateOf(secure.modelName) }
    var hasSavedKey by remember { mutableStateOf(secure.apiKey.isNotEmpty()) }
    var models by remember(apiKey, baseUrl) { mutableStateOf(emptyList<String>()) }
    var loadingModels by remember { mutableStateOf(false) }
    var connectionError by remember(apiKey, baseUrl, modelName) { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val provider = remember(secure) { AiProvider(secure) }
    var keySaved by remember { mutableStateOf(false) }

    var showNumberRow by remember { mutableStateOf(settings.showNumberRow) }
    var arabicNumerals by remember { mutableStateOf(settings.arabicNumerals) }
    var learningEnabled by remember { mutableStateOf(settings.learningEnabled) }
    var suggestionsEnabled by remember { mutableStateOf(settings.suggestionsEnabled) }
    var aiToolsEnabled by remember { mutableStateOf(settings.aiToolsEnabled) }
    var clipboardQuickActionEnabled by remember { mutableStateOf(settings.clipboardQuickActionEnabled) }
    var autoProofreadEnabled by remember { mutableStateOf(settings.autoProofreadEnabled) }
    var keyPressAnimationEnabled by remember { mutableStateOf(settings.keyPressAnimationEnabled) }
    var keyPressReleaseMs by remember { mutableStateOf(settings.keyPressReleaseDurationMs.toFloat()) }
    var clipboardHistoryEnabled by remember { mutableStateOf(secure.historyEnabled) }
    androidx.compose.runtime.DisposableEffect(settings) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            showNumberRow = settings.showNumberRow
            arabicNumerals = settings.arabicNumerals
            learningEnabled = settings.learningEnabled
            suggestionsEnabled = settings.suggestionsEnabled
            aiToolsEnabled = settings.aiToolsEnabled
            clipboardQuickActionEnabled = settings.clipboardQuickActionEnabled
            autoProofreadEnabled = settings.autoProofreadEnabled
            keyPressAnimationEnabled = settings.keyPressAnimationEnabled
            keyPressReleaseMs = settings.keyPressReleaseDurationMs.toFloat()
        }
        settings.observe(listener)
        onDispose { settings.stopObserving(listener) }
    }
    val orientation = androidx.compose.ui.platform.LocalConfiguration.current.orientation
    var heightDp by remember(orientation) {
        mutableStateOf(secure.getKeyboardHeightDp(orientation).toFloat())
    }
    androidx.compose.runtime.DisposableEffect(orientation, secure) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "h_land" || key == "h_port") {
                heightDp = secure.getKeyboardHeightDp(orientation).toFloat()
            }
        }
        secure.observeHeight(listener)
        onDispose { secure.stopObservingHeight(listener) }
    }
    var wordCount by remember { mutableStateOf<Int?>(null) }
    var testText by remember { mutableStateOf("") }
    var dictionaryImportBusy by remember { mutableStateOf(false) }
    var dictionaryImportMessage by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val dictionaryImporter = remember(context) { DictionaryFileImporter(context) }
    val dictionaryImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                dictionaryImportBusy = true
                dictionaryImportMessage = null
                try {
                    val result = dictionaryImporter.import(uri)
                    var refreshFailed = false
                    try {
                        predictor.reload()
                        wordCount = predictor.wordCount()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        refreshFailed = true
                    }
                    dictionaryImportMessage = if (refreshFailed) {
                        "تم حفظ الكلمات، لكن تعذر تحديث العرض الحالي؛ أعد فتح الإعدادات." to false
                    } else {
                        "تمت الإضافة الذرية: ${result.added} جديدة، ${result.existing} مدمجة، " +
                            "و${result.duplicateLines} سطر مكرر. الكلمات صارت متاحة للاقتراحات." to true
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    val message = when ((error as? DictionaryFileException)?.reason) {
                        DictionaryFileException.Reason.INVALID_FORMAT ->
                            "الملف يجب أن يكون UTF-8 صالحًا وبكلمة واحدة في كل سطر."
                        DictionaryFileException.Reason.FILE_TOO_LARGE ->
                            "الملف يتجاوز حدود الحجم أو عدد الأسطر أو الكلمات المسموحة."
                        DictionaryFileException.Reason.EMPTY ->
                            "الملف لا يحتوي كلمات صالحة."
                        DictionaryFileException.Reason.IO_ERROR ->
                            "تعذر قراءة الملف المحدد."
                        DictionaryFileException.Reason.IMPORT_FAILED ->
                            "فشلت الإضافة وتحققها؛ لم تُطبق أي تغييرات."
                        null -> "تعذر استيراد القاموس."
                    }
                    dictionaryImportMessage = message to false
                } finally {
                    dictionaryImportBusy = false
                }
            }
        }
    }

    // تحميل عدّ الكلمات تلقائياً عند فتح الشاشة
    LaunchedEffect(Unit) { wordCount = predictor.wordCount() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "إعدادات الكيبورد الذكي",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ————————————— 1) مسار تفعيل الكيبورد —————————————
            SetupSection(imeState = imeState, testText = testText, onTestTextChange = { testText = it })

            // ————————————— 2) BYOK (§5) —————————————
            SectionCard(title = "مفتاح الذكاء الاصطناعي (BYOK)") {
                Text(
                    "يُخزَّن المفتاح محلياً بشكل مشفر عبر Android Keystore، " +
                        "ولا يُرسَل أي نص إلى الإنترنت إلا بعد ضغطك الصريح على إجراء.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    enabled = !testing && !loadingModels,
                    value = apiKey,
                    onValueChange = { value ->
                        apiKey = value
                        keySaved = false
                        val detected = ChatEndpoint.detectBaseUrl(value).orEmpty()
                        if (detected != baseUrl) modelName = ""
                        baseUrl = detected
                    },
                    label = { Text("مفتاح API") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password
                    ),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    enabled = !testing && !loadingModels,
                    value = baseUrl,
                    onValueChange = { baseUrl = it; keySaved = false; modelName = "" },
                    label = { Text("عنوان الخادم (HTTPS)") },
                    supportingText = {
                        Text(when {
                            baseUrl.isBlank() -> "أدخل عنوان الخادم يدوياً إذا لم يُكتشف من المفتاح."
                            baseUrl == ChatEndpoint.detectBaseUrl(apiKey) -> "تعرّفنا على الخادم من بادئة المفتاح. راجع العنوان قبل الاتصال."
                            else -> "تحقق من أن هذا الخادم تابع لمزوّد مفتاحك."
                        })
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    enabled = !testing && !loadingModels,
                    value = modelName,
                    onValueChange = { modelName = it; keySaved = false },
                    label = { Text("اسم النموذج") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                connectionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedButton(enabled = !testing && !loadingModels && apiKey.isNotBlank() && baseUrl.isNotBlank(), onClick = {
                    connectionError = null
                    loadingModels = true
                    scope.launch {
                        try {
                            provider.listModels(apiKey, baseUrl)
                                .onSuccess { models = it }
                                .onFailure { connectionError = it.message }
                        } finally {
                            loadingModels = false
                        }
                    }
                }) { Text(if (loadingModels) "جارٍ تحميل النماذج…" else "عرض نماذج الخادم") }
                if (models.isNotEmpty()) {
                    var query by remember { mutableStateOf("") }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { models = emptyList() },
                        title = { Text("اختر نموذجاً يدعم المحادثة") },
                        text = {
                            Column {
                                OutlinedTextField(value = query, onValueChange = { query = it },
                                    label = { Text("بحث بالاسم") }, singleLine = true)
                                val matches = models.filter { it.contains(query.trim(), ignoreCase = true) }
                                if (matches.isEmpty()) Text("لا توجد نتائج")
                                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                                    items(matches, key = { it }) { id ->
                                        TextButton(onClick = {
                                            modelName = id
                                            keySaved = false
                                            models = emptyList()
                                        }) { Text(id) }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { models = emptyList() }) { Text("إغلاق") } }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = !testing && !loadingModels, onClick = {
                        val key = ChatEndpoint.token(apiKey)
                        val url = baseUrl.trim().trimEnd('/')
                        val model = ChatEndpoint.model(modelName)
                        connectionError = null
                        testing = true
                        keySaved = false
                        scope.launch {
                            try {
                                provider.testConnection(key, url, model).onSuccess {
                                    secure.saveConnection(key, url, model)
                                    hasSavedKey = true
                                    modelName = model
                                    keySaved = true
                                }.onFailure {
                                    connectionError = it.message
                                }
                            } finally {
                                testing = false
                            }
                        }
                    }) { Text(if (testing) "جارٍ الاختبار…" else "اختبار وحفظ") }
                    if (apiKey.isBlank() && hasSavedKey) {
                        androidx.compose.material3.TextButton(enabled = !testing && !loadingModels, onClick = {
                            secure.removeKey()
                            hasSavedKey = false
                            Toast.makeText(context, "تم حذف المفتاح", Toast.LENGTH_SHORT).show()
                        }) { Text("حذف المفتاح") }
                    }
                    if (keySaved) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "✓ نجح الاتصال وتم الحفظ",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // ————————————— 3) المظهر وسلوك الكيبورد —————————————
            SectionCard(title = "المظهر ولوحة المفاتيح") {
                Text(
                    "وضع الألوان",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val themeOptions = listOf(
                    "auto" to "تلقائي",
                    "light" to "فاتح",
                    "dark" to "داكن"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    themeOptions.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index, count = themeOptions.size
                            ),
                            label = {
                                Text(label, fontSize = 13.sp, maxLines = 1)
                            }
                        )
                    }
                }

                SettingsSwitchRow(
                    label = "إظهار صف الأرقام الثابت",
                    checked = showNumberRow,
                    onCheckedChange = {
                        showNumberRow = it
                        settings.showNumberRow = it
                    }
                )
                SettingsSwitchRow(
                    label = "أرقام عربية (١٢٣) بدل (123)",
                    checked = arabicNumerals,
                    onCheckedChange = {
                        arabicNumerals = it
                        settings.arabicNumerals = it
                    }
                )

                Text(
                    "ارتفاع الكيبورد الكلي من شريط الأيقونات: ${heightDp.toInt()}dp (180–420)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Slider(
                    value = heightDp,
                    onValueChange = { heightDp = it },
                    onValueChangeFinished = {
                        secure.setKeyboardHeightDp(
                            orientation,
                            heightDp.toInt()
                        )
                    },
                    valueRange = 180f..420f,
                    modifier = Modifier.fillMaxWidth()
                )
                SettingsSwitchRow(
                    label = "تأثير ضغط المفاتيح (اندفاع للخلف)",
                    checked = keyPressAnimationEnabled,
                    onCheckedChange = {
                        keyPressAnimationEnabled = it
                        settings.keyPressAnimationEnabled = it
                    }
                )
                Text(
                    "سرعة رجوع الزر بعد الضغط: ${keyPressReleaseMs.toInt()}ms",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Slider(
                    value = keyPressReleaseMs,
                    onValueChange = { keyPressReleaseMs = it },
                    onValueChangeFinished = {
                        settings.keyPressReleaseDurationMs = keyPressReleaseMs.toInt()
                    },
                    enabled = keyPressAnimationEnabled,
                    valueRange = 80f..800f,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // ————————————— 4) القاموس المحلي (§3.5) —————————————
            SectionCard(title = "القاموس المحلي والتنبؤ") {
                Text(
                    when (wordCount) {
                        null -> "جارٍ حساب الكلمات…"
                        0 -> "القاموس فارغ — ستُضاف الكلمات تلقائياً أثناء الكتابة."
                        else -> "عدد الكلمات في القاموس: $wordCount"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch { wordCount = predictor.wordCount() }
                    }) { Text("تحديث العدّاد") }
                    OutlinedButton(onClick = {
                        scope.launch {
                            predictor.clearDictionary()
                            wordCount = 0
                            Toast.makeText(
                                context, "تم حذف القاموس الشخصي.", Toast.LENGTH_SHORT
                            ).show()
                        }
                    }) { Text("حذف القاموس") }
                }
                OutlinedButton(
                    enabled = !dictionaryImportBusy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        dictionaryImportMessage = null
                        dictionaryImportLauncher.launch(arrayOf("*/*"))
                    }
                ) { Text("استيراد قاموس من ملف تختاره…") }
                Text(
                    "UTF-8، كلمة واحدة في كل سطر؛ تُتجاهل الأسطر الفارغة وتُدمج المكررات. " +
                        "الدمج ذري ولا يحذف القاموس الحالي أو يغير تكرار الكلمات الموجودة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (dictionaryImportBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                dictionaryImportMessage?.let { (message, succeeded) ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (succeeded) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
                SettingsSwitchRow(
                    label = "التعلم من الكلمات المكتملة",
                    checked = learningEnabled,
                    onCheckedChange = {
                        learningEnabled = it
                        settings.learningEnabled = it
                    }
                )
                SettingsSwitchRow(
                    label = "إظهار الاقتراحات المحلية",
                    checked = suggestionsEnabled,
                    onCheckedChange = {
                        suggestionsEnabled = it
                        settings.suggestionsEnabled = it
                    }
                )
                Text(
                    "الكلمات المتعلَّمة محلياً لا تغادر جهازك. إيقاف التعلم لا يوقف الكتابة أو الحذف.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ————————————— النسخ الاحتياطي الصريح إلى ملف —————————————
            BackupSection(onRestored = onBackupRestored)

            // ————————————— 5) الصلاحيات (§3.11) —————————————
            SectionCard(title = "الصلاحيات") {
                StatusRow(
                    state = micGranted,
                    okText = "إذن الميكروفون: ممنوح",
                    badText = "إذن الميكروفون: مطلوب للكتابة بالصوت"
                )
                if (!micGranted) {
                    Button(onClick = onRequestMic) { Text("منح إذن الميكروفون") }
                }
            }

            // ————————————— 6) الخصوصية —————————————
            SectionCard(title = "الخصوصية والأمان") {
                SettingsSwitchRow(
                    label = "أدوات الذكاء الاصطناعي للكتابة",
                    checked = aiToolsEnabled,
                    onCheckedChange = {
                        aiToolsEnabled = it
                        settings.aiToolsEnabled = it
                    }
                )
                SettingsSwitchRow(
                    label = "شريحة اللصق السريع من الحافظة",
                    checked = clipboardQuickActionEnabled,
                    onCheckedChange = {
                        clipboardQuickActionEnabled = it
                        settings.clipboardQuickActionEnabled = it
                    }
                )
                SettingsSwitchRow(
                    label = "حفظ سجل الحافظة مشفّرًا على الجهاز",
                    checked = clipboardHistoryEnabled,
                    onCheckedChange = {
                        clipboardHistoryEnabled = it
                        secure.historyEnabled = it
                    }
                )
                SettingsSwitchRow(
                    label = "التدقيق التلقائي عند علامات الترقيم",
                    checked = autoProofreadEnabled,
                    onCheckedChange = {
                        autoProofreadEnabled = it
                        settings.autoProofreadEnabled = it
                    }
                )
                Text(
                    "التدقيق التلقائي Off افتراضيًا. عند تفعيله صراحةً، قد تُرسَل الجملة الحالية إلى خادم AI " +
                        "بعد علامة ترقيم مهلة قصيرة، ولا يعمل في الحقول الحساسة أو الرافضة للاقتراحات والتعلم. " +
                        "بقية أدوات AI يدوية، ولا تُرسَل النصوص أو الحافظة إلا بإجراء مباشر منك. " +
                        "ولا تُسجَّل المفاتيح أو النصوص في سجلات النظام.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ————————————— 7) حقوق المطور —————————————
            SectionCard(title = "البيانات الشخصية للمطور") {
                val uriHandler = LocalUriHandler.current
                Text(
                    "من يقف خلف التطبيق، وكيف تصل إليه.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "كنان الصائغ",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "Kinan Al-Sayegh",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "للتواصل لتقديم أي ملاحظة:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Telegram",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable {
                        uriHandler.openUri("https://t.me/kinanmjeed")
                    }
                )
            }
        }
    }
}

/** بطاقة قسم موحّدة: سطح محايد + عنوان واضح + تباعد داخلي منتظم. */
@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

/** قسم التفعيل: الحالة الحية + زرا التفعيل والاختيار + حقل تجربة فوري. */
@Composable
private fun SetupSection(
    imeState: ImeSetupState,
    testText: String,
    onTestTextChange: (String) -> Unit
) {
    val context = LocalContext.current
    SectionCard(title = "إعداد الكيبورد") {
        StatusRow(
            state = imeState.isEnabled,
            okText = "الكيبورد مفعّل في النظام",
            badText = "الكيبورد غير مفعّل بعد"
        )
        StatusRow(
            state = imeState.isDefault,
            okText = "الكيبورد هو لوحة المفاتيح الافتراضية",
            badText = "الكيبورد ليس الافتراضي حالياً",
            infoText = "الافتراضي يُضبط من قائمة النظام بعد اختيارك"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { openImeSettings(context) },
                modifier = Modifier.weight(1f)
            ) {
                Text("تفعيل الكيبورد", maxLines = 1, fontSize = 14.sp)
            }
            OutlinedButton(
                onClick = { showImePicker(context) },
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    "اختيار كلوحة افتراضية",
                    maxLines = 1,
                    fontSize = 13.sp
                )
            }
        }

        Text(
            when {
                !imeState.isEnabled ->
                    "اضغط «تفعيل الكيبورد» ثم فعّل «الكيبورد الذكي» من قائمة النظام، " +
                        "وسيعود لك هنا تحديث الحالة تلقائياً."
                imeState.isDefault == true ->
                    "كل شيء جاهز — اكتب في أي تطبيق لتجربة الكيبورد."
                else ->
                    "ممتاز — الآن اضغط «اختيار كلوحة افتراضية» واختر «الكيبورد الذكي»."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = testText,
            onValueChange = onTestTextChange,
            label = { Text("جرّب الكتابة هنا") },
            placeholder = { Text("اكتب أي شيء للتأكد من عمل الكيبورد") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** صف حالة ثلاثي: ✓ نجاح / ✗ خطأ / • محايد عندما تكون الحالة غير متاحة. */
@Composable
private fun StatusRow(state: Boolean?, okText: String, badText: String, infoText: String? = null) {
    val icon: String
    val color: Color
    val text: String
    when (state) {
        true -> {
            icon = "✓"
            color = MaterialTheme.colorScheme.primary
            text = okText
        }
        false -> {
            icon = "✗"
            color = MaterialTheme.colorScheme.error
            text = badText
        }
        null -> {
            icon = "•"
            color = MaterialTheme.colorScheme.onSurfaceVariant
            text = infoText ?: badText
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(icon, color = color, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/** صف مفتاح إظهار/إخفاء بتباعد منتظم. */
@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
