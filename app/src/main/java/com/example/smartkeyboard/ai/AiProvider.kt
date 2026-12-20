package com.example.smartkeyboard.ai

import com.example.smartkeyboard.data.SecurePrefs
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class AiCredentials(
    val apiKey: String,
    val baseUrl: String,
    val modelName: String
)

/**
 * مزوّد الذكاء الاصطناعي (Chat Completions) — الوثيقة §8.3
 * مع ضوابط §5 و§9:
 *  - مهلات الاتصال 15s والقراءة 25s والاستدعاء الكلي 90s وتنفيذ خارج Main Thread.
 *  - رفض Base URL غير HTTPS وإعادة التوجيه قبل أي إرسال.
 *  - سقف لحجم النص المرسل والرد المستقبَل، وعدم إدراج المفتاح في رسائل الأخطاء أبداً.
 *  - دعم اختياري للبث المتدرج (SSE) مع ارتداد آمن إلى JSON العادي عند الحاجة.
 */
class AiProvider internal constructor(
    private val credentials: () -> AiCredentials,
    private val client: OkHttpClient = defaultClient()
) {

    constructor(prefs: SecurePrefs) : this(
        credentials = { AiCredentials(prefs.apiKey, prefs.baseUrl, prefs.modelName) }
    )

    suspend fun run(task: AiTask, inputText: String): Result<String> {
        val creds = credentials()
        return request(task, inputText, creds.apiKey, creds.baseUrl, creds.modelName, onDelta = null)
    }

    /** Optional SSE streaming request; falls back to normal JSON if the server responds non-streamed. */
    suspend fun runStreaming(
        task: AiTask,
        inputText: String,
        onDelta: (String) -> Unit
    ): Result<String> {
        val creds = credentials()
        return request(task, inputText, creds.apiKey, creds.baseUrl, creds.modelName, onDelta = onDelta)
    }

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
                    val body = readBoundedUtf8(response.body, MAX_MODELS_RESPONSE_BYTES)
                        ?: return@withContext Result.failure(
                            IllegalStateException("تجاوزت قائمة النماذج الحد المسموح للحجم.")
                        )
                    val data = JSONObject(body).getJSONArray("data")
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
        request(AiTask.Proofread, "Hello.", key, url, model, onDelta = null)

    private suspend fun request(
        task: AiTask,
        inputText: String,
        key: String,
        url: String,
        model: String,
        onDelta: ((String) -> Unit)?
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

        try {
            val messages = JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", task.systemPrompt()))
                put(JSONObject().put("role", "user").put("content", inputText))
            }

            val payload = JSONObject().apply {
                put("model", modelId)
                put("messages", messages)
                put("stream", onDelta != null)
            }

            val request = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer ${ChatEndpoint.token(key)}")
                .addHeader("Content-Type", "application/json")
                .apply {
                    if (onDelta != null) addHeader("Accept", "text/event-stream, application/json")
                }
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

                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (onDelta != null && contentType.contains("text/event-stream")) {
                    return@withContext readStreamingCompletion(response.body, onDelta)
                }

                val body = readBoundedUtf8(response.body, MAX_RESPONSE_BYTES)
                    ?: return@withContext Result.failure(
                        IllegalStateException("تجاوزت استجابة الخادم الحد المسموح للحجم.")
                    )
                val resultText = try {
                    parseCompletionJson(body)
                } catch (_: Exception) {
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
                onDelta?.invoke(resultText)
                Result.success(resultText)
            }
        } catch (e: Exception) {
            Result.failure(connectionFailure(e))
        }
    }

    private suspend fun readStreamingCompletion(
        body: ResponseBody?,
        onDelta: (String) -> Unit
    ): Result<String> {
        if (body == null) {
            return Result.failure(IllegalStateException("لم يُرجع الخادم نصاً صالحاً."))
        }
        val accumulated = StringBuilder()
        var totalBytes = 0L
        var linesRead = 0
        BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val rawLine = reader.readLine() ?: break
                linesRead++
                totalBytes += rawLine.toByteArray(Charsets.UTF_8).size + 1
                if (linesRead > MAX_STREAM_LINES || totalBytes > MAX_RESPONSE_BYTES) {
                    return Result.failure(
                        IllegalStateException("تجاوزت استجابة الخادم الحد المسموح للحجم.")
                    )
                }
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith(':')) continue
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val piece = extractStreamDelta(data) ?: continue
                if (piece.isNotEmpty()) {
                    accumulated.append(piece)
                    onDelta(accumulated.toString())
                }
            }
        }
        val finalResult = accumulated.toString().trim()
        return if (finalResult.isBlank()) {
            Result.failure(IllegalStateException("لم يُرجع الخادم نصاً صالحاً."))
        } else {
            Result.success(finalResult)
        }
    }

    private fun extractStreamDelta(jsonLine: String): String? {
        return try {
            val choices = JSONObject(jsonLine).optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            val first = choices.optJSONObject(0) ?: return null
            val delta = first.optJSONObject("delta")
            val content = delta?.opt("content")
            when {
                content is String -> content
                else -> (first.optJSONObject("message")?.opt("content") as? String)
            }
        } catch (_: JSONException) {
            null
        }
    }

    private fun parseCompletionJson(body: String): String =
        JSONObject(body)
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .get("content")
            .let { it as String }
            .trim()

    /** Reads at most [maxBytes] UTF-8 bytes from [body]; returns null if the stream exceeds the cap. */
    private fun readBoundedUtf8(body: ResponseBody?, maxBytes: Int): String? {
        if (body == null) return ""
        val declaredLength = body.contentLength()
        if (declaredLength > maxBytes) return null
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        body.byteStream().use { stream ->
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                if (output.size() + read > maxBytes) return null
                output.write(buffer, 0, read)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun connectionFailure(error: Exception): Exception {
        if (error is CancellationException) throw error
        val message = when (error) {
            is java.net.UnknownHostException -> "تعذر العثور على الخادم. تحقق من العنوان والاتصال."
            is javax.net.ssl.SSLException -> "تعذر تأمين اتصال TLS. تحقق من الشهادة ووقت الجهاز والشبكة."
            is java.io.InterruptedIOException -> "انتهت مهلة الخادم. جرّب نموذجاً آخر أو أعد المحاولة."
            is java.io.IOException -> "انقطع الاتصال بالخادم. تحقق من الشبكة أو إعدادات VPN."
            is IllegalArgumentException -> "تحقق من المفتاح والعنوان واحذف المسافات والأسطر الزائدة."
            is JSONException -> "لم يُرجع الخادم قائمة نماذج متوافقة."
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
        const val MAX_INPUT_CHARS = 6_000
        const val MAX_RESPONSE_BYTES = 512 * 1024
        const val MAX_MODELS_RESPONSE_BYTES = 2 * 1024 * 1024
        private const val MAX_STREAM_LINES = 8_192

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}
