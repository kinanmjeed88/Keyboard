package com.example.smartkeyboard.ai

import com.example.smartkeyboard.data.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * مزوّد الذكاء الاصطناعي (Chat Completions) — الوثيقة §8.3
 * مع ضوابط §5 و§9:
 *  - مهلات الاتصال 15s والقراءة 25s والاستدعاء الكلي 90s وتنفيذ خارج Main Thread.
 *  - رفض Base URL غير HTTPS قبل أي إرسال.
 *  - سقف لحجم النص، وعدم إدراج المفتاح في رسائل الأخطاء أبداً.
 *  - لا يُستدعى إلا من إجراء يدوي صريح، أو من التدقيق التلقائي بعد تفعيل المستخدم صراحةً
 *    (ينفذ كلا المسارين SmartKeyboardService مع فحص الحقل والجلسة).
 */
class AiProvider(private val prefs: SecurePrefs) {

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    suspend fun run(task: AiTask, inputText: String): Result<String> =
        request(task, inputText, prefs.apiKey, prefs.baseUrl, prefs.modelName)

    suspend fun listModels(key: String, url: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val endpoint = ChatEndpoint.models(url) ?: return@withContext Result.failure(
                IllegalArgumentException("أدخل عنوان HTTPS صالحاً للخادم.")
            )
            if (ChatEndpoint.token(key).isBlank()) return@withContext Result.failure(
                IllegalArgumentException("أدخل مفتاح API أولاً.")
            )
            try {
                val request = Request.Builder().url(endpoint)
                    .header("Authorization", "Bearer ${ChatEndpoint.token(key)}").build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val message = if (response.code in listOf(404, 405, 410)) {
                            "قائمة النماذج غير متاحة. أدخل اسم نموذج المحادثة يدوياً."
                        } else userFacingHttpError(response.code)
                        return@withContext Result.failure(IllegalStateException(message))
                    }
                    val data = JSONObject(response.body?.string().orEmpty()).getJSONArray("data")
                    val names = (0 until data.length()).mapNotNull { index ->
                        (data.optJSONObject(index)?.opt("id") as? String)?.takeIf { it.isNotBlank() }
                    }.distinct().sorted()
                    if (names.isEmpty()) Result.failure(IllegalStateException("قائمة النماذج فارغة."))
                    else Result.success(names)
                }
            } catch (e: Exception) {
                Result.failure(connectionFailure(e))
            }
        }

    suspend fun testConnection(key: String, url: String, model: String): Result<String> =
        request(AiTask.Proofread, "Hello.", key, url, model)

    private suspend fun request(
        task: AiTask, inputText: String, key: String, url: String, model: String
    ): Result<String> = withContext(Dispatchers.IO) {
            if (ChatEndpoint.token(key).isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("يرجى إدخال مفتاح API من إعدادات الكيبورد.")
                )
            }
            if (inputText.isBlank()) {
                return@withContext Result.failure(
                    IllegalArgumentException("لا يوجد نص للمعالجة.")
                )
            }

            // §9: التحقق من HTTPS قبل بناء الطلب
            val endpoint = ChatEndpoint.resolve(url) ?: return@withContext Result.failure(
                IllegalArgumentException("أدخل عنوان HTTPS صالحاً للخادم.")
            )
            val modelId = ChatEndpoint.model(model)
            if (modelId.isBlank() || modelId.any { it.isWhitespace() }) {
                return@withContext Result.failure(IllegalArgumentException("تحقق من اسم النموذج."))
            }

            // §9: fail closed instead of silently truncating user text.
            if (inputText.length > MAX_INPUT_CHARS) {
                return@withContext Result.failure(
                    IllegalArgumentException("النص يتجاوز حد ٦٠٠٠ حرف. اختصر النص ثم أعد المحاولة.")
                )
            }
            val source = inputText

            try {
                val messages = JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", task.systemPrompt()))
                    put(JSONObject().put("role", "user").put("content", source))
                }

                val payload = JSONObject().apply {
                    put("model", modelId)
                    put("messages", messages)
                    put("stream", false)
                }

                val request = Request.Builder()
                    .url(endpoint)
                    .addHeader("Authorization", "Bearer ${ChatEndpoint.token(key)}")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response ->

                    if (!response.isSuccessful) {
                        // §5: لا نُدرج المفتاح أو محتوى النص في رسالة الخطأ
                        return@withContext Result.failure(
                            RuntimeException(userFacingHttpError(response.code))
                        )
                    }
                    if (response.code == 202) return@withContext Result.failure(
                        IllegalStateException("النموذج قيد التشغيل (202). أعد المحاولة بعد قليل.")
                    )
                    val body = response.body?.string().orEmpty()
                    val resultText = try {
                        JSONObject(body)
                            .getJSONArray("choices")
                            .getJSONObject(0)
                            .getJSONObject("message")
                            .get("content").let { it as String }
                            .trim()
                    } catch (parseError: Exception) {
                        // §9: استجابة غير مطابقة للمخطط
                        return@withContext Result.failure(
                            IllegalStateException("استجابة غير متوقعة من الخادم. حاول لاحقاً.")
                        )
                    }
                    if (resultText.isBlank()) {
                        return@withContext Result.failure(
                            IllegalStateException("لم يُرجع الخادم نصاً صالحاً.")
                        )
                    }
                    Result.success(resultText)
                }
            } catch (e: Exception) {
                Result.failure(connectionFailure(e))
            }
        }

    private fun connectionFailure(error: Exception): Exception {
        if (error is kotlinx.coroutines.CancellationException) throw error
        val message = when (error) {
            is java.net.UnknownHostException -> "تعذر العثور على الخادم. تحقق من العنوان والاتصال."
            is javax.net.ssl.SSLException -> "تعذر تأمين اتصال TLS. تحقق من الشهادة ووقت الجهاز والشبكة."
            is java.io.InterruptedIOException -> "انتهت مهلة الخادم. جرّب نموذجاً آخر أو أعد المحاولة."
            is java.io.IOException -> "انقطع الاتصال بالخادم. تحقق من الشبكة أو إعدادات VPN."
            is IllegalArgumentException -> "تحقق من المفتاح والعنوان واحذف المسافات والأسطر الزائدة."
            is org.json.JSONException -> "لم يُرجع الخادم قائمة نماذج متوافقة."
            else -> "تعذر إكمال الطلب (${error.javaClass.simpleName})."
        }
        return IllegalStateException(message)
    }

    private fun userFacingHttpError(code: Int): String = when (code) {
        400, 422 -> "رفض الخادم الطلب ($code). اختر نموذجاً يدعم المحادثة النصية."
        in 300..399 -> "العنوان يعيد التوجيه. أدخل عنوان واجهة API النهائي مباشرة."
        401, 403 -> "مفتاح API غير صالح أو غير مصرّح به."
        404 -> "عنوان الخادم أو اسم النموذج غير صحيح."
        410 -> "لم يعد النموذج أو مسار المحادثة متاحاً (410). اختر نموذج محادثة آخر من إعدادات الكيبورد أو تحقق من عنوان الخادم."
        429 -> "تجاوزت حد الاستخدام أو الرصيد المسموح. حاول لاحقاً."
        in 500..599 -> "خادم الذكاء الاصطناعي لا يستجيب حالياً."
        else -> "فشل الاتصال ($code)"
    }

    companion object {
        /** حد أقصى للنص المُرسل في الطلب الواحد (سياسة حجم النص §9) */
        const val MAX_INPUT_CHARS = 6000
    }
}
