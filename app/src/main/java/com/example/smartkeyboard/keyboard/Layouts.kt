package com.example.smartkeyboard.keyboard

/** Logical key rows for Arabic, English, numbers and the two reference symbol pages. */
object Layouts {
    const val LANG_AR = "ar"
    const val LANG_EN = "en"

    enum class Kind {
        CHAR, SPACE, BACKSPACE, ENTER, SHIFT,
        SWITCH_LANGUAGE, SWITCH_PAGE, EMOJI, MIC
    }

    data class KeyDef(
        val id: String,
        val label: String,
        val kind: Kind = Kind.CHAR,
        val output: String = label,
        val weight: Float = 1f,
        val secondaries: List<String> = emptyList(),
        /** Optional display labels when the reference uses label|output (ligatures/tatweel). */
        val secondaryLabels: List<String> = emptyList(),
        /** Zero chooses a bounded default; positive values reproduce the requested column count. */
        val secondaryColumns: Int = 0,
        val isSpecial: Boolean = kind != Kind.CHAR && kind != Kind.SPACE,
        val isAccent: Boolean = kind == Kind.ENTER
    ) {
        fun secondaryLabel(index: Int): String =
            secondaryLabels.getOrNull(index) ?: secondaries.getOrNull(index).orEmpty()
    }

    // Arabic 101 physical key order, left to right: Q=ض, W=ص, E=ث, …
    private val AR_ROW1 = listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج")
    private val AR_ROW2 = listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك", "ط")
    private val AR_ROW3 = listOf("ذ", "ء", "ؤ", "ر", "ى", "ة", "و", "ز", "ظ", "د")

    private val EN_ROW1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    private val EN_ROW2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    private val EN_ROW3 = listOf("z", "x", "c", "v", "b", "n", "m")

    /**
     * Letter rows grouped per language (Arabic, then English) — the single source of truth
     * for keyboard-neighbour calculations in typo-tolerant suggestions.
     */
    internal val letterNeighborRowGroups: List<List<List<String>>> = listOf(
        listOf(AR_ROW1, AR_ROW2, AR_ROW3),
        listOf(EN_ROW1, EN_ROW2, EN_ROW3)
    )

    // LocaleKeyboardInfos.numbersPopupKeys in the supplied APK, in digit order 1…9,0.
    private val NUMBER_SECONDARIES = listOf(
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
    )

    // Reference assets/language_key_texts/ar.txt: punctuation, in its fixed seven-column order.
    private val AR_DIACRITICS = listOf(
        "ٕ", "ٔ", "ْ", "ٍ", "ٌ", "ً", "ّ", "ٖ", "ٰ", "ٓ", "ِ", "ُ", "َ", "ـ"
    )
    private val AR_DIACRITIC_LABELS = AR_DIACRITICS.mapIndexed { index, value ->
        if (index == AR_DIACRITICS.lastIndex) "\u0640\u0640\u0640" else value
    }

    // LatinIME's default punctuation popup used by the reference English key texts.
    private val EN_PUNCTUATION = listOf(
        ",", "?", "!", "#", ")", "(", "/", ";",
        "'", "@", ":", "-", "\"", "+", "%", "&"
    )

    private fun arDigits(): List<String> = listOf("١", "٢", "٣", "٤", "٥", "٦", "٧", "٨", "٩", "٠")
    private fun enDigits(): List<String> = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    // الحركات الأساسية لمن لا بديل حرفيًا له: تُخرَج ملحوقة بالحرف نفسه (حرف + حركة).
    private val AR_HARAKAT = listOf(
        "\u064e", "\u064f", "\u0650", "\u064b", "\u064c", "\u064d", "\u0652", "\u0651"
    )

    /** Outputs from the reference Arabic popup-key table, not approximate neighboring letters. */
    private fun arSecondaries(letter: String): List<String> = when (letter) {
        "ق" -> listOf("ڨ")
        "ف" -> listOf("ڤ", "ڢ", "ڥ")
        "ه" -> listOf("ه\u200D")
        "ج" -> listOf("چ")
        "ش" -> listOf("ڜ")
        "ي" -> listOf("ئ", "ى")
        "ب" -> listOf("پ")
        "ل" -> listOf("لا", "لأ", "لإ", "لآ")
        "ا" -> listOf("آ", "ء", "أ", "إ", "ٱ")
        "ك" -> listOf("گ", "ک")
        "ى" -> listOf("ئ")
        "ز" -> listOf("ژ")
        "و" -> listOf("ؤ")
        else -> AR_HARAKAT.map { letter + it }
    }

    private fun arSecondaryLabels(letter: String): List<String> = when (letter) {
        "ه" -> listOf("ﻫ")
        "ل" -> listOf("ﻻ", "ﻷ", "ﻹ", "ﻵ")
        else -> emptyList()
    }

