# تحليل معماري ووظيفي شامل لتطبيق AI Keyboard

**تاريخ التحليل:** 18 ديسمبر 2026  
**النطاق الأساسي:** حزمة APK المستخرجة من محتويات `DataApp`  
**طبيعة العمل:** تحليل ساكن للحزمة المرجعية، ثم مراجعة وإصلاح النموذج المصدري المستقل تحت `app/` مع فحوص محلية وبناء CI؛ لا تُنسب نتائج أحد المشروعين إلى الآخر.

> **تنبيه عملي مهم:** لا أنصح بإدخال كلمات مرور حقيقية أو بيانات بطاقات أو مستندات خاصة في البناء الذي فُحص. وجد التحليل ساكنًا مسار API يعطّل التحقق من شهادة TLS واسم المضيف. كما تتبع مسار إضافة/تعديل `Login` العادي نص حقل كلمة المرور من `EditText` إلى `setPassword` ثم Repository وDAO و`bindString` دون خطوة تشفير ظاهرة بينهما. أما بقية مسارات البطاقة والاستيراد فلم أحصرها جميعًا.

---

## 1. الملخص التنفيذي

المحتوى المرفوع في `DataApp` ليس مجرد لوحة مفاتيح عربية/إنجليزية، بل حزمة Android كبيرة تجمع:

- لوحة مفاتيح IME مبنية على `LatinIME`، مع تخطيطات وقواميس وثيمات وملصقات وخطوط وإيموجي.
- شريط أدوات ذكاء اصطناعي للتحرير والرد والترجمة وتغيير النبرة والتدقيق النحوي.
- تطبيق محادثة ومساعدين متخصصين وقوالب بريد ومحتوى اجتماعي وفيديو.
- أدوات PDF وYouTube والصور والبحث العميق والرياضيات والويب والسفر والرسم.
- مدير كلمات مرور ومولد كلمات مرور وأدوات الملء التلقائي والاقتراحات المضمّنة.
- حافظة ونصوصًا سريعة وملاحظات ومصادر معرفة وروبوتات رد قابلة للتخصيص.
- اشتراكات Premium وإعلانات وإحصاءات وإحالة تثبيت وإشعارات والترويج المتبادل.

في المقابل، المشروع القابل للتعديل تحت `app/` هو تطبيق أصغر ومختلف يحمل الحزمة `com.example.smartkeyboard`. لا يجوز نسبة ضوابطه أو عيوبه أو ميزاته إلى APK، والعكس صحيح.

### أخطر النتائج، مرتبة باختصار

| الأولوية | النتيجة الساكنة | المعنى العملي |
|---|---|---|
| حرجة | عميل Retrofit الخاص بـAPI يستخدم TrustManager لا يفحص الشهادة، وHostnameVerifier يعيد `true` | لا يتم التحقق من هوية خادم HTTPS في مسار API الذي تتبعته؛ هذا يتيح فرصة لهجوم رجل في الوسط (Man-in-the-Middle) على المحتوى والطلبات، حتى لو بقي التشفير مستخدمًا |
| عالية | مسار `Pf.a.onClick` ينقل نص `etPassword` إلى `setPassword` ثم `createData/updateData` وDAO، و`LoginDao_Impl` يربط getters مباشرة بـ`bindString` | لا تظهر خطوة تشفير في مسار الإضافة/التعديل العادي الذي تتبعته من الواجهة حتى SQL. لم أحصر كل مسارات حقول البطاقة والاستيراد، ولم أفحص محتويات قاعدة تجريبية |
| عالية | `allowBackup="true"` ولا توجد استثناءات في ملفي النسخ الاحتياطي | لا يوجد منع صريح لقاعدة كلمات المرور أو الحافظة أو السجلات من نطاق النسخ؛ الشمول الفعلي يحتاج اختبارًا حسب إصدار Android |
| عالية | `cleartextTrafficPermitted="true"` في الإعداد العام | يسمح البناء بحركة HTTP غير مشفرة؛ لا يثبت أن كل اتصال يستخدم HTTP فعلًا |
| عالية | مخططات محلية للمحادثات والمدخلات والمخرجات والترجمات وPDF وYouTube والحافظة ومصادر المعرفة | التطبيق ليس «بلا تخزين للبيانات» بالمعنى الواسع؛ يجب تحديد ما يُحفظ وما يُرسل ومدة الاحتفاظ |
| متوسطة | نصوص شبيهة بمفاتيح RSA مضمّنة، مع إرجاع النص الأصلي عند فشل فك التشفير في بعض المسارات | التمويه ليس إدارة آمنة للأسرار، والإرجاع عند الفشل قد يتحول إلى فشل مفتوح fail-open |

**ما لا يثبته التحليل:** لا يوجد هنا دليل كافٍ للجزم بأن كل ضغطة مفتاح تُرسل إلى خادم، أو أن كلمات المرور تُرفع سحابيًا، أو أن المكتبات الأصلية تنفذ سلوكًا ضارًا. لم يُثبَّت APK أو يُشغَّل، ولم تُرسل طلبات إلى API المرشح.

---

## 2. منهج التحليل ودرجات الدليل

استُخدمت الأدوات الساكنة التالية:

- دمج أجزاء الأرشيف التسعة وفحص CRC ثم استخراج APK بـPython.
- قراءة ZIP وManifest وARSC وXML الثنائية ومخططات Room.
- تحليل خمسة ملفات DEX باستخدام Androguard 4.1.3.
- تفكيك انتقائي بـDecompilerDAD، مع مراجعة تعليمات DEX مباشرة لمسارات TLS وزر الحفظ وRepository وDAO وRetrofit/OkHttp.
- فحص الأصول JSON والتخطيطات والقواميس والخطوط والثيمات.
- فحص أولي للمكتبات الأصلية والشهادات بـ`readelf` و`strings` وOpenSSL وAndroguard.
- قراءة كاملة للملفات Kotlin والاختبارات في النموذج المصدري المجاور `app/`.

### مصطلحات التقرير

- **مثبت ساكن:** ظهر مباشرة في Manifest أو DEX أو XML أو مخطط قاعدة أو كود Kotlin.
- **مؤشر:** تدل عليه أسماء الأصناف أو نصوص الواجهة أو ملفات JSON، لكن تشغيله الفعلي لم يُختبر.
- **غير متحقق:** يحتاج جهازًا أو محاكيًا أو تتبع شبكة أو مراجعة أعمق للشيفرة الوسيطة.

التفكيك ليس المصدر الأصلي. الأسماء محجوبة في مواضع كثيرة، وأنتج DAD بعض Java ناقص أو غير صالح نحويًا. لذلك لم أعتمد على اسم دالة وحده حين كان الحكم حساسًا؛ بل راجعت نتيجتي TLS وRoom عبر مسار الاستدعاء ومُولّد الربط.

---

## 3. هوية الملفات: ما الذي فُحص فعلًا؟

### 3.1 حزمة APK الأساسية

| الخاصية | القيمة |
|---|---|
| اسم التطبيق | AI Keyboard |
| حزمة التطبيق | `starnest.aitype.aikeyboard.chatbot.chatgpt` |
| حجم APK الخارجي | 222,744,042 بايت |
| SHA-256 | `8e556d8a3a7a2fd1e8eaac89c298894e30c8785317bac0489a4c9597f9a1593a` |
| عدد مدخلات ZIP | 9,496 |
| اسم الإصدار ورقمه وفق أدوات القراءة | `185` / `185` |
| أدنى SDK / SDK المستهدف | 28 / 36 |
| نشاط الإقلاع | `com.starnest.typeai.keyboard.ui.main.activity.SplashActivity` |
| صنف Application الخارجي | `com.pairip.application.Application` |
| عدد ملفات الأصول | 2,392 ملفًا، دون عد مدخلات المجلدات |

جاء APK من أرشيف مقسم إلى تسعة أجزاء. اجتاز ملف APK فحص CRC، مع تحذير متعلق بترميز اسم الملف واختلاف الاسم المحلي عن اسم الفهرس المركزي؛ لذلك استُخدم `ZipFile` لاستخراج الملف بنجاح.

### 3.2 الحزمة الداخلية والتغليف

يوجد داخل الأصول `assets/yrf.apk` بحجم غير مضغوط قدره 133,251,398 بايت. يشترك مع الخارجية في الهوية وإعدادات SDK ونشاط الإقلاع، لكنه ليس مطابقًا لها بايتًا ببايت.

| وجه المقارنة | الحزمة الخارجية | الحزمة الداخلية |
|---|---:|---:|
| الصلاحيات المععلنت | 18 | 25 |
| الأنشطة | 119 | 130 |
| الخدمات | 18 | 21 |
| المستقبلات | 15 | 20 |
| مزودو المحتوى | 7 | 10 |
| توقيع v1 وفق قراءة Androguard | موجود | غير موجود |
| توقيع v2/v3 وفق قراءة Androguard | موجودان | موجودان |

