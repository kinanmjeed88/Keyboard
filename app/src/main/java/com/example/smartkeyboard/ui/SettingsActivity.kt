package com.example.smartkeyboard.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.dictionary.LocalPredictor
import kotlinx.coroutines.launch

/**
 * شاشة الإعدادات بـ Jetpack Compose (القرار المعتمد §1):
 * — BYOK: مفتاح API مشفر + عنوان الخادم + اسم النموذج (§5).
 * — الارتفاع، الثيم، صف الأرقام ونسقه (§3.7/3.8/3.12).
 * — إدارة القاموس وحذفه (§3.5).
 * — حالة إذن الميكروفون (§3.11).
 */
class SettingsActivity : ComponentActivity() {

    private lateinit var secure: SecurePrefs
    private lateinit var settings: AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        secure = SecurePrefs(this)
        settings = AppSettings(this)

        val micPermission = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            Toast.makeText(
                this,
                if (granted) "تم منح إذن الميكروفون." else "تم رفض إذن الميكروفون.",
                Toast.LENGTH_SHORT
            ).show()
        }

        setContent {
            val darkMode = when (settings.themeMode) {
                "dark" -> true
                "light" -> false
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            MaterialTheme(
                colorScheme = if (darkMode) darkColorScheme() else lightColorScheme()
            ) {
                SettingsScreen(
                    secure = secure,
                    settings = settings,
                    onRequestMic = {
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onThemeChanged = { recreate() }
                )
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    secure: SecurePrefs,
    settings: AppSettings,
    onRequestMic: () -> Unit,
    onThemeChanged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val predictor = remember { LocalPredictor(context) }

    var apiKey by remember { mutableStateOf(secure.apiKey) }
    var baseUrl by remember { mutableStateOf(secure.baseUrl) }
    var modelName by remember { mutableStateOf(secure.modelName) }
    var keySaved by remember { mutableStateOf(false) }

    var themeMode by remember { mutableStateOf(settings.themeMode) }
    var showNumberRow by remember { mutableStateOf(settings.showNumberRow) }
    var arabicNumerals by remember { mutableStateOf(settings.arabicNumerals) }
    var heightDp by remember {
        mutableStateOf(settings.let { s ->
            // الارتفاع الافتراضي للوضع الطولي يُقرأ من التخزين الآمن
            SecurePrefs(context).getKeyboardHeightDp(
                android.content.res.Configuration.ORIENTATION_PORTRAIT
            ).toFloat()
        })
    }
    var wordCount by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text("إعدادات الكيبورد الذكي", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))

        // ——— قسم BYOK (§5) ———
        SectionTitle("مفتاح الذكاء الاصطناعي (BYOK)")
        Text(
            "يُخزَّن المفتاح محلياً بشكل مشفر عبر Android Keystore، " +
                "ولا يُرسل أي نص إلى الإنترنت إلا بعد ضغطك الصريح على إجراء.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it; keySaved = false },
            label = { Text("مفتاح API") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; keySaved = false },
            label = { Text("عنوان الخادم (HTTPS)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = modelName,
            onValueChange = { modelName = it; keySaved = false },
            label = { Text("اسم النموذج") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                val error = SecurePrefs.validateBaseUrl(baseUrl)
                if (error != null) {
                    Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                    return@Button
                }
                secure.apiKey = apiKey
                secure.baseUrl = baseUrl
                secure.modelName = modelName
                keySaved = true
            }) { Text("حفظ") }
            if (keySaved) {
                Spacer(Modifier.width(12.dp))
                Text("✓ تم الحفظ بأمان", color = MaterialTheme.colorScheme.primary)
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ——— المظهر وسلوك الكيبورد ———
        SectionTitle("المظهر ولوحة المفاتيح")

        Text("وضع الألوان", fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf("auto" to "تلقائي", "light" to "فاتح", "dark" to "داكن").forEach { (mode, label) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = themeMode == mode,
                        onClick = {
                            themeMode = mode
                            settings.themeMode = mode
                            onThemeChanged()
                        }
                    )
                    Text(label, fontSize = 14.sp)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("إظهار صف الأرقام الثابت", modifier = Modifier.weight(1f), fontSize = 14.sp)
            Switch(
                checked = showNumberRow,
                onCheckedChange = {
                    showNumberRow = it
                    settings.showNumberRow = it
                }
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "أرقام عربية (١٢٣) بدل (123)",
                modifier = Modifier.weight(1f),
                fontSize = 14.sp
            )
            Switch(
                checked = arabicNumerals,
                onCheckedChange = {
                    arabicNumerals = it
                    settings.arabicNumerals = it
                }
            )
        }

        Text(
            "ارتفاع الكيبورد: ${heightDp.toInt()}dp (180–420)",
            fontSize = 14.sp
        )
        Slider(
            value = heightDp,
            onValueChange = { heightDp = it },
            onValueChangeFinished = {
                SecurePrefs(context).setKeyboardHeightDp(
                    android.content.res.Configuration.ORIENTATION_PORTRAIT,
                    heightDp.toInt()
                )
            },
            valueRange = 180f..420f
        )

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ——— القاموس المحلي (§3.5) ———
        SectionTitle("القاموس المحلي والتنبؤ")
        Text(
            if (wordCount == null) "الكلمات المتعلَّمة محلياً لا تغادر جهازك."
            else "عدد الكلمات في القاموس: $wordCount",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row {
            OutlinedButton(onClick = {
                scope.launch {
                    wordCount = predictor.wordCount()
                }
            }) { Text("تحديث العدد") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = {
                scope.launch {
                    predictor.clearDictionary()
                    wordCount = 0
                    Toast.makeText(context, "تم حذف القاموس الشخصي.", Toast.LENGTH_SHORT).show()
                }
            }) { Text("حذف القاموس") }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(16.dp))

        // ——— الصلاحيات (§3.11) ———
        SectionTitle("الصلاحيات")
        val hasMic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        Text(
            if (hasMic) "إذن الميكروفون: ممنوح ✓" else "إذن الميكروفون: مطلوب للكتابة بالصوت",
            fontSize = 14.sp
        )
        Spacer(Modifier.height(8.dp))
        if (!hasMic) {
            Button(onClick = onRequestMic) { Text("منح إذن الميكروفون") }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            "الأمان والخصوصية: لا تُرسل النصوص أو الحافظة إلى الإنترنت إلا بإجراء مباشر منك، " +
                "ولا تُسجَّل المفاتيح أو النصوص في سجلات النظام.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(6.dp))
}
