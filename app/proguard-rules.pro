# قواعد R8/ProGuard — المرحلة الخامسة (الوثيقة §4)

# لا تُخفَّ أسماء نماذج JSON المستخدمة مع org.json / OkHttp
-keepclassmembers class org.json.** { *; }

# Room
-dontwarn androidx.room.paging.**

# security-crypto / Tink
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# Emoji picker
-dontwarn androidx.emoji2.**

# منع تسجيل المفاتيح أو النصوص (سياسة الوثيقة §5) — لا نضيف أي Log خام أصلاً