- الخارجية والداخلية تختلفان في `classes.dex` و`classes2.dex` و`classes4.dex` و`resources.arsc` وبعض المكونات.
- `classes3.dex` و`classes5.dex` تطابقا في الحجم وCRC.
- أعداد الأصناف في ملفات DEX الخارجية هي `9,132 / 848 / 9,739 / 11,025 / 674`.
- توجد 20 صنفًا تحت `bin/ghost` في `classes.dex` الخارجي.
- الخارج يحوي 16 مكتبة أصلية؛ فُحصت نسخ arm64 من `libyrf.so` و`libsigner.so` و`libpairipcore.so`.

**دلالة ذلك:** يوجد تغليف/طبقة تحميل إضافية، لكن التحليل الساكن لا يثبت تسلسل التحميل كاملًا ولا يسوّغ وصف الملف تلقائيًا بأنه برمجية خبيثة.

### 3.3 التوقيع والمكتبات الأصلية: حدود الاستنتاج

- شهادة الخارج موضوعها ومُصدرها واحد، وتحمل الاسم `youarefinished` وبيانات تصف `Google`، وبصمة SHA-256:
  `79:81:16:2E:75:CD:76:8F:C2:EF:AC:EE:77:3C:92:4B:E0:C5:22:17:A8:6D:85:C4:D2:A8:30:4F:2B:F1:C4:B4`.
- شهادة الداخل مختلفة، وبصمتها تبدأ `773797ec0f18adf27255fd3574d528d55e379887cda72cd7fcf968f55aaa72aa`.
- استخدام اسم Google في شهادة موضوعها ومُصدرها متطابقان **ليس دليلًا على مصدر Google**.
- قرأ Androguard كتل v1/v2/v3 واستخرج الشهادات، لكن هذا ليس بديلًا عن تحقق تشفيري كامل بأداة مثل `apksigner verify --verbose --print-certs`.
- سلاسل `libyrf.so` تشير إلى `bin/ghost` و`DownloadUrl` و`HttpURLConnection` والانعكاس (reflection) و`load`؛ هذه قدرات ساكنة، وليست إثباتًا لتنزيل أو تنفيذ حدث فعلًا.
- `libsigner.so` يحوي إشارات إلى توقيع Adjust.
- بقيت بعض الأصول بلا امتداد ذات صيغة غير محسومة، ولم تُفترض وظيفتها.

---

## 4. البنية المعمارية الظاهرة

### 4.1 طبقة لوحة المفاتيح

```text
KeyboardIME
  └─ SimpleKeyboardIME
      └─ com.android.inputmethod.latin.LatinIME
```

- خدمة IME معلنة باسم `com.starnest.typeai.keyboard.model.service.KeyboardIME`.
- محمية بإذن النظام `android.permission.BIND_INPUT_METHOD`، و`exported="true"` وهو النمط المعتاد لخدمة IME محمية بإذن التوقيع/النظام.
- `directBootAware="false"`.
- التطبيق يدعم RTL، و`largeHeap="true"`، و`enableOnBackInvokedCallback="true"`.
- توجد خدمة تدقيق إملائي منفصلة `AppSpellCheckerService` محمية بـ`BIND_TEXT_SERVICE`.
- توجد `FirebaseService` لرسائل Firebase، وFileProvider لمشاركة الملفات، ومستقبلات إشعارات، ومكونات إعلانات وفوترة في الحزمة الداخلية.

### 4.2 طبقة الواجهة والتطبيق

البنية قريبة من MVVM مع ViewModel وRepository وDAO وحقن التبعيات، وتجمع واجهات View تقليدية وCompose في شاشات أحدث.

أحجام الحزم التالية هي **أعداد الأصناف تشمل مولّدات Binding وDI وأسماء محجوبة**، وليست أعداد ميزات:

| الوحدة | عدد الأصناف تقريبًا كما ورد في الفهرس |
|---|---:|
| `ui.home` | 1,480 |
| `ui.setting` | 493 |
| `ui.emailtool` | 358 |
| `ui.assistant` | 298 |
| `ui.main` | 275 |
| `ui.botassistant` | 153 |
| `ui.imagegenerator` | 111 |
| `ui.replybot` | 106 |
| `ui.upsell` | 99 |
| `ui.translate` | 95 |
| `ui.password` | 74 |
| `ui.drawing` | 69 |
| `ui.travel` | 59 |
| `ui.themes` | 55 |
| `ui.assistantoverlay` | 54 |
| `ui.premium` | 32 |

### 4.3 الشبكة والتخزين

- Retrofit + OkHttp + Gson/kotlinx.serialization لواجهات AI.
- Room فوق SQLite للتخزين المحلي، وSharedPreferences للإعدادات.
- الكوروتينات واضحة في تواقيع Repository وDAO.
- عنوان API الذي تتبع مساره فعليًا إلى `Retrofit.Builder`:
  `https://api-akeyboard.starnestsolution.com/`.
- يوجد أيضًا مضيف أصول مرشح تحت `https://keyboard.startnest.uk/`، لكن مسار تنزيل كل أصل لم يُتتبع.
- أسماء قواعد ظهرت في البناء: `typeai.db` و`type_keyboard.db` و`language.db` و`replybots.db` و`recentemoji.db` و`OfflineUpload.db` و`passwordmanager.db`.

---

## 5. ميزات لوحة الكيبورد ولوحتها الأمامية

### 5.1 التخطيطات واللغات والإدخال

**مثبت ساكن في الأصول:**

- 59 ملفًا لتعريفات التخطيط تحت `assets/layouts/`.
- 19 قاموسًا تحت `assets/dicts/`.
- 75 ملفًا تحت `assets/language_key_texts/`.
- تخطيطات عربية بصيغتي `arabic` و`arabic_pc`، إضافة إلى QWERTY وQWERTZ وأبجديات وتخطيطات أخرى.
- رموز وأرقام ولوحات الهاتف/لوحة الأرقام وتخطيطات الرموز عربية وعامة.
- `telex.json` لقواعد إدخال فيتنامية، ويصرح بمرجع FlorisBoard وترخيص Apache-2.0؛ هذا مؤشر على مكونات لوحة مفاتيح مفتوحة المصدر، وليس تدقيق كامل لأصل المكونات.

**تنبيه مهم في البيانات الوصفية:**

- ملف `res/xml/method.xml` يصف 93 نوعًا فرعيًا (subtype) و85 معرّف لغة فريدًا و45 مرجع تخطيط.
- لكن Manifest يشير إلى `@7F17002E` الذي ينحل فعليًا إلى `res/xml/method_keyboard.xml`.
- الملف المشار إليه فعليًا يحوي نوعًا فرعيًا عامًا واحدًا بلا `languageTag`.

لذلك **لا يصح الإعلان أن 85 لغة متاحة فعلًا في منتقي IME** لمجرد وجود `method.xml`. المطلوب فحص شاشة الإعدادات والجهاز لتحديد اللغات المفعلة.

كلا ملفي method يصرحان بـ:

- `supportsSwitchingToNextInputMethod="true"`.
- `supportsInlineSuggestions="true"`.

### 5.2 العربية وRTL والتدقيق الإملائي

- `supportsRtl="true"` مثبت في Manifest.
- توجد موارد عربية وتخطيطات ورموز عربية، لكن جودة الترجمة ليست موحدة؛ بعضها مختلط بالإنجليزية.
- ملف `spellchecker.xml` يعلن نوعًا فرعيًا للإنجليزية `en` فقط.
- هذا لا يمنع وجود تدقيق نحوي بالذكاء الاصطناعي للغات أخرى، لكنه يعني ألا ننسب دعم العربية إلى خدمة SpellChecker النظامية دون دليل.

### 5.3 الاقتراحات والتعلم وقاموس المستخدم

- توجد موارد صريحة مثل «Learn from your communications and typed data to improve suggestions».
- توجد واجهات لإضافة كلمة إلى قاموس المستخدم وتحريرها، وإضافة قاموس من ملف.
- توجد قواميس وأصناف للاقتراح والبحث والكتابة في الوقت الفعلي.

**حد الدليل:** لم يُتتبع كامل مسار تعلم كل كلمة في APK. لا أنقل هنا خوارزمية Trie/N-gram من مشروع `app/` إلى APK، لأن المشروعين مختلفان.

### 5.4 شريط أدوات الذكاء والتدقيق النحوي التلقائي

ملفات `keyboard_ask_content.json` ونظيرها `4o_mini` تحتوي، في اللغات التي فُحصت، على 13 مفتاحًا للغة و21 فعلًا لكل لغة:

1. Grammar.
2. Auto Grammar.
3. Recheck.
4. تغيير Tone.
5. Ask AI.
6. Reply.
7. Translate.
8. Paraphrase.
9. Continue writing.
10. Summarize.
11. Lengthen.
12. Shorten.
13. Poetry.
14. Emoji.
15. Rewrite.
16. Synonyms.
17. Vocabulary enhancement.
18–21. أربعة متغيرات لـReply Bot.

توجد أصناف باسم `AutoCheckGrammarUtils` و`AutoGrammarAction` و`applyGrammarFix`. تصف الموارد التدقيق التلقائي بأنه يعمل جملة بجملة ويعتمد على علامات الترقيم `. ? !` لمعرفة نهاية الجملة.

