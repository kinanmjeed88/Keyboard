package com.example.smartkeyboard.ai

/**
 * نماذج مهام الذكاء الاصطناعي وبرومبتاتها — الوثيقة §8.2
 * (مع أداة الاختصار والإثراء كمسارين منفصلين §3.3، والترجمة §3.4).
 */
sealed class AiTask(val targetLang: String = "") {
    data object Proofread : AiTask()
    data object Reply : AiTask()
    data object ReplyToClipboard : AiTask()
    data object Shorten : AiTask()
    data object Enrich : AiTask()
    data class Translate(val language: String) : AiTask(language)

    fun systemPrompt(): String = when (this) {
        Proofread ->
            "أنت مدقق لغوي محترف. دقق النص إملائياً ونحوياً وعلامات الترقيم باللغة العربية الفصحى أو لغة النص الأصلية. أرجع النص المدقق فقط دون أي شرح أو مقدمات."
        Reply, ReplyToClipboard ->
            "افهم مقصد الرسالة وأجب عن السؤال نفسه بدقة، أو اكتب رداً طبيعياً مناسباً إن كانت رسالة. استخدم لغة النص ونبرته، وقدّم الفكرة أو الحل المطلوب مباشرة. لا تختلق معلومات، ولا تبدأ بشكر عام أو تكرر السؤال. عند الغموض الجوهري فقط اطرح سؤالاً محدداً. أعد الرد وحده."
        Shorten ->
            "اختصر النص التالي مع الحفاظ على المعنى الكامل بأسلوب عربي فصيح ومتماسك. أرجع النص المختصر فقط دون أي شرح."
        Enrich ->
            "أعد صياغة النص التالي وأثره ليكون أكثر احترافية وبلاغة وترابطاً باللغة العربية الفصحى دون حشو أو تغيير المعنى. أرجع النص النهائي فقط."
        is Translate ->
            "ترجم النص التالي بدقة وأسلوب طبيعي واحترافي إلى لغة: $language. أرجع الترجمة فقط دون أي مقدمات."
    }
}

/** أداة ذكاء اصطناعي من شريط الأدوات — §3.1–3.4 */
enum class AiTool(val title: String) {
    PROOFREAD("تدقيق"),
    REPLY("رد ذكي"),
    SHORTEN("اختصار"),
    ENRICH("إثراء"),
    TRANSLATE("ترجمة");

    fun toTask(language: String = ""): AiTask = when (this) {
        PROOFREAD -> AiTask.Proofread
        REPLY -> AiTask.Reply
        SHORTEN -> AiTask.Shorten
        ENRICH -> AiTask.Enrich
        TRANSLATE -> AiTask.Translate(language.ifBlank { "الإنجليزية" })
    }
}

/** Stable language codes and their displayed translation targets. */
val TRANSLATE_LANGUAGES = mapOf(
    "AR" to "العربية", "EN" to "الإنجليزية", "TR" to "التركية",
    "FR" to "الفرنسية", "DE" to "الألمانية", "ES" to "الإسبانية",
    "IT" to "الإيطالية", "PT" to "البرتغالية", "RU" to "الروسية",
    "FA" to "الفارسية", "UR" to "الأردية", "ID" to "الإندونيسية",
    "MS" to "الملايوية", "HI" to "الهندية", "ZH" to "الصينية المبسطة",
    "JA" to "اليابانية", "KO" to "الكورية", "NL" to "الهولندية", "SV" to "السويدية"
)
