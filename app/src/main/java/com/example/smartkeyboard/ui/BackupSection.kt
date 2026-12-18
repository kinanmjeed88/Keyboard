package com.example.smartkeyboard.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.smartkeyboard.backup.BackupException
import com.example.smartkeyboard.backup.BackupPayload
import com.example.smartkeyboard.backup.BackupPolicy
import com.example.smartkeyboard.backup.BackupRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** User-selected, encrypted file export/import with an explicit replace confirmation. */
@Composable
fun BackupSection(onRestored: () -> Unit) {
    val context = LocalContext.current
    val repository = remember(context) { BackupRepository(context) }
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var passwordConfirmation by remember { mutableStateOf("") }
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }
    var pendingImportPassword by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<BackupPayload?>(null) }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun showError(error: Throwable) {
        errorMessage = when ((error as? BackupException)?.reason) {
            BackupException.Reason.INVALID_PASSWORD ->
                "كلمة المرور يجب أن تكون بين 12 و256 حرفًا."
            BackupException.Reason.WRONG_PASSWORD_OR_CORRUPT ->
                "كلمة المرور غير صحيحة أو أن الملف تالف."
            BackupException.Reason.UNSUPPORTED_VERSION ->
                "إصدار ملف النسخة غير مدعوم."
            BackupException.Reason.INVALID_FORMAT,
            BackupException.Reason.INVALID_CONTENT ->
                "الملف ليس نسخة احتياطية صالحة لهذا التطبيق."
            BackupException.Reason.FILE_TOO_LARGE ->
                "الملف أو البيانات تتجاوز الحد الآمن المسموح به."
            BackupException.Reason.IO_ERROR ->
                "تعذر قراءة الملف أو الكتابة إليه. تحقق من المساحة والصلاحية."
            BackupException.Reason.CRYPTO_ERROR ->
                "تعذر تشغيل التشفير على هذا الجهاز."
            BackupException.Reason.EXPORT_VERIFICATION_FAILED ->
                "فشل التحقق من الملف بعد الكتابة؛ لا تعتمد عليه وأعد التصدير."
            BackupException.Reason.RESTORE_VERIFICATION_FAILED ->
                "فشلت الاستعادة أو التحقق منها، وتمت محاولة استرجاع البيانات السابقة."
            BackupException.Reason.RESTORE_ROLLBACK_FAILED ->
                "حدث خطأ حرج أثناء استرجاع البيانات السابقة. توقف وراجع بياناتك قبل المحاولة مرة أخرى."
            null -> "تعذر إكمال العملية."
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BackupRepository.MIME_TYPE)
    ) { uri ->
        val secret = pendingExportPassword
        pendingExportPassword = null
        if (uri != null && secret != null) {
            scope.launch {
                busy = true
                statusMessage = null
                errorMessage = null
                try {
                    repository.export(uri, secret)
                    statusMessage = "تم التصدير والتحقق من إمكانية قراءة الملف بنجاح."
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    showError(error)
                } finally {
                    busy = false
                    password = ""
                    passwordConfirmation = ""
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val secret = pendingImportPassword
        pendingImportPassword = null
        if (uri != null && secret != null) {
            scope.launch {
                busy = true
                statusMessage = null
                errorMessage = null
                try {
                    pendingRestore = repository.read(uri, secret)
                    password = ""
                    passwordConfirmation = ""
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    showError(error)
                } finally {
                    busy = false
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("النسخ الاحتياطي إلى ملف", style = MaterialTheme.typography.titleMedium)
            Text(
                "يشمل الكلمات المتعلَّمة والثنائيات وسجل الحافظة والإعدادات. " +
                    "الملف مشفّر بكلمة مرورك، ولا يتضمن مفتاح API.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("كلمة مرور ملف النسخة") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                supportingText = { Text("12 حرفًا على الأقل؛ لا يمكن استعادتها إذا نسيتها.") }
            )
            OutlinedTextField(
                value = passwordConfirmation,
                onValueChange = { passwordConfirmation = it },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("تأكيد كلمة المرور عند التصدير") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation()
            )
            Button(
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    errorMessage = null
                    statusMessage = null
                    when {
                        password.length !in BackupPolicy.MIN_PASSWORD_LENGTH..
                            BackupPolicy.MAX_PASSWORD_LENGTH ->
                            errorMessage = "كلمة المرور يجب أن تكون بين 12 و256 حرفًا."
                        password != passwordConfirmation ->
                            errorMessage = "كلمتا المرور غير متطابقتين."
                        else -> {
                            pendingExportPassword = password
                            exportLauncher.launch(BackupRepository.defaultFileName())
                        }
                    }
                }
            ) { Text("تصدير إلى ملف تختاره…") }
            OutlinedButton(
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    errorMessage = null
                    statusMessage = null
                    if (password.length !in BackupPolicy.MIN_PASSWORD_LENGTH..
                        BackupPolicy.MAX_PASSWORD_LENGTH
                    ) {
                        errorMessage = "أدخل كلمة مرور الملف (12 حرفًا على الأقل)."
                    } else {
                        pendingImportPassword = password
                        importLauncher.launch(arrayOf("*/*"))
                    }
                }
            ) { Text("استيراد من ملف تختاره…") }
            Text(
                "الاستيراد يستبدل القاموس وسجل الحافظة والإعدادات بعد المعاينة والتأكيد. " +
                    "إذا تغيّر عنوان خادم AI فسيُحذف المفتاح الحالي لمنع إرساله إلى خادم آخر.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("جارٍ معالجة الملف والتحقق منه…", style = MaterialTheme.typography.bodySmall)
            }
            statusMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.primary)
            }
            errorMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    pendingRestore?.let { payload ->
        AlertDialog(
            onDismissRequest = { if (!busy) pendingRestore = null },
            title = { Text("تأكيد الاستعادة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("راجع المحتويات قبل استبدال البيانات الحالية:")
                    Text("الكلمات: ${payload.dictionary.words.size}")
                    Text("الثنائيات: ${payload.dictionary.bigrams.size}")
                    Text("عناصر الحافظة: ${payload.clipboard.entries.size}")
                    Text("سيتم أيضًا استبدال الإعدادات. لا يمكن التراجع بعد اكتمال العملية.")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        pendingRestore = null
                        scope.launch {
                            busy = true
                            errorMessage = null
                            var succeeded = false
                            try {
                                repository.restore(payload)
                                succeeded = true
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                showError(error)
                            } finally {
                                busy = false
                            }
                            if (succeeded) {
                                Toast.makeText(
                                    context,
                                    "تمت الاستعادة والتحقق من البيانات بنجاح.",
                                    Toast.LENGTH_LONG
                                ).show()
                                onRestored()
                            }
                        }
                    }
                ) { Text("استبدال واستعادة") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pendingRestore = null }) { Text("إلغاء") }
            }
        )
    }
}