**غير متحقق:** شرط الإطلاق الدقيق، وهل يرسل النص تلقائيًا بعد كل علامة ترقيم في كل الحقول، وما هي حماية حقول كلمات المرور في كل مسار. وجود زر Incognito ونصوص passwordInput لا يكفي لإثبات تغطية كل حالات الإدخال الحساسة.

### 5.5 الحافظة

توجد مكونات واجهة تحت `view/clipboards`، ومفاتيح إعدادات مثل:

- `CURRENT_CLIPBOARDS`.
- `LATEST_CLIPBOARD`.
- `show_clipboard_content`.

وتصف الموارد:

- العناصر الحالية والحديثة والمثبتة.
- البحث في الحافظة.
- تثبيت العناصر.
- استيراد وتصدير عناصر الحافظة.
- مسح بيانات الحافظة.
- إضافة عنصر الحافظة إلى ملاحظة مهمة.

ويوجد جدول `clips` بالأعمدة `id` و`value` و`order` و`isPin` و`pinnedAt` و`date`.

**النتيجة:** بنية حفظ محلي كاملة الظهور. لم أثبت أن كل عنصر يُحفظ تلقائيًا أو أن الإعداد الافتراضي في هذا البناء، ولم أثبت رفع الحافظة إلى خادم. لكن وجود النص الكامل في عمود `value` يعني ضرورة معاملته كبيانات حساسة.

### 5.6 النصوص السريعة والملاحظات

- `CannedMessage` و`CannedMessageCategory`: عنوان ومحتوى وتصنيف وتثبيت و`pinnedAt` وطوابع زمنية وحذف ناعم.
- `ImportantMessage` و`ImportantMessageCategory`: بنية مماثلة مع صورة خلفية للتصنيف.
- تصف الموارد تحويل الرموز القصيرة إلى نص كامل أثناء الكتابة، وإنشاء ملاحظات سريعة، ونقل نص الحافظة إلى الملاحظات.

هذه ليست مجرد نصوص تسويقية لأن الجداول وDAO والواجهات المقابلة موجودة، لكن لم أختبر كل عملية حفظ على جهاز.

### 5.7 الإيموجي والملصقات والثيمات والخطوط

- مجلد `view/emoji` يحوي 129 صنفًا تقريبًا، ويشمل ذلك المولّدات والواجهات.
- `assets/data/emoji.txt` بحجم يقارب 228 كيلوبايت وفيه تصنيفات وأسماء وكلمات بحث للإيموجي.
- خط `NotoColorEmojiCompat.ttf` مضمّن.
- جدول `RecentEmoji` وقاعدة `recentemoji.db` يدعمان فكرة سجل الإيموجي.
- أصول الثيمات تشمل backgrounds وeffects وfonts وkaomoji وlens وquotes وsounds وstickers وtext_arts.
- 343 ملفًا تحت `assets/themes/`، و120 ملفًا تحت `assets/fonts/`.
- 127 ملفًا من نوع `config.json` للثيمات الزخرفية موزعة على 15 فئة:

| الفئة | عدد الإعدادات | الفئة | عدد الإعدادات |
|---|---:|---|---:|
| Aesthetic | 7 | Animal | 8 |
| Business | 10 | Christmas | 5 |
| Dark Mode | 10 | Fun | 12 |
| Glitter | 8 | Holiday | 7 |
| Hot | 7 | Kawaii | 13 |
| Nature | 4 | Neon | 7 |
| Romantic | 8 | Simple | 11 |
| Trending | 10 |  |  |

- يوجد إعداد `downloadedThemes` ومضيف أصول مرشح، لكن التنزيل الفعلي واستهلاك الشبكة لم يُختبرا.

### 5.8 الصوت والتحويل الصوتي

- إذن `RECORD_AUDIO` معلن.
- توجد `VoiceHolderView.CustomRecognitionListener` و`SpeechToTextRecognizerUtils` و`TextToSpeechUtils`.
- توجد واجهة تحويل الكلام إلى نص داخل وحدة أدوات البريد.
- تصف الموارد الحاجة إلى تفعيل Google Voice Typing لبعض مسارات الصوت.

**غير متحقق:** هل يتم التسجيل محليًا عبر خدمة النظام أم عبر SDK سحابي في كل شاشة، وما النص الذي يغادر الجهاز. إذن الميكروفون ووجود أداة التعرف لا يثبتان بمفردهما مسار الصوت.

### 5.9 الطبقة العائمة Overlay وInline Suggestions

- أذنان `SYSTEM_ALERT_WINDOW` و`ACTION_MANAGE_OVERLAY_PERMISSION` معلنتان.
- توجد `AssistantOverlayView` وواجهات للنتيجة والنبرة واللغة والرد و`OverlayDraggableListener`.
- تصف الموارد الوصول السريع إلى التدقيق النحوي والرد من داخل تطبيقات أخرى.
- توجد أصناف مساعدة باسم `AutofillHelper` و`StructureParser` و`PackageVerifier` و`AutofillFieldMetadata`.

**حدود مهمة:**

- لا يوجد `AutofillService` نظامي معلن في Manifest الخارجي الذي فحصته؛ لذلك لا أصنفها كخدمة ملء تلقائي نظامية مثبتة.
- لم أثبت أن الطبقة العائمة تقرأ محتوى التطبيقات الأخرى تلقائيًا. الوجود وحده لا يثبت جمع شاشات أو نصوص خلفية.

### 5.10 مدير كلمات المرور والتعبئة السريعة

**الميزات الظاهرة:**

- واجهات Password Manager وPassword Generator.
- 51 أيقونة/رابط خدمة في `login_items.json` مثل Gmail وGitHub وFacebook وPayPal وNetflix وغيرها؛ هذه قوالب أيقونات وروابط وليست بيانات اعتماد مضمّنة.
- `BiometricPromptUtils` ودعم بصمة/بيانات اعتماد الجهاز في الموارد.
- بحث بالاسم واسم المستخدم ومالك البطاقة والملاحظة والاسم الأول.
- تصفية بالمجلد والمفضلة والرابط، وترتيب المثبت أولًا.
- حذف ناعم عبر ضبط `deletedAt`، واستعادة، وسلة محذوفات، وحذف نهائي عبر `DELETE FROM Login`.
- دوال `getAllBackups` و`saveBackups` وحقل `syncAt`.

**ما أثبته Repository الذي فحصته:** `LoginRepository` نفسه يفوض هذه العمليات إلى `LoginDao` المحلي؛ لم يظهر فيه عميل شبكة. لذلك دوال النسخ الاحتياطي لا تثبت رفعًا سحابيًا. قد توجد طبقة أخرى في ViewModel، لكنها لم تُثبت.

**نتيجة المسار المفحوص:** انظر القسم 8؛ تتبعت معالج الحفظ `Pf.a` من `etPassword` حتى `bindString` ولم تظهر خطوة تشفير بينها. هذا إثبات ساكن للمسارات المذكورة، وليس اختبارًا لقاعدة تجريبية أو حصرًا لكل شاشات البطاقة والاستيراد.

### 5.11 البحث والاختصارات والإشعارات

- واجهات `SearchView` و`SearchRealtime` وبحث شامل في النتائج.
- `ChatGPTService.search` و`SearchRequest` و`SearchResultType` موجودة.
- اختصارا تطبيق إلى `SplashActivity`:
  - `shortcut_email_reply`.
  - `shortcut_ai_chat`.
- مستقبلات باسم `Notification8h00Receiver` و`Notification9h45Receiver` و`Notification10h00Receiver`، مع صلاحيتي التنبيه الدقيق وإبقاء الجهاز مستيقظًا.

الأسماء والأذونات لا تثبت أن الإشعارات المجدولة مفعلة افتراضيًا أو أن وقتها المحلي ثابت على كل جهاز.

---

## 6. أدوات الذكاء الاصطناعي داخل الكيبورد والتطبيق المصاحب

### 6.1 كتالوج المساعدين والخبراء والموضوعات

الأرقام التالية لملفات الإنجليزية والعربية التي فُحصت، ولا أدعي تطابق كل لغة أخرى:

| الأصل | العدد والتفصيل |
|---|---|
| General Assistants | 54: Writing 7، Business 8، Language tool 5، Others 3، Email 29، Video Concept 1، Social Media Post 1 |
| Bot Experts | 42: عشرة عامة + ثماني مجموعات أدوار، أربع خبرات في كل مجموعة |
| Topics | 89: Online Seller 10، Language 10، Social 15، Marketing 12، Work 9، Student 13، AI Email 10، Productivity 10 |
| Quick Chats | 9 أسئلة/مهام جاهزة |
| Email Assistants | 9 إجراءات |
| Email Templates | 32: Work 14، Marketing 6، Customer Service 9، Other 3 |
| Bot Assistant Templates | 140 في 17 فئة |
| Image Styles | 27 مدخلًا: خيار «none» + 26 نمطًا |
| Login Items | 51 خدمة/أيقونة |

أمثلة على المساعدين: كتابة أكاديمية، رسائل بريد والرد عليها، محتوى اجتماعي، Lyrics، Storytelling، Poem، Business Plan، Competitor Analysis، Proposals، Speech، Cover Letter، Interviewing، Meeting Summary، Weekly Report، Grammar، Paraphrasing، Translation، Synonym، Summary، Book Summary، Video Concept، وSocial Post.