    /** Reference assets/language_key_texts/en.txt. */
    private fun enSecondaries(letter: String): List<String> = when (letter) {
        "a" -> listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā")
        "e" -> listOf("é", "è", "ê", "ë", "ē")
        "i" -> listOf("í", "î", "ï", "ī", "ì")
        "o" -> listOf("ó", "ô", "ö", "ò", "œ", "ø", "ō", "õ")
        "u" -> listOf("ú", "û", "ü", "ù", "ū")
        "s" -> listOf("ß")
        "n" -> listOf("ñ")
        "c" -> listOf("ç")
        else -> emptyList()
    }

    fun toArabicIndic(text: String): String = buildString {
        for (c in text) append(if (c in '0'..'9') '٠' + (c - '0') else c)
    }

    fun buildRows(
        lang: String,
        pageLetters: Boolean,
        showNumberRow: Boolean,
        arabicNumerals: Boolean,
        shift: Boolean,
        capsLock: Boolean = false,
        enterLabel: String = "↵",
        symbolsShifted: Boolean = false,
        currency: CurrencyPolicy.CurrencyKey = CurrencyPolicy.DOLLAR
    ): List<List<KeyDef>> {
        val rows = mutableListOf<List<KeyDef>>()
        if (showNumberRow) {
            val westernDigits = enDigits()
            val arabicDigits = arDigits()
            val digits = if (arabicNumerals) arabicDigits else westernDigits
            // ar.txt supplies [number_row]. When its localized-row setting changes,
            // the APK prepends the previous row's label to each digit's popups.
            val previousDigits = if (arabicNumerals) westernDigits else arabicDigits
            rows += digits.mapIndexed { index, digit ->
                val referencePopups = NUMBER_SECONDARIES[index]
                KeyDef(
                    id = "num_$index",
                    label = digit,
                    output = digit,
                    secondaries = if (lang == LANG_AR) {
                        listOf(previousDigits[index]) + referencePopups
                    } else {
                        referencePopups
                    }
                )
            }
        }
        rows += if (pageLetters) {
            letterRows(lang, shift || capsLock, capsLock)
        } else {
            symbolRows(lang, arabicNumerals, symbolsShifted, currency)
        }
        rows += bottomRow(lang, pageLetters, arabicNumerals, enterLabel.ifBlank { "↵" })
        return rows
    }

    private fun letterRows(lang: String, shift: Boolean, capsLock: Boolean): List<List<KeyDef>> {
        return if (lang == LANG_AR) {
            listOf(
                AR_ROW1.map { arabicCharKey(it) },
                AR_ROW2.map { arabicCharKey(it) },
                AR_ROW3.map { arabicCharKey(it) } + backspace()
            )
        } else {
            listOf(
                EN_ROW1.map { englishCharKey(it, shift) },
                EN_ROW2.map { englishCharKey(it, shift) },
                listOf(
                    KeyDef(
                        "shift", if (capsLock) "⇪" else "⇧", Kind.SHIFT,
                        weight = 1.6f, isSpecial = true, isAccent = shift
                    )
                ) + EN_ROW3.map { englishCharKey(it, shift) } + backspace()
            )
        }
    }

    private fun backspace() = KeyDef(
        "backspace", "⌫", Kind.BACKSPACE, weight = 1.78f, isSpecial = true
    )

    private fun charKey(
        label: String,
        secondaries: List<String> = emptyList(),
        secondaryLabels: List<String> = emptyList(),
        secondaryColumns: Int = 0,
        output: String = label
    ): KeyDef = KeyDef(
        id = "k_$label", label = label, output = output, secondaries = secondaries,
        secondaryLabels = secondaryLabels, secondaryColumns = secondaryColumns
    )

    private fun arabicCharKey(label: String): KeyDef = charKey(
        label,
        arSecondaries(label),
        arSecondaryLabels(label),
        if (label == "ا") 5 else 0
    )

    private fun englishCharKey(label: String, shift: Boolean): KeyDef {
        val displayed = if (shift) label.uppercase() else label
        val secondaries = enSecondaries(label).map { if (shift) it.uppercase() else it }
        return charKey(displayed, secondaries)
    }

    private fun symbol(
        label: String,
        secondaries: List<String> = emptyList(),
        secondaryLabels: List<String> = emptyList(),
        secondaryColumns: Int = 0
    ): KeyDef = charKey(label, secondaries, secondaryLabels, secondaryColumns)

    private fun generalSymbolRows(
        currency: CurrencyPolicy.CurrencyKey
    ): List<List<KeyDef>> = listOf(
        listOf(
            symbol("%", listOf("‰")), symbol("\\"), symbol("/"), symbol("|"), symbol("="),
            symbol("["), symbol("]"), symbol("<"), symbol(">"), symbol("{"), symbol("}")
        ),
        listOf(
            symbol("@"), symbol("#"), symbol(currency.primary, currency.popups),
            symbol("_", listOf("%", "‰")), symbol("&"),
            symbol("-", listOf("–", "—", "·")), symbol("+", listOf("±")),
            symbol("(", listOf("<", "{", "[")), symbol(")", listOf(">", "}", "]"))
        ),
        listOf(
            symbol("*", listOf("†", "‡", "★")),
            // LocaleKeyboardInfos supplies these defaults when en.txt has no explicit entry.
            symbol("\"", listOf("„", "“", "”", "«", "»"), secondaryColumns = 5),
            symbol("'", listOf("‚", "‘", "’", "‹", "›"), secondaryColumns = 5),
            symbol(":"), symbol(";"), symbol("!", listOf("¡")), symbol("?", listOf("¿"))
        )
    )

