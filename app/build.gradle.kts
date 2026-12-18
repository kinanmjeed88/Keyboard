import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    // مُحوِّل Compose الخاص بـ Kotlin 2.x (بديل kotlinCompilerExtensionVersion المتقادم)
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    // لا يُطبَّق org.jetbrains.kotlin.android هنا: AGP 9 يوفر Kotlin مدمجاً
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

    buildTypes {
        release {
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
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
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

    // اختبارات الوحدات (Trie والتطبيع العربي — توصية الوثيقة §9)
    testImplementation("junit:junit:4.13.2")

    // اختبارات الأجهزة: فتح الشاشة فعلياً على محاكي — يفشل بأي تعطل عند
    // الفتح (نفس سيناريو المستخدم) ويعيد نص الخطأ عبر سجلات CI.
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test.ext:junit-ktx:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
