package com.example.smartkeyboard.keyboard

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CurrencyPolicyTest {
    @Test
    fun dollarSlotsMatchTheApkBytecodeTables() {
        val dollar = CurrencyPolicy.forLocale(Locale("ar", "IQ"))
        assertEquals(CurrencyPolicy.DOLLAR, dollar)
        assertEquals("$", dollar.primary)
        assertEquals(listOf("£", "¢", "€", "¥", "₱"), dollar.popups)
        assertEquals(dollar, CurrencyPolicy.forLocale(Locale.US))
    }

    @Test
    fun regionalCurrencyExamplesMatchTheRecoveredPolicy() {
        assertEquals("€", CurrencyPolicy.forLocale(Locale.GERMANY).primary)
        assertEquals("£", CurrencyPolicy.forLocale(Locale.UK).primary)
        assertEquals("₹", CurrencyPolicy.forLocale(Locale("hi", "IN")).primary)
        assertEquals("௹", CurrencyPolicy.forLocale(Locale("ta")).primary)
        assertEquals("₪", CurrencyPolicy.forLocale(Locale("iw", "IL")).primary)
        assertEquals("₪", CurrencyPolicy.forLocale(Locale("he", "IL")).primary)
        assertEquals("৳", CurrencyPolicy.forLocale(Locale("bn", "BD")).primary)

        // This APK revision has four ruble/lira alternatives, unlike newer upstream source.
        assertEquals(listOf("€", "$", "£", "¥"),
            CurrencyPolicy.forLocale(Locale("ru", "RU")).popups)
        assertEquals(listOf("€", "$", "£", "¥"),
            CurrencyPolicy.forLocale(Locale("tr", "TR")).popups)
    }

    @Test
    fun layoutsResolveEveryCurrencyPlaceholder() {
        val pound = CurrencyPolicy.forLocale(Locale.UK)
        val main = Layouts.buildRows(
            lang = Layouts.LANG_EN,
            pageLetters = false,
            showNumberRow = false,
            arabicNumerals = false,
            shift = false,
            currency = pound
        )
        assertEquals("£", main[1][2].label)
        assertEquals(pound.popups, main[1][2].secondaries)

        val shifted = Layouts.buildRows(
            lang = Layouts.LANG_EN,
            pageLetters = false,
            showNumberRow = false,
            arabicNumerals = false,
            shift = false,
            symbolsShifted = true,
            currency = pound
        )
        assertEquals(pound.popups.take(4), shifted[1].take(4).map { it.label })
        assertFalse(shifted.flatten().any { "\$\$\$" in it.label || "\$\$\$" in it.output })
    }
}
