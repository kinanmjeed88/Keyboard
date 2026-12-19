package com.example.smartkeyboard

import android.app.Application
import androidx.emoji2.bundled.BundledEmojiCompatConfig
import androidx.emoji2.text.EmojiCompat

/**
 * يهيئ EmojiCompat بالخط المدمج في التطبيق (لا القابل للتنزيل):
 * إيموجي حديثة ملوّنة تعمل دون اتصال وعلى كل الهواتف، بما فيها التي
 * بلا خدمات Google Play. تضمين emoji2-bundled يُعطّل التهيئة التلقائية،
 * لذا تُستدعى [EmojiCompat.init] هنا — أبكر نقطة في دورة حياة العملية،
 * قبل إنشاء أي EmojiPickerView.
 */
class SmartKeyboardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EmojiCompat.init(BundledEmojiCompatConfig(this))
    }
}
