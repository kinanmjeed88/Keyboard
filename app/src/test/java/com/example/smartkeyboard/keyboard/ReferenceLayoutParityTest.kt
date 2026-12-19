package com.example.smartkeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exact character maps recovered from the supplied reference APK, not neighboring-key guesses. */
class ReferenceLayoutParityTest {
    private fun rows(
        lang: String,
        letters: Boolean = false,
        shiftedSymbols: Boolean = false,
        arabicNumerals: Boolean = lang == Layouts.LANG_AR
    ) = Layouts.buildRows(
        lang = lang,
        pageLetters = letters,
        showNumberRow = false,
        arabicNumerals = arabicNumerals,
        shift = false,
        symbolsShifted = shiftedSymbols
    )

    private fun key(lang: String, label: String) = rows(lang, letters = true)
        .flatten().first { it.kind == Layouts.Kind.CHAR && it.label == label }

    @Test
    fun numberRowUsesAllTenReferencePopupLists() {
        val numberRow = Layouts.buildRows(
            lang = Layouts.LANG_EN,
            pageLetters = true,
            showNumberRow = true,
            arabicNumerals = false,
            shift = false
        ).first()
        assertEquals(
            listOf(
                listOf("¹", "½", "⅓", "¼", "⅛"),
                listOf("²", "⅔"),
                listOf("³", "¾", "⅜"),
                listOf("⁴"),
                listOf("⅝"),
                emptyList(),
                listOf("⅞"),
                emptyList(),
                emptyList(),
                listOf("ⁿ", "∅")
            ),
            numberRow.map { it.secondaries }
        )
    }

    @Test
    fun arabicNumberRowPrependsThePreviousScriptToReferencePopups() {
        val localized = Layouts.buildRows(
            lang = Layouts.LANG_AR,
            pageLetters = true,
            showNumberRow = true,
            arabicNumerals = true,
            shift = false
        ).first()
        assertEquals("١", localized.first().label)
        assertEquals(
            listOf("1", "¹", "½", "⅓", "¼", "⅛"),
            localized.first().secondaries
        )
        assertEquals(listOf("0", "ⁿ", "∅"), localized.last().secondaries)

        val western = Layouts.buildRows(
            lang = Layouts.LANG_AR,
            pageLetters = true,
            showNumberRow = true,
            arabicNumerals = false,
            shift = false
        ).first()
        assertEquals("1", western.first().label)
        assertEquals(
            listOf("١", "¹", "½", "⅓", "¼", "⅛"),
            western.first().secondaries
        )
        assertEquals(listOf("٠", "ⁿ", "∅"), western.last().secondaries)
    }

    @Test
    fun arabicSecondariesMatchTheReferenceTable() {
        assertEquals(listOf("ئ"), key(Layouts.LANG_AR, "ى").secondaries)
        assertEquals(listOf("ڨ"), key(Layouts.LANG_AR, "ق").secondaries)
        assertEquals(listOf("ڤ", "ڢ", "ڥ"), key(Layouts.LANG_AR, "ف").secondaries)
        assertEquals(listOf("چ"), key(Layouts.LANG_AR, "ج").secondaries)
        assertEquals(listOf("ڜ"), key(Layouts.LANG_AR, "ش").secondaries)
        assertEquals(listOf("ئ", "ى"), key(Layouts.LANG_AR, "ي").secondaries)
        assertEquals(listOf("پ"), key(Layouts.LANG_AR, "ب").secondaries)
        assertEquals(listOf("گ", "ک"), key(Layouts.LANG_AR, "ك").secondaries)
        assertEquals(listOf("ژ"), key(Layouts.LANG_AR, "ز").secondaries)
        assertEquals(listOf("ؤ"), key(Layouts.LANG_AR, "و").secondaries)
        assertEquals(
            listOf("آ", "ء", "أ", "إ", "ٱ"),
            key(Layouts.LANG_AR, "ا").secondaries
        )
        assertEquals(5, key(Layouts.LANG_AR, "ا").secondaryColumns)
    }

    @Test
    fun arabicLigaturesKeepDisplayLabelSeparateFromInsertedOutput() {
        val ha = key(Layouts.LANG_AR, "ه")
        assertEquals(listOf("ه\u200D"), ha.secondaries)
        assertEquals("ﻫ", ha.secondaryLabel(0))

        val lam = key(Layouts.LANG_AR, "ل")
        assertEquals(listOf("لا", "لأ", "لإ", "لآ"), lam.secondaries)
        assertEquals(listOf("ﻻ", "ﻷ", "ﻹ", "ﻵ"), lam.secondaryLabels)
    }

    @Test
    fun arabicPeriodHasAllFourteenDiacriticsInSevenColumns() {
        val period = rows(Layouts.LANG_AR, letters = true).last().first { it.id == "period" }
        assertEquals(
            listOf("ٕ", "ٔ", "ْ", "ٍ", "ٌ", "ً", "ّ", "ٖ", "ٰ", "ٓ", "ِ", "ُ", "َ", "ـ"),
            period.secondaries
        )
        assertEquals(7, period.secondaryColumns)
        assertEquals("ـ".repeat(3), period.secondaryLabel(13))
        assertEquals("ـ", period.secondaries[13])
        assertTrue(rows(Layouts.LANG_AR, letters = true).last()
            .first { it.id == "space" }.secondaries.isEmpty())
    }

