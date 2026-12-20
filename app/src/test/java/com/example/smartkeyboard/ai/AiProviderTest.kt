package com.example.smartkeyboard.ai

import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AiProviderTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var baseUrl: String
    private val secretKey = "sk-test-super-secret-value-987654"

    @Before
    fun setUp() {
        val heldCert = HeldCertificate.Builder()
            .commonName("127.0.0.1")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(heldCert)
            .build()
        val clientCerts = HandshakeCertificates.Builder()
            .addTrustedCertificate(heldCert.certificate)
            .build()

        server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        // Build explicitly with IP literal because server.url() can resolve to "localhost",
        // which ChatEndpoint.resolve() rejects (requires a dot in host).
        baseUrl = "https://127.0.0.1:${server.port}/v1"

        client = OkHttpClient.Builder()
            .followRedirects(false)
            .sslSocketFactory(clientCerts.sslSocketFactory(), clientCerts.trustManager)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun provider(
        key: String = secretKey,
        url: String = baseUrl,
        model: String = "gpt-test"
    ) = AiProvider(credentials = { AiCredentials(key, url, model) }, client = client)

    @Test
    fun successfulCompletionReturnsContent() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"content":"  مرحبا بالعالم  "}}]}""")
        )
        val result = provider().run(AiTask.Proofread, "مرحبا")
        assertTrue("Expected success but got: ${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals("مرحبا بالعالم", result.getOrNull())
        val req = server.takeRequest()
        assertEquals("Bearer $secretKey", req.getHeader("Authorization"))
        assertEquals("/v1/chat/completions", req.path)
    }

    @Test
    fun httpErrorsMapCleanlyAndNeverLeakSecret() = runBlocking {
        val expected = listOf(
            401 to "مفتاح API غير صالح",
            410 to "410",
            429 to "تجاوزت حد الاستخدام",
            500 to "لا يستجيب"
        )
        for ((code, snippet) in expected) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("""{"error":"$secretKey"}"""))
            val result = provider().run(AiTask.Proofread, "نص")
            assertTrue("Expected failure for HTTP $code", result.isFailure)
            val msg = result.exceptionOrNull()?.message.orEmpty()
            assertTrue("Expected '$snippet' in '$msg'", msg.contains(snippet))
            assertFalse("API key must never appear in error message", msg.contains(secretKey))
        }
    }

    @Test
    fun redirectsAreRejected() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://example.org/other"))
        val result = provider().run(AiTask.Proofread, "نص")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("يعيد التوجيه"))
    }

    @Test
    fun insecureHttpEndpointIsRejectedWithoutSendingRequest() = runBlocking {
        val result = provider(url = "http://127.0.0.1:8080/v1").run(AiTask.Proofread, "نص")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("HTTPS"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun inputExceedingMaxCharsFailsClosedWithoutSendingRequest() = runBlocking {
        val tooLong = "ا".repeat(AiProvider.MAX_INPUT_CHARS + 1)
        val result = provider().run(AiTask.Proofread, tooLong)
        assertTrue(result.isFailure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun malformedJsonIsHandledGracefully() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("{broken json")
        )
        val result = provider().run(AiTask.Proofread, "نص")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("استجابة غير متوقعة"))
    }

    @Test
    fun oversizedResponseIsRejected() = runBlocking {
        val huge = "x".repeat(AiProvider.MAX_RESPONSE_BYTES + 1024)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"content":"$huge"}}]}""")
        )
        val result = provider().run(AiTask.Proofread, "نص")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("الحد المسموح"))
    }

    @Test
    fun streamingAccumulatesSseDeltas() = runBlocking {
        val sse = buildString {
            append("data: {\"choices\":[{\"delta\":{\"content\":\"مرح\"}}]}\n\n")
            append("data: {\"choices\":[{\"delta\":{\"content\":\"باً\"}}]}\n\n")
            append(": keep-alive\n\n")
            append("data: [DONE]\n\n")
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )
        val snapshots = mutableListOf<String>()
        val result = provider().runStreaming(AiTask.Proofread, "مرحب") { snapshots.add(it) }
        assertTrue("Expected streaming success but got: ${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals("مرحباً", result.getOrNull())
        assertEquals(listOf("مرح", "مرحباً"), snapshots)
        val sentBody = server.takeRequest().body.readUtf8()
        assertTrue(sentBody.contains("\"stream\":true"))
    }

    @Test
    fun streamingFallsBackToJsonWhenServerIgnoresStreamFlag() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"content":"نتيجة كاملة"}}]}""")
        )
        val snapshots = mutableListOf<String>()
        val result = provider().runStreaming(AiTask.Proofread, "نص") { snapshots.add(it) }
        assertTrue("Expected JSON fallback success but got: ${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals("نتيجة كاملة", result.getOrNull())
        assertEquals(listOf("نتيجة كاملة"), snapshots)
    }

    @Test
    fun listModelsSortsDeduplicatesAndHandlesNotFoundAndOversize() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"data":[{"id":"z-model"},{"id":"a-model"},{"id":"a-model"},{"id":""}]}""")
        )
        val ok = provider().listModels(secretKey, baseUrl)
        assertEquals(listOf("a-model", "z-model"), ok.getOrNull())

        server.enqueue(MockResponse().setResponseCode(404))
        val missing = provider().listModels(secretKey, baseUrl)
        assertTrue(missing.isFailure)
        assertTrue(missing.exceptionOrNull()?.message.orEmpty().contains("غير متاحة"))

        val huge = "m".repeat(AiProvider.MAX_MODELS_RESPONSE_BYTES + 1024)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"id":"$huge"}]}"""))
        val oversized = provider().listModels(secretKey, baseUrl)
        assertTrue(oversized.isFailure)
        assertTrue(oversized.exceptionOrNull()?.message.orEmpty().contains("الحد المسموح"))
    }
}
