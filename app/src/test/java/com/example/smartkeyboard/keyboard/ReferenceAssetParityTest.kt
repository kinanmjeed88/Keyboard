package com.example.smartkeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** Compares every primary key and popup against byte-for-byte fixtures from the supplied APK. */
class ReferenceAssetParityTest {
    private data class ExpectedKey(
        val label: String,
        val popups: List<Pair<String, String>> = emptyList(),
        val columns: Int? = null
    )

    private fun asset(name: String): String = requireNotNull(
        javaClass.getResource("/reference/$name")
    ) { "Missing reference fixture $name" }.readText()

    private fun value(token: String): Pair<String, String> {
        val parts = token.split('|', limit = 2)
        return if (parts.size == 2) parts[0] to parts[1] else token to token
    }

    private fun key(line: String): ExpectedKey {
        val tokens = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        require(tokens.isNotEmpty()) { "Blank key line" }
        val columns = tokens.firstOrNull {
            it.startsWith("!fixedColumnOrder!") || it.startsWith("!autoColumnOrder!")
        }?.substringAfterLast('!')?.toIntOrNull()
        return ExpectedKey(
            label = tokens.first(),
            popups = tokens.drop(1).filterNot { it.startsWith("!") }.map(::value),
            columns = columns
        )
    }

    private fun rows(name: String): List<List<ExpectedKey>> {
        val result = mutableListOf<List<ExpectedKey>>()
        var current = mutableListOf<ExpectedKey>()
        asset(name).lines().forEach { line ->
            if (line.isBlank()) {
                if (current.isNotEmpty()) {
                    result += current
                    current = mutableListOf()
                }
            } else {
                current += key(line)
            }
        }
        if (current.isNotEmpty()) result += current
        return result
    }