    @Test
    fun englishSecondariesMatchTheReferenceTable() {
        assertEquals(
            listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā"),
            key(Layouts.LANG_EN, "a").secondaries
        )
        assertEquals(listOf("é", "è", "ê", "ë", "ē"), key(Layouts.LANG_EN, "e").secondaries)
        assertEquals(listOf("í", "î", "ï", "ī", "ì"), key(Layouts.LANG_EN, "i").secondaries)
        assertEquals(
            listOf("ó", "ô", "ö", "ò", "œ", "ø", "ō", "õ"),
            key(Layouts.LANG_EN, "o").secondaries
        )
        assertEquals(listOf("ú", "û", "ü", "ù", "ū"), key(Layouts.LANG_EN, "u").secondaries)
        val period = rows(Layouts.LANG_EN, letters = true).last().first { it.id == "period" }
        assertEquals(16, period.secondaries.size)
        assertEquals(8, period.secondaryColumns)
    }

    @Test
    fun generalMainSymbolPageMatchesEveryPrimaryKey() {
        val rows = rows(Layouts.LANG_EN)
        assertEquals(
            listOf("%", "\\", "/", "|", "=", "[", "]", "<", ">", "{", "}"),
            rows[0].map { it.label }
        )
        assertEquals(
            listOf("@", "#", "$", "_", "&", "-", "+", "(", ")"),
            rows[1].map { it.label }
        )
        assertEquals("= \\ <", rows[2].first().label)
        assertEquals(Layouts.Kind.SHIFT, rows[2].first().kind)
        assertEquals(
            listOf("*", "\"", "'", ":", ";", "!", "?", "⌫"),
            rows[2].drop(1).map { it.label }
        )
        assertEquals(listOf("‰"), rows[0][0].secondaries)
        assertEquals(listOf("£", "¢", "€", "¥", "₱"), rows[1][2].secondaries)
        assertEquals(listOf("%", "‰"), rows[1][3].secondaries)
        assertEquals(listOf("–", "—", "·"), rows[1][5].secondaries)
        assertEquals(listOf("±"), rows[1][6].secondaries)
        assertEquals(listOf("<", "{", "["), rows[1][7].secondaries)
        assertEquals(listOf(">", "}", "]"), rows[1][8].secondaries)
        assertEquals(listOf("†", "‡", "★"), rows[2][1].secondaries)
        assertEquals(listOf("„", "“", "”", "«", "»"), rows[2][2].secondaries)
        assertEquals(listOf("‚", "‘", "’", "‹", "›"), rows[2][3].secondaries)
        assertEquals(5, rows[2][2].secondaryColumns)
        assertEquals(5, rows[2][3].secondaryColumns)
        assertEquals(listOf("¡"), rows[2][6].secondaries)
        assertEquals(listOf("¿"), rows[2][7].secondaries)
    }

    @Test
    fun arabicMainSymbolPageMatchesEveryPrimaryKey() {
        val rows = rows(Layouts.LANG_AR)
        assertEquals(
            listOf("٪", "\\", "/", "|", "=", "[", "]", "<", ">", "﴾", "﴿"),
            rows[0].map { it.label }
        )
        assertEquals(
            listOf("٬", "٫", "$", "_", "&", "-", "+", "(", ")"),
            rows[1].map { it.label }
        )
        assertEquals(
            listOf("*", "«", "»", ":", "؛", "!", "؟", "⌫"),
            rows[2].drop(1).map { it.label }
        )
        assertEquals(listOf("%", "‰"), rows[0][0].secondaries)
        assertEquals(listOf("{"), rows[0][9].secondaries)
        assertEquals(listOf("{"), rows[0][10].secondaries)
        assertEquals(listOf("@"), rows[1][0].secondaries)
        assertEquals(listOf("#"), rows[1][1].secondaries)
        assertEquals(listOf("٪", "%", "‰"), rows[1][3].secondaries)
        assertEquals(listOf("﴾", "<", "{", "["), rows[1][7].secondaries)
        assertEquals(listOf("﴿", ">", "}", "]"), rows[1][8].secondaries)
        assertEquals(listOf("٭", "★", "†", "‡"), rows[2][1].secondaries)
        assertEquals(listOf("„", "“", "”"), rows[2][2].secondaries)
        assertEquals(listOf("‚", "‘", "’", "‹", "›"), rows[2][3].secondaries)
        assertEquals(listOf(";"), rows[2][5].secondaries)
        assertEquals(listOf("¡"), rows[2][6].secondaries)
        assertEquals(listOf("?", "¿"), rows[2][7].secondaries)
    }

    @Test
    fun shiftedSymbolPageMatchesBothLanguagesAndReturnsToMainSymbols() {
        for (lang in listOf(Layouts.LANG_EN, Layouts.LANG_AR)) {
            val rows = rows(lang, shiftedSymbols = true)
            assertEquals(
                listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆"),
                rows[0].map { it.label }
            )
            assertEquals(
                listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}"),
                rows[1].map { it.label }
            )
            assertEquals(if (lang == Layouts.LANG_AR) "٣٢١" else "123", rows[2].first().label)
            assertEquals(
                listOf("\\", "/", "©", "®", "™", "%", "[", "]", "⌫"),
                rows[2].drop(1).map { it.label }
            )
            assertEquals(listOf("♪", "♥", "♠", "♦", "♣"), rows[0][3].secondaries)
            assertEquals(listOf("Π"), rows[0][5].secondaries)
            assertEquals(listOf("↑", "↓", "←", "→"), rows[1][4].secondaries)
            assertEquals(listOf("′", "″"), rows[1][5].secondaries)
            assertEquals(listOf("≠", "≈", "∞"), rows[1][6].secondaries)
            assertEquals(listOf("…"), rows.last().first { it.id == "period" }.secondaries)
        }
    }
}