أمثلة على الخبراء: Writer، Language، Interviewer، Content Creator، Data Analytics، Financial Advisor، Master Chef، Therapist، Traveler، Scientist، SEO، Customer Service، Research & Writing، Presentation، Guidance Counselor، MS Office، وData Analysis.

توزيع قوالب Bot Assistant الـ140:

| الفئة | العدد | الفئة | العدد |
|---|---:|---|---:|
| Writing | 6 | Email | 9 |
| Office Tasks | 4 | Social | 10 |
| Customer Support | 7 | Education | 4 |
| Travel | 6 | Language Learning | 10 |
| Crush | 13 | Finance | 7 |
| Health | 7 | Family | 12 |
| Film | 7 | Fashion | 12 |
| Music | 8 | Technology | 9 |
| Sport | 9 |  |  |

هذه القوالب تشمل مهامًا حساسة مثل الصحة والمال والعلاقات والأسرة. وجود قالب لا يثبت دقة خروجه أو صلاحيته المهنية؛ يجب عدم اعتباره بديلًا عن طبيب أو مستشار مالي أو مختص.

### 6.2 المحادثة والمساعد العام

**مثبت هيكليًا:**

- `ChatGPTRepository` فيه إكمالات عادية ومتبثة، وبحث وتضمينات ورفع ملفات وPDF وYouTube وتوليد صور.
- جداول `Group` و`Message` و`Attachment` و`GetMessageHistory` و`Suggestion` تدعم المحادثات المتعددة والرسائل والمرفقات والسجل.
- حقل `sender` يستخدم القيم `system` و`user` و`assistant` و`app` في نموذج `Sender`.
- حقول `chatModel` و`chatSuggestion` و`subject` و`chatSettingType` موجودة في المخطط.
- واجهة المنزل هي أكبر وحدة في التطبيق، وتضم Compose لأدوات اجتماعية وفيديو أحدث.

**نصوص واجهة وليست إثباتًا لتوجيه الطلبات:**

- GPT-4o وGPT-4o mini.
- DeepSeek R1 وV3.
- Gemini.
- o3.
- تسمية تسويقية `GPT 5.6 Luna`.
- مجلدان متوازيان `assets/data/` و`assets/data_4o_mini/`.

لا يثبت ظهور اسم نموذج وحده أن الطلب يذهب إلى ذلك المزود أو الطراز فعلًا؛ ويتطلب ذلك فحص الطلب والاستجابة حيًا أو تتبعًا أعمق.

### 6.3 الكتابة والبريد والنبرة والترجمة

- أدوات كتابة وتحسين وإطالة واختصار وتلخيص وإعادة صياغة وتوليد أفكار.
- تغيير نبرة مخصص، مع جدول `TypeAiTone` وحقول icon/name/tone/order/isHide/isCustom.
- مساعد بريد وإجراءات Reply وWrite وImprove وCheck grammar وContinue writing وTranslate وSummarize وTopic composer؛ يوجد تكرار لكلمة Translate في البيانات.
- قوالب بريد للعمل والتسويق وخدمة العملاء وغيرها.
- مترجم بواجهة Source/Result، وجدول `TranslatorItem` يحفظ input وoutput و`outputSpell` واللغتين والمفضلة.
- قائمتان للغات الإخراج: 31 مدخلًا في `assets/data/language.json` و33 في `assets/json/language.json`.

هاتان القائمتان **ليستا قائمتَي تخطيطات كيبورد**، ولا ينبغي الخلط بينهما وبين دعم الإدخال.

### 6.4 PDF

**الأدلة الهيكلية:**

- دوال باسم `askPdf` و`uploadFile` و`createEmbeddings`.
- `PdfChatRepository` يرتبط بـ`ChatGPTRepository` و`VectorStoreRepository`.
- جداول:
  - `PdfSummary`: اسم الملف والمسار المحلي والعنوان والملاحظة والنقاط الأساسية واللغة والملخص والتثبيت.
  - `PdfQuizQuestion`: السؤال والترتيب والإجابات والإجابة الصحيحة والاختيار.
  - `VectorStore`: مقطعا chunk ومتجه vector وارتباط بالمجموعة والمرفق.
  - `Attachment`: اسم ومسارات محلية وبعيدة ونوع وحالة.
- موارد PDF Summary وQ&A وQuiz وPDF-to-Text وTranslate PDF وPDF Notes وتصدير PDF وعينة PDF مجانية.
- أصول PDFBox وFontBox وTeX مضمّنة.

**التفسير المتحفظ:** البنية مهيأة لرفع/معالجة المستند وتوليد embeddings وتخزين chunks ومتجهات. لم أتحقق تشغيليًا من حجم الملف المسموح أو عدد الصفحات أو مكان تنفيذ كل خطوة، ولا ينبغي افتراض أن المستند يبقى على الجهاز.

### 6.5 YouTube والفيديو

- دوال باسم `getYoutubeTranscript` و`getTranscriptsDetail` و`getVideoTitle` و`askYoutube` و`summaryAndGetKeypoint`.
- `YoutubeSummary` يحفظ الرابط والعنوان والملاحظة والنقاط والملخص واللغة.
- `YoutubeSummaryTranscript` يحفظ النص الأصلي والمترجم واللغة.
- موارد Summary وKey Insights وSmart Q&A وAsk about Video.

لم أتحقق من آلية الحصول على التفريغ النصي، أو احترام قيود YouTube، أو هل يُرسل الرابط فقط أم نص الفيديو كاملًا في كل حالة.

### 6.6 الصور والتوليد والOCR والرياضيات والكود

**توليد الصور:**

- `generateImage` و`getImageGeneration` و`uploadFileGemini` في خدمة API.
- `ImageGeneratorRepository` وDAO الخاص به.
- جدول `ImageGenerator` يحفظ prompt وstyle وsize وquantity وstatus وpercentage وtaskId وimageUrls.
- 26 نمطًا مثل Anime وRealism و3D وSketch وCartoon وFantasy وWater color وPhotorealism وCyberpunk وPixel وRetro.

**الصور والOCR والكود:**

- موارد Upload Image & Ask وAsk anything about image.
- موارد OCR Scanning وScan QR Code وScan & Solve.
- مورد صريح `Convert UI to Code` ووصفه «Generate source code from the image interface».
- بيانات ML Kit Vision الوصفية تُعلن اعتماد `ocr`، وإذن CAMERA معلن.

هذا لا يحدد هل OCR يتم على الجهاز عبر ML Kit أم يُرسل الصورة إلى AI سحابي، ولا ينبغي الخلط بين المسارين.

**الرياضيات:**

- موارد Solve Math وScan & Solve وخطوة بخطوة.
- `math_suggestion_answer.json` يحوي 31 مفتاحًا للغة وأربعة أمثلة إنجليزية جاهزة: quadratic equation وLCM وsystem of equations وlogarithmic equation.
- أصول TeX للرموز والخطوط والصيغ.

الملف الجاهز ليس محركًا رياضيًا كاملًا بحد ذاته، ووجوده لا ينفي وجود مسار AI عام؛ لكنه لا يثبت دقة حل أي مسألة مصوّرة.

### 6.7 البحث العميق والويب

- موارد AI Search وAI Real-time Search وAI DeepSearch.
- وصف DeepSearch يعد بإجابات مع مصادر لكل جواب.
- موارد Ask anything about website وPDF & Web summary وFind & suggest link website.
- دالة باسم `search` ونماذج SearchRequest/SearchResult.

**غير متحقق:** محرك البحث والمزود، وهل تُجلب الصفحات من الجهاز أم من الخادم، وصحة الاستشهادات، وقواعد robots وحقوق المحتوى. عبارة «مصادر لكل جواب» ادعاء واجهة يجب اختباره وليس ضمانًا مثبتًا.

### 6.8 المحتوى الاجتماعي وفكرة الفيديو

- أصول مخصصة لـSocial Media Post وVideo Concept.
- `feature_prompts.json` يحوي prompts مترجمة.
- واجهة Compose تعرض أفعالًا Generate وRegenerate وStop Generate وCopy وShare وSharePdf وHistory وPremium.
- نماذج المدخلات تشمل المنصة والهدف والنبرة والجمهور والطول والسلوب والطلب الخاص.
- مفهوم الفيديو مقسم في الموارد إلى Hook وBody وCTA وScenes وHashtags.
- استجابات `SocialMediaPostAiResponse` و`VideoConceptAiResponse` موجودة.

هذه أدلة قوية على واجهة ميزة مكتملة الهيكل، لكن جودة المخرجات وعمل المشاركة/PDF لم تُختبر على جهاز.

### 6.9 مصادر المعرفة والروبوتات المخصصة

- إنشاء روبوت منفرد أو مجموعة روبوتات، مع prompt وصورة ونبرة ولغة ومصادر.
- جداول `KnowledgeSource` و`Knowledge` و`VectorStore` و`ReplyBot` و`ReplyBotCategory`.
- قوالب الأوامر (prompts) تستبدل `{input}` و`{knowledgeSource}`.
- موارد Knowledge Source Manager والاستيراد والتعديل والحد الأقصى لعدد الملفات.

