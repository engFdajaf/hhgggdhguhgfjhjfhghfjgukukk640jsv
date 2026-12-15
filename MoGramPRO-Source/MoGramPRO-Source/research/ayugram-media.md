# AyuGram4A — حفظ مرفقات الرسائل المعدّلة والمحذوفة

## الخلاصة المدعومة بالمصدر

المستودع الرسمي هو [AyuGram/AyuGram4A](https://github.com/AyuGram/AyuGram4A)، والفرع الافتراضي `rewrite`. الـREADME يعرّف AyuGram بأنه يحفظ سجل الرسائل محليًا، ويذكر `Messages history (flexible)`، لكنه لا يشرح سياسة تخزين المرفقات بالتفصيل. المصدر المفتوح يثبت وجود مفاتيح مستقلة لحفظ الرسائل المحذوفة وسجل التعديلات، ومفتاح لحفظ الميديا ضمن إعدادات Message Saving. [1] [2]

`AyuMessagesController` يسجل التعديل/الحذف عبر `onMessageEdited` و`onMessageDeleted`، ويحوّل الميديا عبر `AyuMessageUtils.mapMedia(...)` قبل إدراج سجل التعديل أو الحذف في قاعدة Ayu. لكل سجل حقلا `mediaPath` و`hqThumbPath`، مع بيانات وصفية للنوع وMIME والوثيقة والمصغرات. هذا يثبت تخزين مرجع المسار والبيانات في السجل؛ تفاصيل نسخ الملف الفعلية غير قابلة للتحقق من الملفات المفتوحة لأن تنفيذ `AyuMessageUtils` ليس موجودًا ضمن الشجرة المفتوحة. [3] [4]

مسار المجلد المعرّف هو مجلد التنزيلات العام ثم `AyuGram/Saved Attachments`، ويُنشأ داخله `.nomedia`. المصدر لا يعرض اختيار مجلد أو حدًا للحجم/عدد العناصر أو مدة احتفاظ تلقائية. يوجد إجراء «Clear Ayu database» يمسح قاعدة البيانات ويعيد إنشاءها، لكنه لا يثبت حذف ملفات المرفقات من المجلد. حذف سجل رسالة محذوفة فردية يحذف ملف `mediaPath` إن وجد، مع تسجيل الخطأ فقط عند الاستثناء. [3]

تحديد الأنواع الذي أمكن توثيقه هو مساعد `AyuUtils.isMediaDownloadable`: صور، فيديو، فيديو دائري، GIF/GIF حديث، والوسائط السرية؛ وعند `toGalleryOnly == false` يضيف المستندات والموسيقى والرسائل الصوتية. هذا helper مستخدم بمسار قابلية تنزيل/إعادة توجيه، وليس دليلًا كافيًا وحده على أن كل نوع منها يُنسخ إلى `Saved Attachments` عند الحذف/التعديل. [5]

## الضوابط الظاهرة

- `saveDeletedMessages` و`saveMessagesHistory` مفاتيح منفصلة، وكلاهما افتراضيًا `true` في `AyuConfig`.
- إعدادات Message Saving تتضمن `saveMedia` (افتراضيًا `true`) وتقسيمات حسب نوع المحادثة: دردشة خاصة، قناة عامة/خاصة، ومجموعة عامة/خاصة. الافتراضيات هي تشغيل الخاص/القناة الخاصة/المجموعة الخاصة، وإيقاف القناة العامة/المجموعة العامة.
- توجد خيارات تنسيق الرسالة والتفاعلات والحفظ للمحادثات مع البوتات؛ هذه ليست حدود تخزين أو سياسات تنظيف.
- لا أجد في الكود الظاهر تحكمًا بوجهة المجلد، أو حد مساحة/حجم، أو صلاحية زمنية، أو تنظيفًا تلقائيًا. لا أستنتج عدم وجودها في كل أجزاء البناء، لأن بعض التنفيذ غير متاح.

## نقاط التنفيذ والقيود المهمة عند النقل إلى MoGram Lite

اربط التقاط حدث التعديل قبل فقد النسخة القديمة من `TLRPC.Message`، والتقاط الحذف قبل إزالة الرسالة من التخزين/الواجهة؛ استدعاءات Ayu المقابلة تأخذ `AyuSavePreferences` وتُسجل مراجعات في قاعدة محلية. يلزم تصميم بديل شفاف لـ`AyuMessageUtils.mapMedia` لإنشاء نسخة مستقلة آمنة، وتخزين المسار/البيانات الوصفية وربطها بسجل الرسالة. نقطة نسخ الملف الدقيقة ليست متاحة في المصدر العام المفتوح الذي فُحص، فلا تنقل التنفيذ باعتباره معلومًا.

عمليًا، لا يمكن استرجاع بايتات مرفق غير موجودة محليًا من مجرد معرف رسالة أو تحديث حذف/تعديل: يلزم أن يكون الملف قد نُزّل أو أن تظل مراجع Telegram صالحة وقابلة للاستخدام. تحديث الخادم بعد الحذف قد لا يتضمن كائن الوسيط القديم كاملًا؛ لذلك يجب التقاطه من حالة العميل قبل زواله، مع اعتبار هذا قيد تنفيذ/بروتوكول لا ضمانًا من AyuGram. القيود الدقيقة للتنزيل من Telegram غير موثقة في الملفات المذكورة. كذلك ينبغي مراعاة تخزين Android العام وسياسات scoped storage/أذونات الإصدار المستهدف؛ الكود يستخدم `Environment.getExternalStoragePublicDirectory`, ولا يبرهن وحده أن المسار قابل للكتابة على كل إصدار Android حديث.

في النسخة الظاهرة، أخطاء حفظ التعديل والحذف تلتقط وتُسجل عبر `Log` و`FileLog`؛ لا يظهر رجوع للمحاولة أو تنبيه للمستخدم في هذه الدوال. إنشاء `.nomedia` يتجاهل IOException. استثناء حذف المرفق يُسجل ولا يوقف العملية. إجراء تنظيف قاعدة Ayu لا يظهر أنه يمر على ملفات مجلد المرفقات، ما قد يترك ملفات يتيمة. هذه استنتاجات من حدود الكود المحدد، وليست ضمانًا عن وظائف أخرى.

## المراجع

[1]: https://github.com/AyuGram/AyuGram4A "المستودع الرسمي وREADME"
[2]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuConfig.java#L81-L92 "AyuConfig.java — مفاتيح الحفظ والقيم الافتراضية"
[3]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java#L34-L60 "AyuMessagesController.java — مجلد المرفقات وتهيئته"
[4]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java#L70-L173 "AyuMessagesController.java — التقاط التعديل والحذف وحفظ السجلات"
[5]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuUtils.java#L256-L287 "AyuUtils.java — تصنيف الوسائط القابلة للتنزيل"
[6]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/preferences/MessageSavingPreferencesActivity.java "MessageSavingPreferencesActivity.java — تحكمات حفظ الميديا حسب نوع الدردشة"
[7]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/entities/AyuMessageBase.java#L39-L50 "AyuMessageBase.java — الحقول المخزنة لمسارات وبيانات الميديا"
[8]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java#L220-L245 "AyuMessagesController.java — حذف مرفق/تنظيف قاعدة Ayu"
[9]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/README.md#L98-L105 "README.md — البناء والتنبيه إلى تنفيذ AyuMessageUtils وAyuHistoryHook"
