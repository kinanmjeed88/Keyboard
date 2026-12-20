package com.example.smartkeyboard.ui

import android.Manifest
import android.content.ComponentName
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.smartkeyboard.R
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.ime.SmartKeyboardService

/**
 * شاشة الإعدادات — النشاط الرئيسي في التطبيق (§1).
 *
 * موزّعة إلى أقسام مستقلة:
 *  - [SetupSection] و[SettingsComponents]
 *  - [AiConnectionSection] (BYOK + Android Keystore AES-256-GCM)
 *  - [DictionarySettingsSection] (القاموس والاستيراد)
 *  - [BackupSection] (النسخ الاحتياطي JSON)
 */
class SettingsActivity : ComponentActivity() {

    private lateinit var secure: SecurePrefs
    private lateinit var settings: AppSettings

    private val imeState = mutableStateOf(ImeSetupState(isEnabled = false, isDefault = false))
    private val micGranted = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        secure = SecurePrefs(this)
        settings = AppSettings(this)
        enableEdgeToEdge()

        val systemNight =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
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
        if (hasFocus) refreshSystemState()
    }

    private fun refreshSystemState() {
        imeState.value = readImeState()
        micGranted.value =
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
    }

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
                } catch (_: SecurityException) {
                    null
                }
            } else {
                null
            }
        return ImeSetupState(isEnabled = enabled, isDefault = isDefault)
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
    var showNumberRow by remember { mutableStateOf(settings.showNumberRow) }
    var arabicNumerals by remember { mutableStateOf(settings.arabicNumerals) }
    var learningEnabled by remember { mutableStateOf(settings.learningEnabled) }
    var suggestionsEnabled by remember { mutableStateOf(settings.suggestionsEnabled) }
    var aiToolsEnabled by remember { mutableStateOf(settings.aiToolsEnabled) }
    var aiStreamingEnabled by remember { mutableStateOf(settings.aiStreamingEnabled) }
    var clipboardQuickActionEnabled by remember { mutableStateOf(settings.clipboardQuickActionEnabled) }
    var autoProofreadEnabled by remember { mutableStateOf(settings.autoProofreadEnabled) }
    var allowSensitivePaste by remember { mutableStateOf(settings.allowSensitivePaste) }
    var keyPressAnimationEnabled by remember { mutableStateOf(settings.keyPressAnimationEnabled) }
    var keyPressReleaseMs by remember { mutableStateOf(settings.keyPressReleaseDurationMs.toFloat()) }
    var clipboardHistoryEnabled by remember { mutableStateOf(secure.historyEnabled) }
    var testText by remember { mutableStateOf("") }

    DisposableEffect(settings) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            showNumberRow = settings.showNumberRow
            arabicNumerals = settings.arabicNumerals
            learningEnabled = settings.learningEnabled
            suggestionsEnabled = settings.suggestionsEnabled
            aiToolsEnabled = settings.aiToolsEnabled
            aiStreamingEnabled = settings.aiStreamingEnabled
            clipboardQuickActionEnabled = settings.clipboardQuickActionEnabled
            autoProofreadEnabled = settings.autoProofreadEnabled
            allowSensitivePaste = settings.allowSensitivePaste
            keyPressAnimationEnabled = settings.keyPressAnimationEnabled
            keyPressReleaseMs = settings.keyPressReleaseDurationMs.toFloat()
        }
        settings.observe(listener)
        onDispose { settings.stopObserving(listener) }
    }

    val orientation = LocalConfiguration.current.orientation
    var heightDp by remember(orientation) {
        mutableStateOf(secure.getKeyboardHeightDp(orientation).toFloat())
    }
    DisposableEffect(orientation, secure) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "h_land" || key == "h_port") {
                heightDp = secure.getKeyboardHeightDp(orientation).toFloat()
            }
        }
        secure.observeHeight(listener)
        onDispose { secure.stopObservingHeight(listener) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("إعدادات الكيبورد الذكي", fontWeight = FontWeight.SemiBold) },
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
            SetupSection(imeState = imeState, testText = testText, onTestTextChange = { testText = it })

            AiConnectionSection(secure = secure)

            SectionCard(title = "المظهر ولوحة المفاتيح") {
                Text(
                    "وضع الألوان",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val themeOptions = listOf("auto" to "تلقائي", "light" to "فاتح", "dark" to "داكن")
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    themeOptions.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = themeOptions.size),
                            label = { Text(label, fontSize = 13.sp, maxLines = 1) }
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
                    onValueChangeFinished = { secure.setKeyboardHeightDp(orientation, heightDp.toInt()) },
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
                    onValueChangeFinished = { settings.keyPressReleaseDurationMs = keyPressReleaseMs.toInt() },
                    enabled = keyPressAnimationEnabled,
                    valueRange = 80f..800f,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            DictionarySettingsSection(
                learningEnabled = learningEnabled,
                onLearningChange = {
                    learningEnabled = it
                    settings.learningEnabled = it
                },
                suggestionsEnabled = suggestionsEnabled,
                onSuggestionsChange = {
                    suggestionsEnabled = it
                    settings.suggestionsEnabled = it
                }
            )

            BackupSection(onRestored = onBackupRestored)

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
                    label = "البث المتدرج لنتائج الذكاء الاصطناعي (Streaming)",
                    checked = aiStreamingEnabled,
                    onCheckedChange = {
                        aiStreamingEnabled = it
                        settings.aiStreamingEnabled = it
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
                    label = "حفظ سجل الحافظة مشفّرًا (مع حذف تلقائي بعد 24 ساعة لغير المثبّت)",
                    checked = clipboardHistoryEnabled,
                    onCheckedChange = {
                        clipboardHistoryEnabled = it
                        secure.historyEnabled = it
                    }
                )
                SettingsSwitchRow(
                    label = "اقتراح التدقيق بعد علامات الترقيم (تأكيد بضغطة واحدة)",
                    checked = autoProofreadEnabled,
                    onCheckedChange = {
                        autoProofreadEnabled = it
                        settings.autoProofreadEnabled = it
                    }
                )
                SettingsSwitchRow(
                    label = "السماح بلصق النظام في الحقول الحساسة",
                    checked = allowSensitivePaste,
                    onCheckedChange = {
                        allowSensitivePaste = it
                        settings.allowSensitivePaste = it
                    }
                )
                Text(
                    "لا يُرسَل أي نص إلى خادم AI دون ضغط صريح منك؛ حتى خيار «اقتراح التدقيق» " +
                        "يعرض زر تأكيد في الشريط فقط ولا يرسل تلقائيًا. سجل الحافظة معطّل افتراضيًا " +
                        "وتُحذف العناصر غير المثبّتة تلقائيًا بعد 24 ساعة. تُعزل كلمات المرور " +
                        "والحقول المالية/التحقق (OTP, CVV, IBAN) عن التعلم والاقتراحات والحافظة والذكاء الاصطناعي.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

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
