package com.example.smartkeyboard.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.smartkeyboard.ai.AiProvider
import com.example.smartkeyboard.ai.ChatEndpoint
import com.example.smartkeyboard.data.SecurePrefs
import kotlinx.coroutines.launch

@Composable
internal fun AiConnectionSection(secure: SecurePrefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val provider = remember(secure) { AiProvider(secure) }

    var apiKey by remember { mutableStateOf(secure.apiKey) }
    var baseUrl by remember { mutableStateOf(secure.baseUrl) }
    var modelName by remember { mutableStateOf(secure.modelName) }
    var hasSavedKey by remember { mutableStateOf(secure.apiKey.isNotEmpty()) }
    var models by remember(apiKey, baseUrl) { mutableStateOf(emptyList<String>()) }
    var loadingModels by remember { mutableStateOf(false) }
    var connectionError by remember(apiKey, baseUrl, modelName) { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var keySaved by remember { mutableStateOf(false) }

    SectionCard(title = "مفتاح الذكاء الاصطناعي (BYOK)") {
        Text(
            "يُخزَّن المفتاح محلياً مشفراً مباشرة عبر Android Keystore (AES-256-GCM)، " +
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
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            enabled = !testing && !loadingModels,
            value = baseUrl,
            onValueChange = { baseUrl = it; keySaved = false; modelName = "" },
            label = { Text("عنوان الخادم (HTTPS)") },
            supportingText = {
                Text(
                    when {
                        baseUrl.isBlank() -> "أدخل عنوان الخادم يدوياً إذا لم يُكتشف من المفتاح."
                        baseUrl == ChatEndpoint.detectBaseUrl(apiKey) ->
                            "تعرّفنا على الخادم من بادئة المفتاح. راجع العنوان قبل الاتصال."
                        else -> "تحقق من أن هذا الخادم تابع لمزوّد مفتاحك."
                    }
                )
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
        OutlinedButton(
            enabled = !testing && !loadingModels && apiKey.isNotBlank() && baseUrl.isNotBlank(),
            onClick = {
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
            }
        ) { Text(if (loadingModels) "جارٍ تحميل النماذج…" else "عرض نماذج الخادم") }

        if (models.isNotEmpty()) {
            var query by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { models = emptyList() },
                title = { Text("اختر نموذجاً يدعم المحادثة") },
                text = {
                    Column {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("بحث بالاسم") },
                            singleLine = true
                        )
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
                confirmButton = {
                    TextButton(onClick = { models = emptyList() }) { Text("إغلاق") }
                }
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = !testing && !loadingModels,
                onClick = {
                    val key = ChatEndpoint.token(apiKey)
                    val url = baseUrl.trim().trimEnd('/')
                    val model = ChatEndpoint.model(modelName)
                    connectionError = null
                    testing = true
                    keySaved = false
                    scope.launch {
                        try {
                            provider.testConnection(key, url, model).onSuccess {
                                if (secure.saveConnection(key, url, model)) {
                                    hasSavedKey = true
                                    modelName = model
                                    keySaved = true
                                } else {
                                    connectionError = "تعذر تشفير وحفظ المفتاح في مخزن الجهاز الآمن."
                                }
                            }.onFailure {
                                connectionError = it.message
                            }
                        } finally {
                            testing = false
                        }
                    }
                }
            ) { Text(if (testing) "جارٍ الاختبار…" else "اختبار وحفظ") }
            if (apiKey.isBlank() && hasSavedKey) {
                TextButton(
                    enabled = !testing && !loadingModels,
                    onClick = {
                        secure.removeKey()
                        hasSavedKey = false
                        Toast.makeText(context, "تم حذف المفتاح", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("حذف المفتاح") }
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
}
