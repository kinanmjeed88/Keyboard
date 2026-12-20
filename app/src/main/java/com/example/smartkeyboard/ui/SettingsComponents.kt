package com.example.smartkeyboard.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * حالة تفعيل الكيبورد في إعدادات النظام — تُحدَّث مع كل عودة للمقدمة.
 * [isDefault]: null = الحالة غير متاحة على هذا الجهاز (Android 14+).
 */
internal data class ImeSetupState(val isEnabled: Boolean, val isDefault: Boolean?)

internal fun openImeSettings(context: Context) {
    val primary = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
    val fallback = Intent(Settings.ACTION_SETTINGS)
    try {
        context.startActivity(primary)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(fallback)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "تعذّر فتح إعدادات النظام.", Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun showImePicker(context: Context) {
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_INPUT_METHODS)) {
        openImeSettings(context)
        return
    }
    val imm = context.getSystemService(InputMethodManager::class.java)
    try {
        imm?.showInputMethodPicker() ?: openImeSettings(context)
    } catch (_: Exception) {
        openImeSettings(context)
    }
}

@Composable
internal fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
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

@Composable
internal fun SetupSection(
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
                Text("اختيار كلوحة افتراضية", maxLines = 1, fontSize = 13.sp)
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

@Composable
internal fun StatusRow(
    state: Boolean?,
    okText: String,
    badText: String,
    infoText: String? = null
) {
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

@Composable
internal fun SettingsSwitchRow(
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
