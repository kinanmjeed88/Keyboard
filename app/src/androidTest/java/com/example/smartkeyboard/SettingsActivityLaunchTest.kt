package com.example.smartkeyboard

import android.content.Context
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.ui.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * اختبار تشغيل فعلي للشاشة الرئيسية على جهاز حقيقي/محاكي (§9).
 *
 * السيناريو المُختبَر هو نفسه سيناريو المستخدم: فتح التطبيق من الأيقونة
 * — أي تعطل عند الإقلاع يُسقط الاختبار ويُعيد نص الخطأ عبر سجلات CI.
 * يغطّي الوضعين الفاتح والداكن (بما فيه مسار خلفية النافذة المفروضة).
 */
@RunWith(AndroidJUnit4::class)
class SettingsActivityLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<SettingsActivity>()

    @Test
    fun launch_showsSetupSectionAndActions() {
        val adjustMode = composeRule.activity.window.attributes.softInputMode and
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_MASK
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, adjustMode)
        composeRule.onNodeWithText("إعدادات الكيبورد الذكي").assertIsDisplayed()
        composeRule.onNodeWithText("إعداد الكيبورد").assertIsDisplayed()
        composeRule.onNodeWithText("تفعيل الكيبورد").assertIsDisplayed()
        composeRule.onNodeWithText("اختيار كلوحة افتراضية").assertIsDisplayed()
        // صف ثيم segmented — موجود في شجرة الدلالات حتى لو أسفل الشاشة
        composeRule.onNodeWithText("تلقائي").assertExists()
        composeRule.onNodeWithText("النسخ الاحتياطي إلى ملف").assertExists()
        composeRule.onNodeWithText("تصدير إلى ملف تختاره…").assertExists()
        composeRule.onNodeWithText("استيراد من ملف تختاره…").assertExists()
    }

    @Test
    fun launch_forcedDarkTheme_survivesRecreate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appSettings = AppSettings(context)
        appSettings.themeMode = "dark"
        try {
            // إعادة الإنشاء = نفس مسار الفتح مع ثيم داكن مفروض على نظام فاتح
            composeRule.activityRule.scenario.recreate()
            composeRule.onNodeWithText("إعداد الكيبورد").assertIsDisplayed()
            composeRule.onNodeWithText("إعدادات الكيبورد الذكي").assertIsDisplayed()
        } finally {
            appSettings.themeMode = "auto"
        }
    }
}