**تحذير صريح داخل موارد التطبيق نفسه:** قد تتم مشاركة معلومات مصدر المعرفة مع مستخدمين آخرين عبر ردود الروبوت أو الاقتباسات. لذلك لا ينبغي إدخال أسرار أو بيانات عملاء أو محتوى خاص في مصدر معرفة دون فهم سياسة التخزين والمشاركة.

### 6.10 السفر والرسم واليوميات

- وحدة `ui.travel` و`TravelAssistantHistory` بحقول الوجهة والموسم والميزانية والمدة والمدخلات والمخرجات.
- موارد Destination Discovery وItinerary Planner وAccommodation/Hotels وActivities وBudgeting/Currency وLocal Food وPacking List وSafety/Health.
- وحدة `ui.drawing` وموارد Clear All Drawing وDrawing.
- مورد Travel Journal يجمع الكتابة والرسم وإضافة صور للرحلة.

لم أتحقق من دقة توصيات السفر أو تحويل العملات الحي أو حفظ الصور ومشاركتها.

### 6.11 Premium والإعلانات والترويج المتبادل

- وحدات `premium` و`upsell` و`upsellkorea` و`moreapp` و`crossapp`.
- عدادات مثل `getCountAiKeyboardFeatureClick` و`getCountAutoCheckGrammarClickDay` و`resetDailyFreeKeyboardMessages`.
- نصوص حدود مجانية وعرض فيديو مقابل رسائل إضافية وترقية Pro.
- الحزمة الداخلية تضيف صلاحيات billing/ad/license/referrer.
- أصناف لمكتبات ironSource وUnity وFacebook وGoogle Ads وAdjust وFirebase مضمّنة.

أعداد الأصناف لهذه المكتبات كبيرة، لكن **وجود SDK مضمّن لا يثبت تهيئته أو إرسال بيانات عبره**؛ ويتطلب ذلك فحص التهيئة ومسارات الشبكة وسياسة سلامة البيانات.

---

## 7. خريطة البيانات المحلية

### 7.1 ثلاثون جدولًا مكتشفًا

| المجموعة | الجداول |
|---|---|
| المحادثة | `Group`, `Message`, `Attachment`, `GetMessageHistory`, `Suggestion` |
| الكتابة والرد والسفر | `History`, `AssistantHistory`, `TravelAssistantHistory`, `KeyboardReply`, `KeyboardReplyHistory`, `ReplyBot`, `ReplyBotCategory`, `TypeAiTone` |
| المعرفة | `KnowledgeSource`, `Knowledge`, `VectorStore` |
| PDF وYouTube | `PdfSummary`, `PdfQuizQuestion`, `YoutubeSummary`, `YoutubeSummaryTranscript` |
| الصور | `ImageGenerator` |
| الترجمة واللغة | `TranslatorItem`, `LanguageData` |
| الملاحظات والنصوص | `CannedMessage`, `CannedMessageCategory`, `ImportantMessage`, `ImportantMessageCategory` |
| البيانات الشخصية | `Login`, `clips`, `RecentEmoji` |

**تنبيه منهجي:** وجود جدول وحقول المدخلات والمخرجات يثبت أن البنية مهيأة لتخزين هذه الأنواع، لكنه لا يثبت أن كل شاشة تكتب كل حقل، ولا مدة الاحتفاظ أو سياسة الحذف. أما مسار `Login` فقد تتبعت مسار كتابته حتى DAO.

### 7.2 جدول كلمات المرور

قاعدة `passwordmanager.db`، إصدار المخطط 1، وجدول `Login` يحوي:

- الهوية والتنظيم: `id`, `folderId`, `name`, `icon`, `isPin`, `syncAt`.
- الاعتماد: `username`, `password`, `link`, `note`.
- الشخصية والعمل: الاسم الأول/الأخير، الجنس، تاريخ الميلاد، المهنة، الشركة، القسم، المسمى الوظيفي، العنوان، البريد، الهاتفان.
- البطاقة: `cardHolder`, `cardNumber`, `cardExpiry`, `cardPin`, `postalCode`.
- `recordName` وطوابع الإنشاء والتحديث والحذف الناعم.

معظم الحقول `TEXT`، و`isPin` عدد صحيح. مولّد Room يربط القيم بعبارة SQL محضّرة عبر `bindString`؛ لم يظهر محوّل تشفير لهذه الحقول، ولم يظهر openHelper مشفر بـSQLCipher في تهيئة القاعدة التي فحصتها.

كما فُعّل خيار Write-Ahead Logging (WAL). لذلك عند المعالجة الآمنة مستقبلًا ينبغي النظر إلى ملفات DB وWAL وSHM معًا، لا إلى ملف القاعدة وحده.

---

## 8. الأمان والخصوصية: الأدلة والتفسير

### 8.1 مسار API وتعطيل تحقق TLS — نتيجة حرجة

المسار الذي تتبعته ساكنًا:

```text
ChatGPTRepository
  → ServiceProvider.provideService(...)
  → Retrofit.Builder
      .baseUrl("https://api-akeyboard.starnestsolution.com/")
      .client(OkHttpProvider.provideOkHttpClient(...))
  → ChatGPTService
```

وفي `OkHttpProvider`:

- يُنشأ `SSLContext` بـTrustManager مخصص.
- راجعنا تعليمات `checkServerTrusted` مباشرة: لا يوجد فيها استدعاء لأي `TrustManager` آخر أو فحص للسلسلة، وتنتهي بـ`return-void` بعد فحوص معاملات شكلية.
- `getAcceptedIssuers` يعيد مصفوفة فارغة.
- يُثبَّت `HostnameVerifier` من النوع `Kc.a`، وتعليمات `verify` تعيد `true` في فرعي `switch` المفحوصين؛ ويمرر المصنع القيمة `1` إلى منشئه.
- تُضاف اعتراضات المصادقة من `AuthManager`.

توجد مكونات `TrustManager` متساهلة إضافية في `RemoteModule` وGlide و`Downloader$download$2$2`. لم أثبت نطاق كل عميل إضافي كاملًا، لكن وجودها يزيد الحاجة إلى مراجعة جميع عملاء HTTPS لا عميل Retrofit وحده.

**المعنى الدفاعي:** تعطيل فحص السلسلة واسم المضيف معًا يزيل أهم ضمان لهوية الخادم. قد يتمكن مهاجم على مسار الشبكة من انتحال الخادم وقراءة أو تعديل محتوى AI والطلبات وبيانات الاعتماد التي تمر عبر هذا العميل. هذا استنتاج من الكود الساكن، وليس تجربة اختراق نفذتها.

**الإصلاح المطلوب:** استخدام TrustManager وHostnameVerifier الافتراضيين، وإزالة كل `trustAllCerts`، واختبار الشهادات والسلسلة واسم المضيف. ويُعد تثبيت الشهادة (certificate pinning) طبقة إضافية اختيارية بعد إصلاح الأساس، لا بديلًا عنه.

### 8.2 HTTP غير المشفر

ملف `network_security_config.xml` في كل من الحزمتين الخارجية والداخلية يحوي:

- `base-config cleartextTrafficPermitted="true"`.
- مراسي الثقة من شهادات النظام.
- إعدادات cleartext أيضًا لـ`127.0.0.1` و`10.0.2.2` مع النطاقات الفرعية.

هذا إعداد خطر وغير ضروري لغالبية مستهلكي API HTTPS. لا يثبت أن عنوان API المرشح يُطلب عبر HTTP، لكنه يلغي منع النظام العام للحركة غير المشفرة.

### 8.3 حفظ كلمات المرور — مسار عادي مؤكد ساكنًا

بعد فحص مراجع الدوال عبر ملفات DEX، أمكن إكمال المسار الذي كان ناقصًا في التفكيك:

```text
Pf.a.onClick — معالج الإجراء الأيمن/الحفظ
  → etPassword.getText().toString() ثم تقليم نصي يعيد subSequence
  → Login.setPassword(...)
  → BaseLoginViewModel.createData → Sf.d
    أو BaseLoginViewModel.updateData → Sf.i
  → LoginRepository.save(login)
  → LoginDao_Impl.save — غلاف معاملة Room
  → LoginDao.save$suspendImpl → create(login) / update(login)
  → LoginDao_Impl.bindString(getPassword(...))
```

- لا تظهر دالة تشفير أو فك تشفير بين الخطوات أعلاه في المسار العادي الذي تتبعته.
- دوال `setPassword` و`setCardNumber` و`setCardPin` في الكيان نفسه إسنادات مباشرة للحقل.
- مسار مولّد كلمة المرور الذي فُحص يمرر النص إلى `setPassword` ثم يعرض القيمة نفسها في الحقل.
- مولّد Room يربط `getPassword()` و`getCardNumber()` و`getCardPin()` مباشرة بـ`bindString`.
- لم يظهر SQLCipher أو `openHelper` مشفر في تهيئة القاعدة التي فحصتها.

**قوة الدليل:** النتيجة الساكنة المؤكدة هي أن مسار إضافة/تعديل `Login` العادي المحدد أعلاه ينقل كلمة المرور نصًا من الواجهة حتى ربط SQL دون خطوة تشفير بينها. وهذا استنتاج من التعليمات ومسار الاستدعاء، لا من اسم دالة وحده.

