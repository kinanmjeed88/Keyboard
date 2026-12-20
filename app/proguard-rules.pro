# قواعد R8/ProGuard — المرحلة الخامسة (الوثيقة §4)

# لا تُخفَّ أسماء نماذج JSON المستخدمة مع org.json / OkHttp
-keepclassmembers class org.json.** { *; }

# Room
-dontwarn androidx.room.paging.**

# Emoji picker
-dontwarn androidx.emoji2.**

# التشفير يتم مباشرةً عبر Android Keystore (KeystoreVault) دون مكتبة Tink/security-crypto خارجية.
# منع تسجيل المفاتيح أو النصوص (سياسة الوثيقة §5) — لا نضيف أي Log خام أصلاً
