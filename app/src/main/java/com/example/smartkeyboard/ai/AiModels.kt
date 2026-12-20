package com.example.smartkeyboard.ai

/** AI tasks exposed only from the writing IME and its toolbar. */
sealed class AiTask(val targetLang: String = "") {
    data object Proofread : AiTask()
    data object Reply : AiTask()
    data object ReplyToClipboard : AiTask()
    data object Paraphrase : AiTask()
    data object Shorten : AiTask()
    data object Lengthen : AiTask()
    data object Enrich : AiTask()
    data class ChangeTone(val tone: String) : AiTask(tone)
    data class Translate(
        val language: String,
        val sourceLanguage: String = ""
    ) : AiTask(language)

    fun systemPrompt(): String = when (this) {
        Proofread ->
            "أنت مدقق لغوي محترف. دقق النص إملائياً ونحوياً وعلامات الترقيم باللغة العربية الفصحى أو لغة النص الأصلية. أرجع النص المدقق فقط دون أي شرح أو مقدمات."
        Reply, ReplyToClipboard ->
            "افهم مقصد الرسالة وأجب عن السؤال نفسه بدقة، أو اكتب رداً طبيعياً مناسباً إن كانت رسالة. استخدم لغة النص ونبرته، وقدّم الفكرة أو الحل المطلوب مباشرة. لا تختلق معلومات، ولا تبدأ بشكر عام أو تكرر السؤال. عند الغموض الجوهري فقط اطرح سؤالاً محدداً. أعد الرد وحده."
        Paraphrase ->
            "أعد صياغة النص التالي بأسلوب مختلف مع الحفاظ التام على المعنى والحقائق وبلغة النص الأصلية. أرجع الصياغة فقط دون شرح."
        Shorten ->
            "اختصر النص التالي مع الحفاظ على المعنى الكامل وبلغة النص الأصلية. أرجع النص المختصر فقط دون أي شرح."
        Lengthen ->
            "وسّع النص التالي بوضوح وترابط وبلغة النص الأصلية، وأضف تفاصيل مستمدة من النص فقط دون حشو أو اختلاق حقائق. أرجع النص الموسّع فقط."
        Enrich ->
            "حسّن أسلوب النص التالي ووضوحه وترابطه وبلاغة التعبير مع الحفاظ على المعنى وبلغة النص الأصلية ودون حشو. أرجع النص النهائي فقط."
        is ChangeTone ->
            "غيّر نبرة النص التالي إلى: $tone. حافظ على المعنى والحقائق وبلغة النص الأصلية، وأرجع النص النهائي فقط دون شرح."
        is Translate -> {
            val cleanSource = sourceLanguage.trim()
            if (cleanSource.isNotEmpty() && cleanSource != TranslationPolicy.AUTO_DETECT_SOURCE) {
                "ترجم النص التالي بدقة وأسلوب طبيعي واحترافي من لغة: $cleanSource إلى لغة: $language. أرجع الترجمة فقط دون أي مقدمات."
            } else {
                "ترجم النص التالي بدقة وأسلوب طبيعي واحترافي إلى لغة: $language. أرجع الترجمة فقط دون أي مقدمات."
            }
        }
    }
}

/** AI tools available from the IME toolbar; standalone app features are excluded. */
enum class AiTool(val title: String) {
    PROOFREAD("تدقيق"),
    REPLY("رد على النص"),
    CLIPBOARD_REPLY("رد من الحافظة"),
    PARAPHRASE("إعادة صياغة"),
    SHORTEN("اختصار"),
    LENGTHEN("إطالة"),
    ENRICH("تحسين الأسلوب"),
    TONE("تغيير النبرة"),
    TRANSLATE("ترجمة");

    fun toTask(language: String = ""): AiTask = when (this) {
        PROOFREAD -> AiTask.Proofread
        REPLY -> AiTask.Reply
        CLIPBOARD_REPLY -> AiTask.ReplyToClipboard
        PARAPHRASE -> AiTask.Paraphrase
        SHORTEN -> AiTask.Shorten
        LENGTHEN -> AiTask.Lengthen
        ENRICH -> AiTask.Enrich
        TONE -> AiTask.ChangeTone(language.ifBlank { "احترافية" })
        TRANSLATE -> AiTask.Translate(language.ifBlank { "الإنجليزية" })
    }
}

val TONE_PRESETS = mapOf(
    "احترافية" to "احترافية وواضحة",
    "ودية" to "ودية وطبيعية",
    "رسمية" to "رسمية ومختصرة",
    "تسويقية" to "تسويقية مقنعة دون مبالغة أو ادعاءات",
    "فصيحة مبسطة" to "عربية فصيحة واضحة وبسيطة",
    "مباشرة" to "مباشرة وحاسمة دون فجاجة"
)

/** Stable language codes and their displayed translation targets. */
val TRANSLATE_LANGUAGES = mapOf(
    "AR" to "العربية", "EN" to "الإنجليزية", "TR" to "التركية",
    "FR" to "الفرنسية", "DE" to "الألمانية", "ES" to "الإسبانية",
    "IT" to "الإيطالية", "PT" to "البرتغالية", "RU" to "الروسية",
    "FA" to "الفارسية", "UR" to "الأردية", "ID" to "الإندونيسية",
    "MS" to "الملايوية", "HI" to "الهندية", "ZH" to "الصينية المبسطة",
    "JA" to "اليابانية", "KO" to "الكورية", "NL" to "الهولندية", "SV" to "السويدية"
)