**حد الدليل:** لم أحصر كل واجهات إدخال حقول البطاقة والبيانات الشخصية ومسارات الاستيراد أو أي مسار آخر قد يعالج الكيان قبل استدعاء ViewModel. لذلك لا أجزم أن كل حقل في كل مسار يُحفظ بنص واضح. كما أن فحص تعليمات لا يساوي فحص ملف قاعدة حقيقي؛ التأكيد العملي يحتاج إدخال سجل تجريبي وفحص ملفات DB وWAL وSHM. وحتى ذلك الحين ينبغي عدم استخدام بيانات حقيقية.

### 8.4 النسخ الاحتياطي واستخراج البيانات

- `allowBackup="true"`.
- `fullBackupContent` يشير إلى عنصر `<full-backup-content/>` فارغ.
- `dataExtractionRules` يحوي `<cloud-backup/>` فارغًا.
- لا توجد استثناءات صريحة لـ`passwordmanager.db` أو الحافظة أو قواعد السجلات.

لذلك لا يوجد في الملفين حماية صريحة للبيانات الحساسة من نطاق النسخ. لكن الجزم بأن كل ملف يُرفع إلى سحابة مصنع الجهاز يحتاج اختبارًا حسب إصدار Android وإعدادات المستخدم وسياسة النقل؛ لا أدعي أن الرفع حدث فعلًا.

### 8.5 المفاتيح المضمّنة وRSA

- `SecretKey.privateKey()` و`SecretKey.publicKey()` يعيدان نصوصًا مضمّنة؛ لن أعيد إنتاج القيم.
- `RSAUtils` يستخدم `RSA/None/PKCS1Padding` ومفاتيح مشتقة من تلك النصوص.
- `GPTKeyUtils.decryptGPTKey` يستدعي هذا المسار لفك مفتاح GPT.
- عند حدوث استثناء في دالتَي encrypt/decrypt تُعاد القيمة الأصلية في المسار الذي فحصته.

هذا المسار يتعلق بفك مفاتيح API، **وليس دليلًا على تشفير حقول Password Manager**؛ إذ تتبعت ربط حقول Room مباشرة دون المرور بهذا الـRSA. وجود نصوص توصف كمفتاح خاص داخل APK، دون التحقق من صلاحيتها، يعني أن أي سر يمكن استخراجه من البناء لا ينبغي اعتماده سرًا قويًا.

### 8.6 تعارض ادعاءات الخصوصية مع البنية

| النص الموجود في الموارد | القراءة المسؤولة |
|---|---|
| «We do not store any personal data» / «لا نخزن أي بيانات شخصية» | صيغة واسعة تتعارض مع وجود مخططات محلية للمحادثات والترجمات والحافظة وكلمات المرور والمستندات. تحتاج توضيحًا دقيقًا أو تصحيحًا |
| «We do not gather passwords or credit card details» | التخزين المحلي لكلمات المرور لا يثبت وحده جمعها على خادم؛ لذلك لا أقول إن هذا النص مكذوب، لكن يجب فصل «التخزين المحلي» عن «الإرسال إلى المزود» بوضوح |
| استخدام بيانات استخدام غير معرفة وموقع عام فقط لتحسين الإملاء والنحو | وجود Firebase وAds وAdjust وميزات AI كثيرة يجعل التحقق من صحة الحصر ضروريًا؛ النصوص وحدها لا تثبت ما يجمع فعلًا |
| قد تظهر معلومات مصدر المعرفة في ردود مستخدمين آخرين أو اقتباساتهم | تحذير صريح عالي الأهمية، ويتطلب موافقة وسياسة احتفاظ وعزل واضحين |

### 8.7 الصلاحيات: الإعلان ليس الاستخدام

الخارج يعلن، من بين أمور أخرى:

- INTERNET وACCESS_NETWORK_STATE وACCESS_WIFI_STATE.
- RECORD_AUDIO وCAMERA.
- SYSTEM_ALERT_WINDOW وACTION_MANAGE_OVERLAY_PERMISSION.
- قراءة/كتابة التخزين الخارجي بحدود SDK لبعضها.
- SCHEDULE_EXACT_ALARM وWAKE_LOCK وVIBRATE.
- POST_NOTIFICATIONS ومراسلة Firebase.
- القياسات الحيوية/البصمة.

والداخل يضيف صلاحيات billing/ad/license/referrer. هذه صلاحيات حساسة وتستحق تبريرًا لكل ميزة، لكنها **لا تثبت الوصول الفعلي** دون تشغيل وتتبع.

---

## 9. عيوب الجودة والاتساق المكتشفة

### 9.1 في APK

1. **تباين البيانات الوصفية للغات:** `method.xml` غني بالأنواع الفرعية (subtypes)، لكن Manifest يستخدم `method_keyboard.xml` ذا نوع فرعي عام واحد.
2. **SpellChecker محدود في الإعلان:** نوع فرعي إنجليزي فقط في XML المفحوص.
3. **قوائم اللغات غير متسقة:** 31 مقابل 33 مدخلًا، واختلاف الرموز والتسميات.
4. **خطأ رموز واضح:** في `assets/data/language.json` تتكرر قيمة `pt` لتسميات Portugal وPortugal (Brazil) وPortugal (Portugal)، بينما الملف الآخر يستخدم `pt-br` و`pt-pt`.
5. **تسميات تحتاج مراجعة:** مثل استخدام «Portugal» و«Thailand» في قائمة لغات الإخراج بدل اسم اللغة القياسي.
6. **العربية غير موحدة:** بعض النصوص العربية مختلطة بالإنجليزية.
7. **تكرار بيانات:** موضوعات عربية متكررة أو متقاربة، وTranslate مكرر في قائمة أدوات البريد.
8. **تغليف معقد:** حزمة داخلية وشهادتان مختلفتان ومكتبات تحميل أصلية تزيد صعوبة التدقيق ولا تحسن الشفافية.
9. **ادعاءات النماذج غير قابلة للتحقق من التسميات:** لا ينبغي عد أسماء النماذج في الموارد إثباتًا للاتصال الفعلي بها.

### 9.2 قيود التحقق نفسها

