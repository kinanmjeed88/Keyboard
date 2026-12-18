package com.example.smartkeyboard.ai

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object ChatEndpoint {
    fun token(value: String): String = value.trim()
        .replace(Regex("""(?i)^Bearer\s+"""), "")
        .filterNot { it in "\u200e\u200f\u200b\ufeff" }
        .trim()

    // Infer locally only. Generic sk- tokens are shared by unrelated providers.
    fun detectBaseUrl(value: String): String? {
        val key = token(value)
        return when {
            key.startsWith("nvapi-") -> "https://integrate.api.nvidia.com/v1"
            key.startsWith("sk-or-v1-") -> "https://openrouter.ai/api/v1"
            key.startsWith("gsk_") -> "https://api.groq.com/openai/v1"
            key.startsWith("sk-proj-") -> "https://api.openai.com/v1"
            else -> null
        }
    }

    fun model(value: String) = value.trim().replace(Regex("""\s*/\s*"""), "/")

    fun models(value: String): String? = resolve(value)?.let {
        it.removeSuffix("/chat/completions") + "/models"
    }

    fun resolve(value: String): String? {
        val url = value.trim().toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.query != null || url.fragment != null || '.' !in url.host) return null
        val path = url.encodedPath.trimEnd('/')
        if (path.endsWith("/chat/completions")) return url.toString().trimEnd('/')
        val prefix = if (path.isEmpty()) "/v1" else path
        return url.newBuilder().encodedPath("$prefix/chat/completions").build().toString()
    }
}
