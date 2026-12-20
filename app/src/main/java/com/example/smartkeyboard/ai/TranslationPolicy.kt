package com.example.smartkeyboard.ai

/** Pure JVM-testable helpers for filtering, ordering and building translation requests. */
object TranslationPolicy {
    const val AUTO_DETECT_SOURCE = "كشف تلقائي"
    const val MAX_RECENT_LANGUAGES = 5

    fun filterLanguages(
        query: String,
        languages: Map<String, String> = TRANSLATE_LANGUAGES
    ): List<Pair<String, String>> {
        val needle = query.trim()
        if (needle.isEmpty()) return languages.entries.map { it.key to it.value }
        return languages.entries
            .filter { (code, name) ->
                name.contains(needle, ignoreCase = true) ||
                    code.contains(needle, ignoreCase = true)
            }
            .map { it.key to it.value }
    }

    fun recordRecent(
        current: List<String>,
        code: String,
        languages: Map<String, String> = TRANSLATE_LANGUAGES,
        max: Int = MAX_RECENT_LANGUAGES
    ): List<String> {
        val normalized = code.trim().uppercase()
        if (normalized !in languages.keys || max <= 0) return current.filter { it in languages.keys }.take(max)
        return (listOf(normalized) + current.map { it.trim().uppercase() })
            .filter { it in languages.keys }
            .distinct()
            .take(max)
    }

    fun orderedLanguages(
        recentCodes: List<String>,
        languages: Map<String, String> = TRANSLATE_LANGUAGES
    ): Pair<List<Pair<String, String>>, List<Pair<String, String>>> {
        val recent = recentCodes
            .map { it.trim().uppercase() }
            .distinct()
            .mapNotNull { code -> languages[code]?.let { code to it } }
        val recentSet = recent.map { it.first }.toSet()
        val others = languages.entries
            .filter { it.key !in recentSet }
            .map { it.key to it.value }
        return recent to others
    }

    fun buildTask(sourceLanguage: String, targetLanguage: String): AiTask.Translate {
        val cleanSource = sourceLanguage.trim().takeUnless {
            it.isEmpty() || it == AUTO_DETECT_SOURCE
        }.orEmpty()
        return AiTask.Translate(language = targetLanguage, sourceLanguage = cleanSource)
    }
}
