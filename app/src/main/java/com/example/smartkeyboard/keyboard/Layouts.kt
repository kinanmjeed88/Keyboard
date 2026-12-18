package com.example.smartkeyboard.keyboard

/** Logical key rows for Arabic, English, numbers and secondary symbols. */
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
        val isSpecial: Boolean = kind != Kind.CHAR && kind != Kind.SPACE,
        val isAccent: Boolean = kind == Kind.ENTER
    )

    // Arabic rows are listed in reading order (right to left on screen).
    private val AR_ROW1 = listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج")
    private val AR_ROW2 = listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك", "ط")
    private val AR_ROW3 = listOf("ذ", "ء", "ؤ", "ر", "ى", "ة", "و", "ز", "ظ", "د")

    private val EN_ROW1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    private val EN_ROW2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    private val EN_ROW3 = listOf("z", "x", "c", "v", "b", "n", "m")

    private val DIGIT_SECONDARIES = mapOf(
        "1" to listOf("!"), "2" to listOf("@"), "3" to listOf("#"),
        "4" to listOf("$"), "5" to listOf("%"), "6" to listOf("^"),
        "7" to listOf("&"), "8" to listOf("*"), "9" to listOf("("),
        "0" to listOf(")")
    )

    private val DIACRITICS = listOf("ً", "ٌ", "ٍ", "َ", "ُ", "ِ", "ّ", "ْ", "ـ")

    private fun arDigits(): List<String> = listOf("١", "٢", "٣", "٤", "٥", "٦", "٧", "٨", "٩", "٠")
    private fun enDigits(): List<String> = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    private fun arSecondaries(letter: String): List<String> = when (letter) {
        "ء" -> listOf("أ", "إ", "ؤ", "ئ")
        "ا" -> listOf("أ", "إ", "آ", "ٱ")
        "ؤ" -> listOf("و", "ء")
        "ئ" -> listOf("ي", "ء")
        "و" -> listOf("ؤ")
        "ي" -> listOf("ئ", "ى")
        "ى" -> listOf("ي")
        "ه" -> listOf("ة")
        "ة" -> listOf("ه")
        "د" -> listOf("ذ")
        "ذ" -> listOf("د")
        "ر" -> listOf("ز")
        "ز" -> listOf("ر", "ژ")
        "س" -> listOf("ش", "ص")
        "ش" -> listOf("س")
        "ص" -> listOf("س", "ض")
        "ض" -> listOf("ص", "ظ")
        "ط" -> listOf("ظ")
        "ظ" -> listOf("ط", "ض")
        "ع" -> listOf("غ")
        "غ" -> listOf("ع")
        "ح" -> listOf("خ")
        "خ" -> listOf("ح")
        "ل" -> listOf("لا", "لآ", "لأ", "لإ")
        else -> emptyList()
    }

    private fun enSecondaries(letter: String): List<String> = when (letter) {
        "a" -> listOf("á", "à", "â", "ä", "ã", "å")
        "e" -> listOf("é", "è", "ê", "ë")
        "i" -> listOf("í", "ì", "î", "ï")
        "o" -> listOf("ó", "ò", "ô", "ö", "õ")
        "u" -> listOf("ú", "ù", "û", "ü")
        "y" -> listOf("ý", "ÿ")
        "c" -> listOf("ç")
        "n" -> listOf("ñ")
        "s" -> listOf("ß")
        else -> emptyList()
    }

    private fun symbolSecondaries(symbol: String, lang: String): List<String> = when (symbol) {
        "!" -> listOf("¡", "？")
        "?" -> listOf("！", "؟")
        "؟" -> listOf("?", "！")
        "." -> listOf("…", "•")
        "," -> listOf("،", ";")
        "،" -> listOf(",", "؛")
        ";" -> listOf("؛", ":")
        "؛" -> listOf(";", "،")
        "(" -> listOf("[", "{")
        ")" -> listOf("]", "}")
        "[" -> listOf("(", "{")
        "]" -> listOf(")", "}")
        "-" -> listOf("—", "–", "_")
        "_" -> listOf("-", "—")
        "+" -> listOf("±", "=")
        "=" -> listOf("≠", "+")
        "/" -> listOf("\\", "÷")
        "\\" -> listOf("/", "÷")
        else -> if (lang == LANG_AR && symbol == ":") listOf("؛") else emptyList()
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
        enterLabel: String = "↵"
    ): List<List<KeyDef>> {
        val rows = mutableListOf<List<KeyDef>>()
        if (showNumberRow) {
            val digits = if (arabicNumerals) arDigits() else enDigits()
            rows += digits.mapIndexed { index, digit ->
                val asciiDigit = if (index == 9) "0" else (index + 1).toString()
                KeyDef(
                    id = "num_$index",
                    label = digit,
                    output = digit,
                    secondaries = DIGIT_SECONDARIES[asciiDigit].orEmpty()
                )
            }
        }
        rows += if (pageLetters) {
            letterRows(lang, shift || capsLock, capsLock)
        } else {
            symbolRows(lang)
        }
        rows += bottomRow(lang, pageLetters, arabicNumerals, enterLabel.ifBlank { "↵" })
        return rows
    }

    private fun letterRows(lang: String, shift: Boolean, capsLock: Boolean): List<List<KeyDef>> {
        return if (lang == LANG_AR) {
            listOf(
                AR_ROW1.map { charKey(it, arSecondaries(it)) },
                AR_ROW2.map { charKey(it, arSecondaries(it)) },
                AR_ROW3.map { charKey(it, arSecondaries(it)) } + backspace()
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

    private fun charKey(label: String, secondaries: List<String> = emptyList()): KeyDef =
        KeyDef(id = "k_$label", label = label, output = label, secondaries = secondaries)

    private fun englishCharKey(label: String, shift: Boolean): KeyDef {
        val displayed = if (shift) label.uppercase() else label
        val secondaries = enSecondaries(label).map { if (shift) it.uppercase() else it }
        return charKey(displayed, secondaries)
    }

    private fun symbolRows(lang: String): List<List<KeyDef>> {
        val row1 = listOf("!", "@", "#", "$", "%", "^", "&", "*", "(", ")")
        val row2 = listOf("-", "_", "=", "+", "[", "]", "{", "}")
        val row3 = if (lang == LANG_AR) {
            listOf("؛", "،", "؟", "<", ">", "/", ":", "'", "\"")
        } else {
            listOf("`", "~", "<", ">", "/", "?", ";", "'", "\"")
        }
        return listOf(
            row1.map { charKey(it, symbolSecondaries(it, lang)) },
            row2.map { charKey(it, symbolSecondaries(it, lang)) },
            row3.map { charKey(it, symbolSecondaries(it, lang)) } + backspace()
        )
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
        return listOf(
            KeyDef("page", pageLabel, Kind.SWITCH_PAGE, weight = 1.5f),
            KeyDef("comma", comma, secondaries = symbolSecondaries(comma, lang)),
            KeyDef("lang", "◎", Kind.SWITCH_LANGUAGE, weight = 1.2f),
            KeyDef(
                "space", spaceLabel, Kind.SPACE, output = " ", weight = 4f,
                secondaries = if (lang == LANG_AR) DIACRITICS else emptyList()
            ),
            KeyDef("period", ".", secondaries = symbolSecondaries(".", lang)),
            // Enter has no secondary output: its action must always be resolved
            // from EditorInfo rather than bypassed by a popup.
            KeyDef("enter", enterLabel, Kind.ENTER, weight = 1.5f)
        )
    }
}
