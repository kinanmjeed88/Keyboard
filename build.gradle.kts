// ملف البناء الجذري — إصدارات متوافقة ومُتحقَّقاً منها معاً
// (مطابقة لحزمة nowinandroid المرجعية: AGP 9.3.2 + Kotlin 2.3.0 + KSP 2.3.4)
// ملاحظة: AGP 9 يتضمن Kotlin مدمجاً، لذا لا يُطبَّق plugin org.jetbrains.kotlin.android يدوياً.
plugins {
    id("com.android.application") version "9.3.2" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.0" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.0" apply false
    id("com.google.devtools.ksp") version "2.3.4" apply false
}