- لم يُثبَّت APK المرجعي ولم يعمل على جهاز أو محاكٍ، ولم ترصد حزمة شبكة حيّة منه، ولم تُرسل بيانات تجريبية إلى API المرشح.
- لم يجرِ تحقق تشفيري كامل من كل مخططات توقيع APK، ولم أفكك جميع الأصناف البالغة 11,025 في `classes4.dex`؛ التحليل انتقائي وموجه بالميزات والمخاطر.
- بعض مخرجات DAD مشوهة بسبب التمويه؛ لذلك وُسمت الاستنتاجات غير المكتملة بوصفها مؤشرات لا حقائق تشغيلية.
- **أما المصدر القابل للتعديل فله سجل تحقق منفصل:** نجح تشغيل GitHub Actions رقم [`50269075749`](https://github.com/kinanmjeed88/Keyboard/actions/runs/50269075749) للالتزام `f6b45c07b420a0d0a6c688427e28607a925fa0e4` في `:app:assembleDebug` و`:app:testDebugUnitTest`، ونجح Job إقلاع المحاكي API 34. هذا بناء حقيقي باعتمادات وموارد Android، وليس فحص stubs، ويضم إصلاحات الخصوصية والنطاق والتعلم الأخيرة. كما نجح تشغيل سابق `50267704600` للالتزام `6d40b9b`؛ أما التشغيل المتوسط `50268863897` فأُلغي عند استبداله بدفع أحدث ولا يُحتسب نتيجة نجاح.
- الفحوص المحلية الإضافية ترجمت مجموعات مصدر مختارة ضد `android-35.jar` مع stubs خارج المستودع، وشغّلت Runner نقيًا؛ إنها مفيدة لكشف أخطاء Kotlin والسياسات لكنها لا تثبت Room أو دورة حياة IME أو اللمس أو الصوت. تفاصيل النطاق والنتائج في §10.5.

---

## 10. «النموذج المصدري المجاور» — حالة ما بعد التحديث الشامل

> هذا القسم عن مشروع Kotlin القابل للتعديل تحت `app/` فقط. الحزمة هنا `com.example.smartkeyboard`، وليس `starnest.aitype.aikeyboard.chatbot.chatgpt`. لا يمثل المصدر الأصلي لـAPK الذي حللته الأقسام السابقة، ولا يبرئ APK أو يدينه بناءً على ميزات هذا النموذج.

### 10.1 البنية والميزات الموجودة فعلًا

- أُعيد تنظيم المصدر الرئيسي تحت `app/src/main/java/com/example/smartkeyboard/` وتفكيك الملفات الكبيرة (`SmartKeyboardService` إلى ~600 سطر مع متحكمات `AiController`, `ToolStripController`, `ClipboardController`, `EmojiController`, `VoiceController`, و`PanelEditorHost`؛ و`SettingsActivity` إلى `SettingsComponents`, `AiConnectionSection`, `DictionarySettingsSection`, و`BackupSection`).
- مهام الكتابة في `AiTool` هي: تدقيق، رد على النص، رد من الحافظة، إعادة صياغة، اختصار، إطالة، تحسين الأسلوب، تغيير النبرة، وترجمة. لا يحوي هذا enum أدوات المحادثة المستقلة أو PDF أو YouTube أو الصور أو السفر أو المتاجر.
- `AiProvider` يستخدم Chat Completions مع رفض عناوين غير HTTPS وإعادة التوجيه، وحد 6,000 حرف للمدخل وسقف حجم محدد للرد (`512 KiB` للإكمال و`2 MiB` لقائمة النماذج)، ومهل 15s اتصال / 25s قراءة / 90s كلي. ويدعم اختياريًا **البث المتدرج (SSE Streaming)** عبر `aiStreamingEnabled` (معطل افتراضيًا) مع ارتداد آمن لردود JSON غير المتدفقة.
- **التشفير المباشر عبر Android Keystore (`KeystoreVault`):** أُزيلت اعتمادية `androidx.security:security-crypto:1.1.0-alpha06` المتقادمة، واستُبدلت بتشفير `AES-256-GCM` مباشر عبر `AndroidKeyStore` داخل مخزن مستقل (`smart_kb_secure_store`) يفشل بشكل مغلق عند أي خطأ ولا يعود إلى النص العادي. (التثبيتات القديمة التي كانت تستخدم `EncryptedSharedPreferences` ستحتاج إعادة إدخال مفتاح API مرة واحدة.)
- **النسخ الاحتياطي واستيراد القاموس:** حزمة `backup/` توفّر تصدير/استيراد JSON صريحًا بالإصدار 2 ومتحققًا منه دون كلمة مرور ودون تصدير مفتاح API، و`DictionaryFileImporter` يدمج قواميس UTF-8 ذريًا مع قراءة خلفية دون تضخيم عدادات الكلمات الموجودة.
- **الحافظة وسجلها:** `historyEnabled` معطّل افتراضيًا (opt-in)، وعند تفعيله يحتفظ `ClipHistory` بآخر 50 عنصرًا غير مثبت مشفّرًا عبر `KeystoreVault` مع **حذف تلقائي بعد 24 ساعة** للعناصر غير المثبتة. أما المثبتة فتبقى حتى حذفها يدويًا.
- **شريط الأدوات والإيموجي:** `ToolPanel` يدعم السحب والإفلات (Framework drag-and-drop) والنقر للتبديل مع الشريط العلوي، والخط المدمج `emoji2-bundled` يعمل دون اتصال مع تهيئة `EmojiCompat` قبل إنشاء المنتقي.
- **التخزين والتنبؤ المحلي (`LocalPredictor`):** Room الإصدار 2 مع `MIGRATION_1_2`، وتصحيح ربط الثنائيات المتسلسل عبر `BigramChainPolicy`، واستبدال استعلام N+1 في `suggestNextWord` باستعلام `LEFT JOIN` واحد (`topNextWithDisplay`)، وتحسين `Trie.suggest()` بخوارزمية branch-and-bound (`maxCount`) مع min-heap محدود للـTop-K مطابق تمامًا للفرز الكامل، وتطبيق سقف `MAX_WORDS = 50_000` بتنظيف أقل الكلمات تكرارًا وأقدمها في `learnCommitted()`.
- **الترجمة المطوّرة (`TranslationPanel` + `TranslationPolicy`):** حقل بحث داخلي يبقي لوحة المفاتيح مفتوحة تحته، واختيار مستقل للغة المصدر (افتراضيًا «كشف تلقائي»)، وتثبيت آخر اللغات المستخدمة، وتبديل مباشر لـ«ترجمة الحافظة» دون لصقها داخل الحقل.
- **سياسة الحقول الحساسة والتدقيق الصريح:**
  - `InputHelper` يوسّع الكشف الداعم عند وجود `NO_SUGGESTIONS` ليشمل رموز التحقق والحقول المالية (`OTP`, `CVV`, `CVC`, `IBAN`, `card`, `رقم البطاقة`, `رمز التحقق`, `كود التحقق`, وغيرها) دون تصنيف العبارات العادية خطأً.
  - مسار `android.R.id.paste` في الحقول الحساسة محظور افتراضيًا، ولا يُسمح به إلا بتفعيل خيار `allowSensitivePaste` صراحةً من الإعدادات.
  - `autoProofreadEnabled` (معطّل افتراضيًا) لم يعد يرسل النص تلقائيًا عبر الشبكة؛ بل يعرض زر تأكيد بضغطة واحدة في الشريط («تدقيق الجملة؟ اضغط للتأكيد»)، ما يحقق التوافق الكامل مع اشتراط الإجراء المباشر في §5.
- Manifest المصدر يعلن `INTERNET` و`RECORD_AUDIO` فقط، ويعطّل النسخ الاحتياطي، ويستثني `smart_kb_secure_store.xml` و`smart_kb_secure_prefs.xml` وملفات DB و`WAL/SHM` في `data_extraction_rules.xml`.
- **تنظيف المستودع:** أُزيلت ملفات الأرشيف الثنائية المقسّمة `DataApp/نوع الذكاء الصناعي.zip.001–.009` (~202 MB) لتخفيف المستودع بعد اكتمال التحليل، مع بقاء `DataApp/Keyboardai.txt` وملفات التخطيط المرجعية النصية السبعة تحت `app/src/test/resources/reference/`.

### 10.2 تفاصيل لوحة المفاتيح في المصدر

- اختبار إصابة اللمس لكل خلية، مع Cells متجاورة وVisual مقلص لتغطية منتصف الفراغ.
- مقبض ارتفاع 14dp ونصف فجوة 2dp، وسحب الارتفاع بين 180 و420dp مع حفظ مستقل للوضعين.
- النوافذ الثانوية بعد 400 مللي ثانية.
- حذف على `ACTION_DOWN` ثم تكرار بعد 400 مللي ثانية وكل 60 مللي ثانية، دون حذف إضافي مقصود على `ACTION_UP`.
- سحب شريط المسافة لمسافة 40dp لتبديل اللغة، مع Reset لـShift ومنع ghost keys عند تعدد اللمس.
- Enter يُحل عبر `EditorActionPolicy` من `EditorInfo` بدل افتراض سطر جديد دائمًا.

### 10.3 الحافظة في المصدر

- شريحة اللصق السريع منفصلة عن سجل الحافظة؛ الأولى مفعلة افتراضيًا والثاني **معطّل افتراضيًا (`historyEnabled = false`)**.
- عند تفعيل السجل يحفظ `ClipHistory` النص مشفّرًا عبر `KeystoreVault` (`AES-256-GCM`) لآخر 50 عنصرًا غير مثبت مع حذف تلقائي بعد 24 ساعة، بالإضافة إلى العناصر المثبتة.
- مسار `performContextMenuAction(android.R.id.paste)` محظور في الحقول الحساسة افتراضيًا، مع خيار صريح `allowSensitivePaste` في الإعدادات لمن يستخدم مدير كلمات مرور.

### 10.4 جدول المقارنة مع المواصفة والمرجع

الجدول التالي يقارن **المتطلب أو المرجع** بالكود القابل للتعديل. «موجود» تعني وجود التنفيذ في المصدر، وليست شهادة تشغيل على كل جهاز.

| البند | المرجع | الحالة في الكود | الملف والرمز الفعلي | ملاحظة |
|---|---|---|---|---|
| تدقيق النص والمعاينة والتراجع | المواصفة §3.1 | موجود | `AiController.kt`؛ `AiPreviewCard` | يدعم المعاينة والبث المتدرج الاختياري والتحقق من النطاق والمؤشر. |
| الرد على التعليقات من الحافظة | المواصفة §3.2 | موجود | `AiTask.ReplyToClipboard`؛ `ClipboardController` | الإرسال مرتبط بالإجراء الصريح فقط. |
| الاختصار والإثراء والنبرات | المواصفة §3.3 | موجود | `AiTask`؛ `TONE_PRESETS` | يشمل 6 نبرات جاهزة. |
| الترجمة الفورية | المواصفة §3.4 | موجود | `TranslationPanel.kt`؛ `TranslationPolicy.kt` | بحث داخلي، اختيار مصدر، تثبيت الأخيرة، وترجمة الحافظة مباشرة. |
| التعلم والاقتراح المحلي | المواصفة §3.5 | موجود | `LocalPredictor.kt`؛ `WordEntity.kt` | JOIN بلا N+1، ربط ثنائيات متسلسل، Trie branch-and-bound، سقف 50,000 كلمة وتنظيف. |
| رموز الإيموجي | المواصفة §3.6 | موجود | `EmojiController.kt`؛ `emoji2-bundled` | يعمل دون اتصال مع تجنب سباق `InitCallback` في 1.5.0. |
| التحكم بارتفاع الكيبورد | المواصفة §3.7 | موجود | `KeyboardView`؛ `SecurePrefs` | 180–420dp وحفظ مستقل لكل اتجاه. |
| الوضع الليلي والنهاري | المواصفة §3.8 | موجود | `themedContext`؛ values/values-night | ثلاثة أوضاع (`auto`/`light`/`dark`). |
| الفراغ وHit Box | المواصفة §3.9 | موجود | `KeyboardPlacementPolicy`؛ `KeyboardView` | هندسة مشتركة بين الرسم واللمس. |
| صف الاقتراحات الثابت | المواصفة §3.10 | موجود | `SuggestionToolbar.kt`؛ `ime_layout.xml` | 8 اقتراحات نصية صافية + زر تأكيد التدقيق عند الطلب. |
| الكتابة بالصوت | المواصفة §3.11 | موجود | `VoiceController.kt`؛ `VoiceHelper.kt` | `SpeechRecognizer` وإذن `PermissionProxyActivity` مرتبط بالجلسة. |
| صف الأرقام | المواصفة §3.12 | موجود | `Layouts.kt`؛ `AppSettings` | إخفاء وتبديل `123`/`١٢٣`. |
| تبديل العربي/الإنجليزي وRTL | المواصفة §3.13 | موجود | `SmartKeyboardService`؛ `Layouts.kt` | زر وسحب شريط المسافة مع ترتيب Arabic 101 الفيزيائي. |
| تشفير مفاتيح API | المواصفة §5 | موجود | `KeystoreVault.kt`؛ `SecurePrefs.kt` | `AES-256-GCM` مباشر عبر Android Keystore بلا `security-crypto` alpha. |
| HTTPS والمهل وسقف الرد | المواصفة §5 و§9 | موجود | `ChatEndpoint.kt`؛ `AiProvider.kt` | HTTPS + منع redirects + 15/25/90s + قراءة ردود محدودة + بث اختياري. |
| عزل الحقول الحساسة | المواصفة §5 و§9 | موجود | `InputHelper.kt`؛ `SmartKeyboardService.editContextMenu` | يشمل تلميحات OTP/CVV/IBAN والبطاقات؛ لصق الحساس معطل افتراضيًا (خيار صريح). |
| سياسة إرسال البيانات | المواصفة §5 | موجود | `AiController.scheduleAutoProof`؛ `SuggestionToolbar.showActionPrompt` | لا يوجد إرسال تلقائي صامت؛ حتى اقتراح التدقيق يتطلب نقرة تأكيد صريحة. |
| الاحتفاظ المحدود بالحافظة | المواصفة §5 | موجود (خيار opt-in) | `SecurePrefs.historyEnabled`؛ `ClipHistory.kt` | معطل افتراضيًا، وحذف تلقائي بعد 24 ساعة لغير المثبّت عند تفعيله. |
| عدم تسجيل النصوص والمفاتيح | المواصفة §5 | موجود | فحص مصادر `app/src/main/java` | لا يوجد `Log` أو طباعة لنصوص أو مفاتيح. |
| النسخ الاحتياطي واستخراج البيانات | Manifest و§5 | موجود | `AndroidManifest.xml`؛ `data_extraction_rules.xml` | يستبعد `smart_kb_secure_store.xml` و`smart_kb_secure_prefs.xml` وDB وWAL/SHM. |
| الاختبارات والتحقق | المواصفة §9 | موجود | `app/src/test` و`app/src/androidTest` و`.github/workflows/build.yml` | اختبارات `MockWebServer` HTTPS، `TranslationPolicy`، `BigramChainPolicy`، `Trie` 50k، تلميحات الحقول الحساسة، وترحيل `MIGRATION_1_2`. |

### 10.5 الاختبارات والتحقق

- تُشغّل اختبارات الوحدات (`:app:testDebugUnitTest`) واختبارات المحاكي (`:app:connectedDebugAndroidTest` على API 34) وتوقيع الإصدار (`:app:assembleRelease`) آليًا عبر GitHub Actions (`.github/workflows/build.yml`).
- تغطي الاختبارات الجديدة: `AiProviderTest` (HTTPS `MockWebServer` + أخطاء 401/410/429/500 + منع تسريب المفتاح + رفض التحويلات وHTTP + سقف المدخل والرد + JSON تالف + بث SSE والارتداد لـJSON + `listModels`)، و`TranslationPolicyTest`، و`BigramChainPolicyTest`، واختبار 50,000 كلمة وتساوي الترتيب في `TrieTest`، وتلميحات الحقول المالية/التحقق في `ImePolicyTest`، واختبار ترحيل Room الفعلي في `DictionaryMigrationTest`.

### 10.6 الفجوات المتبقية ومخاطر التحقق الجهازي

1. **اختبارات التوافق على أجهزة حقيقية متعددة:** سلوك `InputConnection` في تطبيقات مراسلة ومتصفحات متعددة، والميكروفون الفعلي، وقياس زمن الظهور والذاكرة.
2. **ترحيل `EncryptedSharedPreferences`:** الانتقال من مخزن `security-crypto` القديم إلى `KeystoreVault` (`smart_kb_secure_store`) يتطلب من المستخدم إعادة إدخال مفتاح API مرة واحدة.
3. **اتصال AI حي بمزوّدين فعليين:** اختُبر العميل عبر `MockWebServer` محليًا بـHTTPS، وليس عبر حسابات مزوّدين حيّة.

## 11. أولويات المعالجة والتوصيات

### للمستخدم الآن

1. تجنب كلمات المرور والبطاقات والمستندات الخاصة وبيانات العمل في هذا البناء.
2. إذا أُدخلت بيانات حقيقية، فالأحوط تغيير كلمات المرور والرموز التي مررت عبره، ومراجعة بيانات التطبيق والنسخ الاحتياطي، وتثبيت مصدر موثوق بعد إصلاح المشكلة.
3. لا تعتمد على عبارات «خاص تمامًا» أو أسماء النماذج في الواجهة كبديل عن سياسة خصوصية قابلة للتحقق.
4. لا تدخل معلومات سرية في Knowledge Source، خصوصًا مع تحذير المشاركة مع مستخدمين آخرين.

### للمطور/فريق الأمان

| الترتيب | الإجراء |
|---|---|
| 1 | إزالة TrustManager المتساهل وHostnameVerifier الذي يعيد true، واستعادة تحقق TLS الافتراضي واختباره |
| 2 | وقف استخدام مدير كلمات المرور الحالي للبيانات الحقيقية إلى حين تشفيره؛ استخدام Android Keystore مع تشفير حقلي مدروس أو SQLCipher مُهيأ صحيحًا، وحماية المفاتيح من الاستخراج |
| 3 | استبعاد قواعد كلمات المرور والحافظة والسجلات الحساسة وملفات WAL/SHM من النسخ الاحتياطي واستخراج البيانات، وتقليل الاحتفاظ وإتاحة الحذف الحقيقي |
| 4 | ضبط `cleartextTrafficPermitted="false"` إلا لنطاق تطوير معزول لا يصل إلى الإنتاج |
| 5 | إزالة أي مفاتيح خاصة أو أسرار API مضمّنة في APK، وعدم الإرجاع إلى النص الأصلي عند فشل فك التشفير؛ يجب أن يفشل النظام بشكل مغلق fail-closed |
| 6 | توثيق مصفوفة بيانات: ما الذي يُقرأ من IME/الحافظة/ميكروفون/كاميرا/ملفات، وأين يُعالج، وإلى أي مزود يُرسل، ومدة الاحتفاظ والحذف |
| 7 | تقليل الصلاحيات وحزم SDK الإعلانية والتحليلية غير الضرورية، ومراجعة تهيئتها وسلامة البيانات |
| 8 | توحيد البيانات الوصفية للغات وقوائم الرموز والترجمة العربية وإزالة التكرارات |
| 9 | التحقق من الخارج والداخل بـ`apksigner` ومقارنة بصمات الإصدار الرسمي، ثم اختبار ديناميكي معزول ببيانات وهمية لرصد الشبكة وسلوك المكتبات الأصلية |

---

## 12. الخلاصة

التطبيق الذي في `DataApp` واسع الميزات بدرجة كبيرة، ويتجاوز الكيبورد التقليدي إلى منصة كتابة ومحادثة وإنتاجية وAI متعددة الوسائط. لكن اتساع الميزات يقابله سطح بيانات واسع وصلاحيات وصول واسعة، مع تعقيد في التغليف وضعف خطير في تحقق TLS، وغياب تشفير ظاهر في مسار إضافة/تعديل `Login` العادي الذي تتبعته من الواجهة حتى DAO، مع حاجة إلى حصر بقية مسارات البطاقة والاستيراد واختبارها عمليًا.

لذلك الحكم المتوازن هو:

- **من حيث الوظائف:** بنية غنية وكتالوجات واسعة وواجهات كثيرة، مع الحاجة إلى اختبار تشغيلي لتأكيد عمل كل ميزة.
- **من حيث الجودة:** تباينات واضحة في البيانات الوصفية والترجمة وقوائم اللغات والتوثيق.
- **من حيث الأمان والخصوصية:** البناء الذي فُحص **غير مناسب للبيانات الحساسة** قبل معالجة النتائج الحرجة والعالية.
- **من حيث العلاقة بالمستودع:** `app/` نموذج مصدري مجاور مستقل ومبسط، ولا ينبغي استخدامه لتبرئة APK أو لنسبه إليه.
