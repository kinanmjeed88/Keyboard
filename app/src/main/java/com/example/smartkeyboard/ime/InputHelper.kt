package com.example.smartkeyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/**
 * Editor and privacy decisions are kept separate: a password field is not the
 * same thing as an editor that merely declines suggestions or personalized
 * learning. Unknown metadata fails closed for reading and learning, never for
 * the user's ordinary typing.
 */
object InputHelper {
    data class Policy(
        val sensitive: Boolean = true,
        val learningBlocked: Boolean = true,
        val suggestionsBlocked: Boolean = true,
        val clipboardBlocked: Boolean = true,
        val manualAiBlocked: Boolean = true,
        val automaticAiBlocked: Boolean = true
    )

    fun evaluate(inputType: Int?, imeOptions: Int?, hintText: String?): Policy {
        if (inputType == null || imeOptions == null) return Policy()

        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val flags = inputType and InputType.TYPE_MASK_FLAGS
        val typeSensitive = when (cls) {
            InputType.TYPE_CLASS_TEXT -> when (variation) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> true
                else -> false
            }
            InputType.TYPE_CLASS_NUMBER ->
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }

        val noPersonalizedLearning =
            (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        val noSuggestions = cls == InputType.TYPE_CLASS_TEXT &&
            (flags and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        // A hint is only a supporting signal. NO_SUGGESTIONS by itself is not
        // evidence that the contents are secret.
        val passwordHint = noSuggestions && looksLikePasswordHint(hintText)
        val sensitive = typeSensitive || passwordHint

        return Policy(
            sensitive = sensitive,
            // The platform flag prevents updating personalized data; it does
            // not declare the field secret or forbid using an existing dictionary.
            learningBlocked = sensitive || noPersonalizedLearning,
            suggestionsBlocked = sensitive || noSuggestions,
            clipboardBlocked = sensitive,
            // Manual AI is an explicit user action and remains available in a
            // non-secret NO_SUGGESTIONS editor. Automatic AI is more restrictive.
            manualAiBlocked = sensitive,
            automaticAiBlocked = sensitive || noSuggestions || noPersonalizedLearning
        )
    }

    fun policy(info: EditorInfo?): Policy {
        if (info == null) return Policy()
        return evaluate(info.inputType, info.imeOptions, info.hintText?.toString())
    }

    fun isSensitiveField(info: EditorInfo?): Boolean = policy(info).sensitive
    fun isLearningBlocked(info: EditorInfo?): Boolean = policy(info).learningBlocked
    fun isSuggestionsBlocked(info: EditorInfo?): Boolean = policy(info).suggestionsBlocked
    fun isClipboardBlocked(info: EditorInfo?): Boolean = policy(info).clipboardBlocked
    fun isManualAiBlocked(info: EditorInfo?): Boolean = policy(info).manualAiBlocked
    fun isAutomaticAiBlocked(info: EditorInfo?): Boolean = policy(info).automaticAiBlocked

    private fun looksLikePasswordHint(hintText: String?): Boolean {
        val hint = hintText?.lowercase()?.trim().orEmpty()
        if (hint.isEmpty()) return false
        if (sensitiveHintPhrases.any { hint.contains(it) }) return true
        val tokens = hint.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        return tokens.any { it in sensitiveHintTokens }
    }

    private val sensitiveHintPhrases = listOf(
        "كلمة المرور",
        "كلمه المرور",
        "الرقم السري",
        "رقم البطاقة",
        "رقم البطاقه",
        "رمز التحقق",
        "كود التحقق",
        "رمز الأمان",
        "رمز الامان",
        "تاريخ الانتهاء",
        "card number",
        "security code",
        "verification code",
        "one-time password",
        "one time password",
        "account number"
    )

    private val sensitiveHintTokens = setOf(
        "password", "passcode", "passwd", "pwd", "pin",
        "otp", "cvv", "cvc", "ccv", "iban", "card", "credit", "debit",
        "cardnumber", "pan", "routing", "swift", "ssn", "totp", "mfa", "2fa",
        "باسورد", "رمز", "الرمز", "ايبان", "آيبان", "البطاقة", "البطاقه"
    )

    const val CONTEXT_MAX = 2000

    /** Returns the current word prefix, or null when the editor cannot be read. */
    fun currentPrefix(connection: InputConnection?): String? {
        val before = connection?.getTextBeforeCursor(CONTEXT_MAX, 0)?.toString() ?: return null
        return before.substring(wordStartBefore(before))
    }

    /** استخراج بداية الكلمة الحالية قبل المؤشر (لإدراج الاقتراح). */
    fun wordStartBefore(textBeforeCursor: String): Int {
        var i = textBeforeCursor.length
        while (i > 0) {
            val c = textBeforeCursor[i - 1]
            if (c.isLetterOrDigit() || isArabicDiacritic(c) || c == '\'' || c == '-' || c == '’') i--
            else break
        }
        return i
    }

    private fun isArabicDiacritic(c: Char): Boolean =
        c.code in 0x0610..0x061A || c.code in 0x064B..0x065F ||
            c.code == 0x0670 || c.code in 0x06D6..0x06ED || c == '\u0640'
}
