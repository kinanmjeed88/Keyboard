package com.example.smartkeyboard.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.smartkeyboard.dictionary.DictionaryFileException
import com.example.smartkeyboard.dictionary.DictionaryFileImporter
import com.example.smartkeyboard.dictionary.LocalPredictor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun DictionarySettingsSection(
    learningEnabled: Boolean,
    onLearningChange: (Boolean) -> Unit,
    suggestionsEnabled: Boolean,
    onSuggestionsChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val predictor = remember { LocalPredictor(context) }
    var wordCount by remember { mutableStateOf<Int?>(null) }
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

    LaunchedEffect(Unit) { wordCount = predictor.wordCount() }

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
                    Toast.makeText(context, "تم حذف القاموس الشخصي.", Toast.LENGTH_SHORT).show()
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
            onCheckedChange = onLearningChange
        )
        SettingsSwitchRow(
            label = "إظهار الاقتراحات المحلية",
            checked = suggestionsEnabled,
            onCheckedChange = onSuggestionsChange
        )
        Text(
            "الكلمات المتعلَّمة محلياً لا تغادر جهازك (بحد أقصى 50,000 كلمة). إيقاف التعلم لا يوقف الكتابة أو الحذف.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
