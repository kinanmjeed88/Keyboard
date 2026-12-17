package com.example.smartkeyboard.keyboard

/**
 * تعريفات صفوف لوحة المفاتيح — العربية والإنجليزية وصف الأرقام والرموز.
 * تطبيق المتطلبات §3.12 (صف أرقام ثابت) و§3.13 (تبديل اللغة والحروف الثانوية).
 */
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
        /** خيارات الضغط المطول (حروف ثانوية وهمزات — §3.13) */
        val secondaries: List<String> = emptyList(),
        /** مفتاح خاص يُلوَّن بلون مختلف */
        val isSpecial: Boolean = kind != Kind.CHAR && kind != Kind.SPACE,
        val isAccent: Boolean = kind == Kind.ENTER
    )

    // ————————————————— العربي —————————————————

    private val AR_ROW1 = listOf("ض", "ص", "ث", "ق", "ف", "غ", "ع", "ه", "خ", "ح", "ج")
    private val AR_ROW2 = listOf("ش", "س", "ي", "ب", "ل", "ا", "ت", "ن", "م", "ك", "ط")
    private val AR_ROW3 = listOf("ذ", "ء", "ؤ", "ر", "ى", "ة", "و", "ز", "ظ", "د")

    /** الحروف الثانوية والهمزات عبر الضغط المطول (§3.13) */
    private fun arSecondaries(letter: String): List<String> = when (letter) {
        "ا" -> listOf("أ", "إ", "آ", "ٱ", "ـ")
        "و" -> listOf("ؤ")
        "ي" -> listOf("ئ", "ى")
        "ه" -> listOf("ة")
        "د" -> listOf("ذ")
        "ت" -> listOf("ـّ")
        "ز" -> listOf("ـْ")
        "ل" -> listOf("لا", "لآ", "لأ", "لإ")
        else -> emptyList()
    }

    // ————————————————— الإنكليزي —————————————————

    private val EN_ROW1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    private val EN_ROW2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    private val EN_ROW3 = listOf("z", "x", "c", "v", "b", "n", "m")

    /** رموز صف الأرقام عند الضغط المطول (§3.12) */
    private val DIGIT_SECONDARIES = mapOf(
        "1" to listOf("!"), "2" to listOf("@"), "3" to listOf("#"),
        "4" to listOf("$"), "5" to listOf("%"), "6" to listOf("^"),
        "7" to listOf("&"), "8" to listOf("*"), "9" to listOf("("),
        "0" to listOf(")")
    )

    private fun arDigits(): List<String> =
        listOf("١", "٢", "٣", "٤", "٥", "٦", "٧", "٨", "٩", "٠")

    private fun enDigits(): List<String> =
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    /** تحويل رقم ASCII إلى نسقه العربي-الهندي عند تفعيل نسق ١٢٣ (§3.12) */
    fun toArabicIndic(text: String): String = buildString {
        for (c in text) {
            append(
                when (c) {
                    in '0'..'9' -> '٠' + (c - '0')
                    else -> c
                }
            )
        }
    }

    // ————————————————— البناء —————————————————

    /**
     * بناء صفوف الكيبورد الحالية.
     * @param pageLetters false = صفحة الرموز (زر 123/ABC)
     * @param shift حالة shift للإنكليزية (الحروف الكبيرة)
     */
    fun buildRows(
        lang: String,
        pageLetters: Boolean,
        showNumberRow: Boolean,
        arabicNumerals: Boolean,
        shift: Boolean
    ): List<List<KeyDef>> {
        val rows = mutableListOf<List<KeyDef>>()

        // صف الأرقام الثابت أعلى الحروف (§3.12)
        if (showNumberRow) {
            val digits = if (lang == LANG_AR && arabicNumerals) arDigits() else enDigits()
            rows += digits.mapIndexed { i, d ->
                KeyDef(
                    id = "num_$i",
                    label = d,
                    output = d,
                    // رموز مساندة (!@#…) لكلا نسقي الأرقام
                    secondaries = DIGIT_SECONDARIES[((i + 1) % 10).toString()] ?: emptyList()
                )
            }
        }

        if (pageLetters) {
            rows += letterRows(lang, shift)
        } else {
            rows += symbolRows(lang)
        }

        // الصف السفلي: أدوات + مسافة + أدوات (§3.13 التبديل، §3.6 الإيموجي، §3.11 الصوت)
        rows += bottomRow(lang, pageLetters, arabicNumerals)
        return rows
    }

    private fun letterRows(lang: String, shift: Boolean): List<List<KeyDef>> {
        return if (lang == LANG_AR) {
            listOf(
                AR_ROW1.map { charKey(it, arSecondaries(it)) },
                AR_ROW2.map { charKey(it, arSecondaries(it)) },
                AR_ROW3.map { charKey(it, arSecondaries(it)) } +
                    KeyDef("backspace", "⌫", Kind.BACKSPACE, weight = 1.6f, isSpecial = true)
            )
        } else {
            listOf(
                EN_ROW1.map { charKey(if (shift) it.uppercase() else it) },
                EN_ROW2.map { charKey(if (shift) it.uppercase() else it) },
                listOf(
                    KeyDef(
                        "shift", "⇧", Kind.SHIFT,
                        weight = 1.6f, isSpecial = true
                    )
                ) + EN_ROW3.map { charKey(if (shift) it.uppercase() else it) } +
                    KeyDef("backspace", "⌫", Kind.BACKSPACE, weight = 1.6f, isSpecial = true)
            )
        }
    }

    private fun charKey(label: String, secondaries: List<String> = emptyList()): KeyDef =
        KeyDef(id = "k_$label", label = label, output = label, secondaries = secondaries)

    private fun symbolRows(lang: String): List<List<KeyDef>> {
        val row1 = listOf("!", "@", "#", "$", "%", "^", "&", "*", "(", ")")
        val row2 = listOf("-", "_", "=", "+", "[", "]", "{", "}")
        val row3 = if (lang == LANG_AR) {
            listOf("؛", "،", "؟", "<", ">", "/", ":", "'", "\"")
        } else {
            listOf("`", "~", "<", ">", "/", "?", ";", "'", "\"")
        }
        return listOf(
            row1.map { charKey(it) },
            row2.map { charKey(it) },
            row3.map { charKey(it) } +
                KeyDef("backspace", "⌫", Kind.BACKSPACE, weight = 1.6f, isSpecial = true)
        )
    }

    private fun bottomRow(lang: String, pageLetters: Boolean, arabicNumerals: Boolean): List<KeyDef> {
        val pageLabel = if (pageLetters) {
            if (arabicNumerals) "١٢٣" else "123"
        } else {
            if (lang == LANG_AR) "أبج" else "ABC"
        }
        val comma = if (lang == LANG_AR) "،" else ","
        val spaceLabel = if (lang == LANG_AR) "العربية" else "English"
        return listOf(
            KeyDef("page", pageLabel, Kind.SWITCH_PAGE, weight = 1.4f, isSpecial = true),
            KeyDef("comma", comma, output = comma, weight = 1.1f),
            KeyDef("space", spaceLabel, Kind.SPACE, output = " ", weight = 5f),
            KeyDef("period", ".", output = ".", weight = 1.1f),
            KeyDef(
                "lang",
                "🌐",
                Kind.SWITCH_LANGUAGE, weight = 1.4f, isSpecial = true
            ),
            KeyDef("emoji", "☺", Kind.EMOJI, weight = 1.3f, isSpecial = true),
            KeyDef("mic", "🎤", Kind.MIC, weight = 1.3f, isSpecial = true),
            KeyDef("enter", "→", Kind.ENTER, weight = 1.6f, isSpecial = true, isAccent = true)
        )
    }
}
