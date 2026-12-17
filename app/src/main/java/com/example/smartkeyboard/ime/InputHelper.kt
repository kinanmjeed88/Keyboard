package com.example.smartkeyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * أدوات مساعدة لفحص الحقول الحساسة والسياق النصي.
 * — الوثيقة §5 و§9: يجب فحص inputType class والـ variation والـ flags،
 *   وعدم الاكتفاء بمقارنة variation وحده.
 */
object InputHelper {

    /**
     * كشف الحقول الحساسة (كلمات المرور، الحقول المالية/الحساسة).
     * يشمل:
     *  - TYPE_CLASS_TEXT + أنواع variations كلمة المرور
     *  - TYPE_CLASS_NUMBER + NUMBER_VARIATION_PASSWORD
     *  - TYPE_CLASS_NULL مع imeOptions تحمل FLAG_NO_PERSONALIZED_LEARNING
     *  - أي حقل يحمل IME_FLAG_NO_PERSONALIZED_LEARNING (API 26+)
     */
    fun isSensitiveField(info: EditorInfo?): Boolean {
        if (info == null) return false

        val inputType = info.inputType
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

        val noLearningFlag =
            (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0 ||
                (flags and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0 &&
                isLikelyPasswordContext(info)

        return typeSensitive || noLearningFlag
    }

    /**
     * هل يجب تعطيل التعلم والتنبؤ والتخزين في هذا الحقل؟ (§3.5 / §5)
     * أي حساس أو يحمل رفض التعلّم الشخصي.
     */
    fun isLearningBlocked(info: EditorInfo?): Boolean = isSensitiveField(info)

    private fun isLikelyPasswordContext(info: EditorInfo): Boolean {
        val hint = info.hintText?.toString()?.lowercase() ?: return false
        val keywords = listOf("password", "passcode", "pin", "كلمة المرور", "رمز", "باسورد")
        return keywords.any { hint.contains(it) }
    }

    /** الحد الأقصى لسياق النص المُجمع عند عدم وجود تحديد (§3.1) */
    const val CONTEXT_MAX = 2000

    /** استخراج بداية الكلمة الحالية قبل المؤشر (لإدراج الاقتراح) */
    fun wordStartBefore(textBeforeCursor: String): Int {
        var i = textBeforeCursor.length
        while (i > 0) {
            val c = textBeforeCursor[i - 1]
            if (c.isLetterOrDigit() || isArabicDiacritic(c) || c == '\'' || c == '-') i--
            else break
        }
        return i
    }

    private fun isArabicDiacritic(c: Char): Boolean =
        c.code in 0x064B..0x065F || c.code == 0x0670 || c == '\u0640'
}
