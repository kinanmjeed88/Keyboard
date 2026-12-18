package com.example.smartkeyboard.keyboard

import java.util.Locale

/** Locale-dependent currency slots recovered from the supplied APK's LocaleKeyboardInfos. */
object CurrencyPolicy {
    data class CurrencyKey(val primary: String, val popups: List<String>) {
        init {
            require(primary.isNotEmpty()) { "A currency primary label is required" }
            require(popups.size >= 4) { "The shifted symbol page needs four currency popups" }
            require(popups.all { it.isNotEmpty() }) { "Currency popups must not be blank" }
        }
    }

    private val GENERIC_POPUPS = listOf("£", "€", "$", "¢", "¥", "₱")
    private val EURO = CurrencyKey("€", listOf("£", "¥", "$", "¢", "₱"))
    private val DRAM = CurrencyKey("֏", listOf("€", "₽", "$", "£", "¥"))
    private val RUPEE = CurrencyKey("₹", GENERIC_POPUPS)
    private val POUND = CurrencyKey("£", listOf("€", "¥", "$", "¢", "₱"))
    private val RUBLE = CurrencyKey("₽", listOf("€", "$", "£", "¥"))
    private val LIRA = CurrencyKey("₺", listOf("€", "$", "£", "¥"))
    val DOLLAR = CurrencyKey("$", listOf("£", "¢", "€", "¥", "₱"))

    private val EURO_COUNTRIES = setOf(
        "AD", "AT", "BE", "BG", "HR", "CY", "CZ", "DA", "EE", "FI", "FR", "DE",
        "GR", "HU", "IE", "IT", "XK", "LV", "LT", "LU", "MT", "MO", "ME", "NL",
        "PL", "PT", "RO", "SM", "SK", "SI", "ES", "VA"
    )
    private val EURO_LOCALES = setOf(
        "bg", "ca", "cs", "da", "de", "el", "en", "es", "et", "eu", "fi", "fr",
        "ga", "gl", "hr", "hu", "it", "lb", "lt", "lv", "mt", "nl", "pl", "pt",
        "ro", "sk", "sl", "sq", "sr", "sv"
    )
    private val GENERIC_CURRENCY_LANGUAGES = setOf(
        "fa", "iw", "he", "ko", "lo", "mn", "ne", "si", "th", "uk", "vi", "km"
    )
    private val RUPEE_LANGUAGES = setOf("hi", "kn", "ml", "mr", "ta", "te", "gu")

    private fun generic(primary: String) = CurrencyKey(primary, GENERIC_POPUPS)

    private fun currencySymbol(locale: Locale): String = when {
        locale.country == "BD" -> "৳"
        locale.country == "LK" -> "රු"
        else -> when (locale.language) {
            "vi" -> "₫"
            "uk" -> "₴"
            "th" -> "฿"
            "si" -> "රු"
            "ne" -> "रु."
            "mn" -> "₮"
            "lo" -> "₭"
            "ko" -> "￦"
            "km" -> "៛"
            "iw", "he" -> "₪"
            "fa" -> "﷼"
            else -> "$"
        }
    }

    fun forLocale(locale: Locale): CurrencyKey {
        val language = locale.language
        val country = locale.country
        return when {
            country in EURO_COUNTRIES -> EURO
            locale.toString() in EURO_LOCALES -> EURO
            language in setOf("ca", "eu", "lb", "mt") -> EURO
            language in GENERIC_CURRENCY_LANGUAGES -> generic(currencySymbol(locale))
            language == "hy" -> DRAM
            language == "tr" -> LIRA
            language == "ru" -> RUBLE
            country == "LK" || country == "BD" -> generic(currencySymbol(locale))
            country != "IN" && language == "ta" -> generic("௹")
            country == "IN" || language in RUPEE_LANGUAGES -> RUPEE
            country == "GB" -> POUND
            else -> DOLLAR
        }
    }
}
