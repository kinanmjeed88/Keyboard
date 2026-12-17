package com.example.smartkeyboard.ai

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object ChatEndpoint {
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