    private fun arabicSymbolRows(
        currency: CurrencyPolicy.CurrencyKey
    ): List<List<KeyDef>> = listOf(
        listOf(
            symbol("٪", listOf("%", "‰")), symbol("\\"), symbol("/"), symbol("|"), symbol("="),
            symbol("["), symbol("]"), symbol("<"), symbol(">"),
            symbol("﴾", listOf("{")), symbol("﴿", listOf("{"))
        ),
        listOf(
            symbol("٬", listOf("@")), symbol("٫", listOf("#")),
            symbol(currency.primary, currency.popups),
            symbol("_", listOf("٪", "%", "‰")), symbol("&"),
            symbol("-", listOf("–", "—", "·")), symbol("+", listOf("±")),
            symbol("(", listOf("﴾", "<", "{", "[")),
            symbol(")", listOf("﴿", ">", "}", "]"))
        ),
        listOf(
            symbol("*", listOf("٭", "★", "†", "‡")),
            symbol("«", listOf("„", "“", "”"), secondaryColumns = 3),
            symbol("»", listOf("‚", "‘", "’", "‹", "›"), secondaryColumns = 5),
            symbol(":"), symbol("؛", listOf(";")),
            symbol("!", listOf("¡")), symbol("؟", listOf("?", "¿"))
        )
    )

    private fun shiftedSymbolRows(
        currency: CurrencyPolicy.CurrencyKey
    ): List<List<KeyDef>> = listOf(
        listOf(
            symbol("~"), symbol("`"), symbol("|"),
            symbol("•", listOf("♪", "♥", "♠", "♦", "♣")),
            symbol("√"), symbol("π", listOf("Π")), symbol("÷"), symbol("×"),
            symbol("¶", listOf("§")), symbol("∆")
        ),
        listOf(
            symbol(currency.popups[0]), symbol(currency.popups[1]),
            symbol(currency.popups[2]), symbol(currency.popups[3]),
            symbol("^", listOf("↑", "↓", "←", "→")),
            symbol("°", listOf("′", "″")),
            symbol("=", listOf("≠", "≈", "∞")), symbol("{"), symbol("}")
        ),
        listOf(
            symbol("\\"), symbol("/"), symbol("©"), symbol("®"), symbol("™"),
            symbol("%"), symbol("["), symbol("]")
        )
    )

    private fun symbolRows(
        lang: String,
        arabicNumerals: Boolean,
        shifted: Boolean,
        currency: CurrencyPolicy.CurrencyKey
    ): List<List<KeyDef>> {
        val source = when {
            shifted -> shiftedSymbolRows(currency)
            lang == LANG_AR -> arabicSymbolRows(currency)
            else -> generalSymbolRows(currency)
        }
        return source.mapIndexed { index, row ->
            if (index != 2) row else {
                val shiftLabel = if (!shifted) "= \\ <" else {
                    if (arabicNumerals) "٣٢١" else "123"
                }
                listOf(
                    KeyDef(
                        "symbols_shift", shiftLabel, Kind.SHIFT,
                        weight = 1.5f, isSpecial = true, isAccent = shifted
                    )
                ) + row + backspace()
            }
        }
    }

    private fun bottomRow(
        lang: String,
        pageLetters: Boolean,
        arabicNumerals: Boolean,
        enterLabel: String
    ): List<KeyDef> {
        val pageLabel = if (pageLetters) {
            if (arabicNumerals) "١٢٣" else "123"
        } else {
            if (lang == LANG_AR) "أبج" else "ABC"
        }
        val comma = if (lang == LANG_AR) "،" else ","
        val spaceLabel = if (lang == LANG_AR) "العربية" else "English"
        val periodSecondaries = when {
            !pageLetters -> listOf("…")
            lang == LANG_AR -> AR_DIACRITICS
            else -> EN_PUNCTUATION
        }
        val periodLabels = if (pageLetters && lang == LANG_AR) AR_DIACRITIC_LABELS else emptyList()
        val periodColumns = when {
            !pageLetters -> 1
            lang == LANG_AR -> 7
            else -> 8
        }
        return listOf(
            KeyDef("page", pageLabel, Kind.SWITCH_PAGE, weight = 1.5f),
            KeyDef("comma", comma),
            KeyDef("lang", "◎", Kind.SWITCH_LANGUAGE, weight = 1.2f),
            KeyDef("space", spaceLabel, Kind.SPACE, output = " ", weight = 4f),
            KeyDef(
                "period", ".", secondaries = periodSecondaries,
                secondaryLabels = periodLabels, secondaryColumns = periodColumns
            ),
            // Enter always resolves its action from EditorInfo, never through a text popup.
            KeyDef("enter", enterLabel, Kind.ENTER, weight = 1.5f)
        )
    }
}
