package com.example.smartkeyboard.ime

import android.text.Html

/**
 * Converts HTML clipboard payloads to plain text via the platform parser
 * (`Html.fromHtml` with legacy mode, available since API 24; minSdk is 26).
 * Returns an empty string when the platform parser rejects the input.
 */
internal object HtmlTextConverter {

    fun toPlainText(html: String): String = try {
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().trim()
    } catch (_: RuntimeException) {
        ""
    }
}