    private fun localeKeys(lang: String): MutableMap<String, ExpectedKey> {
        val result = mutableMapOf<String, ExpectedKey>()
        var inPopups = false
        asset("$lang.txt").lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line == "[popup_keys]" -> inPopups = true
                line.startsWith("[") -> inPopups = false
                inPopups && line.isNotEmpty() -> {
                    val expected = key(line)
                    result[expected.label] = expected
                }
            }
        }

        // Defaults added by the APK LocaleKeyboardInfos constructor after reading the file.
        if ("'" !in result) result["'"] = ExpectedKey(
            "'", listOf("‚", "‘", "’", "‹", "›").map { it to it }, 5
        )
        if ("\"" !in result) result["\""] = ExpectedKey(
            "\"", listOf("„", "“", "”", "«", "»").map { it to it }, 5
        )
        if ("!" !in result) result["!"] = ExpectedKey("!", listOf("¡" to "¡"))
        val question = if (lang == Layouts.LANG_AR) "؟" else "?"
        if (question !in result) {
            val defaults = if (question == "?") listOf("¿") else listOf("?", "¿")
            result[question] = ExpectedKey(question, defaults.map { it to it })
        }
        if ("punctuation" !in result) {
            val defaults = listOf(
                ",", "?", "!", "#", ")", "(", "/", ";",
                "'", "@", ":", "-", "\"", "+", "%", "&"
            )
            result["punctuation"] = ExpectedKey(
                "punctuation", defaults.map { it to it }, 8
            )
        }
        return result
    }

    private fun merged(layout: ExpectedKey, locale: Map<String, ExpectedKey>): ExpectedKey {
        val localized = locale[layout.label]
        return layout.copy(
            popups = (layout.popups + localized.orEmptyPopups()).distinct(),
            columns = localized?.columns ?: layout.columns
        )
    }

    private fun ExpectedKey?.orEmptyPopups(): List<Pair<String, String>> =
        this?.popups.orEmpty()

    private fun assertKey(expected: ExpectedKey, actual: Layouts.KeyDef, context: String) {
        assertEquals("$context primary label", expected.label, actual.label)
        assertEquals("$context primary output", expected.label, actual.output)
        assertEquals(
            "$context popup outputs",
            expected.popups.map { it.second },
            actual.secondaries
        )
        assertEquals(
            "$context popup labels",
            expected.popups.map { it.first },
            expected.popups.indices.map(actual::secondaryLabel)
        )
        if (expected.columns != null) {
            assertEquals("$context popup columns", expected.columns, actual.secondaryColumns)
        }
    }

    @Test
    fun everyArabicAndEnglishLetterMatchesThePackagedAssets() {
        for (lang in listOf(Layouts.LANG_AR, Layouts.LANG_EN)) {
            val fixture = if (lang == Layouts.LANG_AR) "arabic.txt" else "qwerty.txt"
            val expectedRows = rows(fixture)
            val locale = localeKeys(lang)
            val actualRows = Layouts.buildRows(
                lang = lang,
                pageLetters = true,
                showNumberRow = false,
                arabicNumerals = lang == Layouts.LANG_AR,
                shift = false
            ).take(3).map { row -> row.filter { it.kind == Layouts.Kind.CHAR } }

            assertEquals("$lang row count", expectedRows.size, actualRows.size)
            expectedRows.zip(actualRows).forEachIndexed { rowIndex, pair ->
                val (expectedRow, actualRow) = pair
                assertEquals("$lang row $rowIndex size", expectedRow.size, actualRow.size)
                expectedRow.zip(actualRow).forEachIndexed { keyIndex, keys ->
                    val expected = merged(keys.first, locale)
                    assertKey(expected, keys.second, "$lang row $rowIndex key $keyIndex")
                }
            }
        }
    }

    @Test
    fun everyMainAndShiftedSymbolMatchesThePackagedAssets() {
        val currency = CurrencyPolicy.DOLLAR
        for (lang in listOf(Layouts.LANG_EN, Layouts.LANG_AR)) {
            val locale = localeKeys(lang)
            val fixtures = if (lang == Layouts.LANG_AR) {
                listOf("symbols_arabic.txt" to false, "symbols_shifted.txt" to true)
            } else {
                listOf("symbols.txt" to false, "symbols_shifted.txt" to true)
            }
            fixtures.forEach { (fixture, shifted) ->
                val expectedRows = rows(fixture)
                val actualRows = Layouts.buildRows(
                    lang = lang,
                    pageLetters = false,
                    showNumberRow = false,
                    arabicNumerals = lang == Layouts.LANG_AR,
                    shift = false,
                    symbolsShifted = shifted,
                    currency = currency
                ).take(3).mapIndexed { index, row ->
                    if (index == 2) row.filter { it.kind == Layouts.Kind.CHAR } else row
                }

                expectedRows.zip(actualRows).forEachIndexed { rowIndex, pair ->
                    val (expectedRow, actualRow) = pair
                    assertEquals("$fixture row $rowIndex size", expectedRow.size, actualRow.size)
                    expectedRow.zip(actualRow).forEachIndexed { keyIndex, keys ->
                        val raw = keys.first
                        val resolved = when {
                            raw.label == "\$\$\$" -> raw.copy(
                                label = currency.primary,
                                popups = currency.popups.map { it to it }
                            )
                            raw.label.startsWith("\$\$\$") -> {
                                val slot = raw.label.substringAfter("\$\$\$").toInt()
                                raw.copy(
                                    label = currency.popups[slot - 1],
                                    popups = emptyList(),
                                    columns = null
                                )
                            }
                            else -> merged(raw, locale)
                        }
                        assertKey(
                            resolved,
                            keys.second,
                            "$fixture row $rowIndex key $keyIndex (${raw.label})"
                        )
                    }
                }
            }
        }
    }

    @Test
    fun periodUsesLocalePunctuationOnLettersAndEllipsisOnSymbolPages() {
        for (lang in listOf(Layouts.LANG_EN, Layouts.LANG_AR)) {
            val expected = localeKeys(lang).getValue("punctuation")
            val letters = Layouts.buildRows(
                lang, true, false, lang == Layouts.LANG_AR, false
            ).last().first { it.id == "period" }
            assertEquals(expected.popups.map { it.second }, letters.secondaries)
            assertEquals(expected.popups.map { it.first }, letters.secondaries.indices.map(letters::secondaryLabel))
            assertEquals(expected.columns, letters.secondaryColumns)

            for (shifted in listOf(false, true)) {
                val symbols = Layouts.buildRows(
                    lang = lang,
                    pageLetters = false,
                    showNumberRow = false,
                    arabicNumerals = lang == Layouts.LANG_AR,
                    shift = false,
                    symbolsShifted = shifted
                ).last().first { it.id == "period" }
                assertEquals("shifted=$shifted", listOf("…"), symbols.secondaries)
            }
        }
    }
}
