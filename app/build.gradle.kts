import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.FileInputStream
import java.util.Properties
import org.gradle.api.GradleException

plugins {
    id("com.android.application")
    // مُحوِّل Compose الخاص بـ Kotlin 2.x (بديل kotlinCompilerExtensionVersion المتقادم)
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    // لا يُطبَّق org.jetbrains.kotlin.android هنا: AGP 9 يوفر Kotlin مدمجاً
}

// ——— توقيع نسخة الإصدار (Release Signing) ———
// يُقرأ التوقيع من متغيرات البيئة أولاً (في CI تأتي من GitHub Secrets:
// KEYSTORE_FILE / KEYSTORE_STORE_PASSWORD / KEYSTORE_KEY_ALIAS /
// KEYSTORE_KEY_PASSWORD)، وإلا من ملف keystore.properties في جذر المشروع
// (محلياً، وهو مستثنى من Git — انظر keystore.properties.example).
// المسارات النسبية في keystore.properties تُحلّ نسبةً إلى جذر المشروع.
// التوقيع الرسمي إلزامي وحصري لبناء release: لا يوجد release غير موقّع إطلاقاً
// (انظر فحص taskGraph أدناه — بدونه يفشل بناء Release فوراً).
val keystoreProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.isFile) {
        FileInputStream(propsFile).use { load(it) }
    }
}

fun signingValue(envName: String, propertyName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propertyName)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("KEYSTORE_FILE", "storeFile")
    ?.let { rootProject.file(it) }
val releaseStorePassword = signingValue("KEYSTORE_STORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("KEYSTORE_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("KEYSTORE_KEY_PASSWORD", "keyPassword")
val hasReleaseSigning = releaseStoreFile?.isFile == true &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

// التوقيع الرسمي إلزامي وحصري: عند تجهيز مخطط التنفيذ (قبل تنفيذ أي مهمة)،
// إن طُلبت مهمة Release ولم تُضبط بيانات التوقيع كاملةً يفشل البناء فوراً.
// بناء Debug واختبارات الوحدة لا تتطلب التوقيع الرسمي (توقيع Debug الافتراضي)
// فتبقى عاملة كالمعتاد محلياً وفي CI.
gradle.taskGraph.whenReady {
    val releaseSigningTasks = setOf(
        "assembleRelease", "bundleRelease", "packageRelease", "installRelease"
    )
    val wantsRelease = allTasks.any { it.name in releaseSigningTasks }
    if (wantsRelease && !hasReleaseSigning) {
        throw GradleException(
            "Release signing is REQUIRED but not configured — unsigned release builds are not allowed. " +
                "Set KEYSTORE_FILE, KEYSTORE_STORE_PASSWORD, KEYSTORE_KEY_ALIAS, KEYSTORE_KEY_PASSWORD " +
                "(GitHub Secrets in CI; locally keystore.properties — see keystore.properties.example)."
        )
    }
}

android {
    namespace = "com.example.smartkeyboard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.smartkeyboard"
        minSdk = 26          // الوثيقة §1: الحد الأدنى Android 8.0 (API 26)
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = releaseStoreFile
                // الملف المُسلَّم من CI بلا امتداد .jks بالضرورة، فنحدّد النوع صراحةً.
                storeType = "PKCS12"
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            // المرحلة الخامسة من الوثيقة §4: R8/ProGuard
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // شاشات الإعدادات بـ Jetpack Compose (القرار المعتمد §1)
    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

// هدف JVM عبر امتداد Kotlin المسجَّل من AGP (نفس نمط nowinandroid المرجعي)
configure<KotlinAndroidProjectExtension> {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    // ——— الاعتماديات الأساسية كما وردت في الوثيقة §7.1 (محدَّثة لأحدث إصدارات ثابتة متوافقة) ———
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Direct AndroidKeyStore AES-256-GCM encryption is implemented in KeystoreVault.kt
    // (replaces deprecated alpha androidx.security:security-crypto).
    // EmojiCompat يُستخدم مباشرة في SmartKeyboardService (فحص جاهزية التحميل
    // قبل إنشاء المنتقي)، وهو من مكتبة emoji2 المنفصلة وغير مكشوفة للمستهلك
    // عبر emojipicker — لذا تُصرَّح الاعتمادية مباشرة بنفس الإصدار.
    implementation("androidx.emoji2:emoji2:1.5.0")
    // خط إيموجي مدمج في التطبيق: إيموجي حديثة تعمل على كل الهواتف دون اتصال
    // ودون الاعتماد على مزوّد خطوط قابل للتنزيل (Google Play services).
    // تضمين هذه المكتبة يُعطّل EmojiCompatInitializer التلقائي، وتُهيأ
    // EmojiCompat يدوياً في SmartKeyboardApp.
    implementation("androidx.emoji2:emoji2-bundled:1.5.0")
    implementation("androidx.emoji2:emoji2-emojipicker:1.5.0")
    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    ksp("androidx.room:room-compiler:2.8.3")

    // ——— اعتمادات داعمة مطلوبة لتشغيل المشروع ———
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")

    // Jetpack Compose لشاشات الإعدادات
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // اختبارات الوحدات (Trie والتطبيع العربي وعميل AI عبر MockWebServer HTTPS)
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    testImplementation("org.json:json:20240303")

    // اختبارات الأجهزة: فتح الشاشة فعلياً على محاكي — يفشل بأي تعطل عند
    // الفتح (نفس سيناريو المستخدم) ويعيد نص الخطأ عبر سجلات CI.
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test.ext:junit-ktx:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
