# AyuGram4A — سجل نسخ الرسائل المعدلة

المستودع الرسمي هو [AyuGram/AyuGram4A](https://github.com/AyuGram/AyuGram4A)، الفرع الافتراضي `rewrite`. يصف README ميزة حفظ تاريخ الرسائل، ويقول إن التاريخ محفوظ لا مجرد cache (README.md، الأسطر 9–16 و39–46). الروابط أدناه مباشرة للملفات في الفرع الرسمي.

## ما يثبته الكود

- **ما يُحفظ:** عند وصول الرسالة المعدلة، تُقارن الحالة القديمة المحفوظة محليًا بالجديدة؛ لو اختلف النص أو الوسيط، ينشئ التطبيق سجل `EditedMessage` من نسخة الرسالة القديمة، ينسخ النص/الوسائط عبر `AyuMessageUtils` ثم يدرجه في Room DB. عند تطابق النص والوسيط لا يسجل مراجعة جديدة ( `MessagesStorage.java` 13520–13547؛ `AyuMessagesController.java` 88–128). لذلك السجلات تمثل النسخ السابقة التي اعترضها التطبيق محليًا، لا نسخًا تاريخية يسترجعها من Telegram. لا يظهر حد أعلى لعدد المراجعات في DAO، ولا سياسة حذف/مدة احتفاظ في هذه الاستعلامات.
- **المرفقات:** كيان `AyuMessageBase` يخزن نصًا وكياناته، معرّفات الحوار/الرسالة والموضوع، وقت الالتقاط `entityCreateDate`، وحقول مسارات/بيانات الوسائط والـ thumbnails/attributes (الأسطر 12–50). عند تغيّر الوسيط، يعالج controller مسار المرفقات؛ DAO يحدث المسارات ذات الصلة بحسب الرسالة (controller 111–125؛ DAO 21–28). لا يمكن الجزم من هذه الملفات بأن كل محتوى الوسائط يبقى متاحًا في كل الظروف.
- **العرض:** قائمة سياق الرسالة تضيف «سجل التعديلات» فقط إذا كانت الرسالة واردة من شخص آخر وكانت لها مراجعة محلية (`ChatActivity.java` 24237–24251)، والاختيار يفتح `AyuMessageHistory` (`25860–25868`). الشاشة تجلب السجلات باستخدام معرف المستخدم الحالي + `dialog_id` + `message id`، وتعرض كل Revision كسطر في قائمة؛ DAO يعيدها بترتيب `entityCreateDate` تصاعديًا، أي الأقدم أولًا (`AyuMessageHistory.java` 41–50 و169–207؛ `EditedMessageDao.java` 21–31). تحديث نسخة جديدة يرسل Notification لتحديث القائمة (controller 125–129؛ History 110–128).
- **تعدد التعديلات:** لكل تعديل فعلي يُدرج snapshot مستقل، ولا يستبدل آخر snapshot. واجهة العرض تستعلم جميع السجلات للرسالة ثم ترتبها زمنيًا. لا يظهر استعلام limit لعرض المراجعات.
- **الفصل بين المحادثات:** المفتاح المنطقي في الاستعلامات يشمل `userId`, `dialogId`, و`messageId`؛ بالتالي لا تخلط رسائل تحمل نفس الرقم في محادثات مختلفة. الشاشة نفسها مربوطة برسالة/حوار واحد ولا يوجد في هذا المسار تجميع لسجل شامل عبر المحادثات. `topicId` موجود في كيان التخزين، لكنه ليس جزءًا من استعلام `getAllRevisions`؛ الحوار + رقم الرسالة هما ما يحدد الاستعلام هنا.
- **إعداد:** مفتاح `saveMessagesHistory` افتراضيه `true`، وله toggle في إعدادات AyuGram (`AyuConfig.java` 81–84, 159–170؛ `AyuGramPreferencesActivity.java` 410–414). الإعداد يطبق أيضًا استثناء bot بحسب `saveForBots`؛ افتراضيه true (AyuConfig 159–170).

## Hooks وبيانات مهمة للنقل إلى MoGram Lite

نقطة التقاط التعديل الظاهرة في كود Telegram المدمج هي مسار استبدال الرسالة المحلية في `MessagesStorage.java` عند `load_type == -2`، حيث ما زالت `oldMessage` متاحة قبل الحفظ؛ هناك تُستدعى `AyuMessagesController.onMessageEdited(oldMessage, message)` عند تغير النص أو الوسيط (13520–13547). كما توجد معالجة «force» في مسار تنظيف/استبدال الوسائط لإبقاء نسخة قبل تفريغ الوسيط (MessagesStorage 4245–4267). العرض يتطلب دمج قائمة context menu وfragment في `ChatActivity.java`.

النموذج المقترح للنقل المستند إلى الكود: جدول Revision مستقل يتضمن `userId/dialogId/messageId/entityCreateDate` ومحتوى النص/الـ entities والوسائط، مع DAO لإدراج جميع النسخ واسترجاعها مرتبة تصاعديًا. يجب نقل منطق snapshot قبل overwrite، والتقاط تعديل الوسائط، وإضافة عرض القائمة/التنقل والتحديثات، وربط toggle الإعداد.

**نقطة مهمة:** README يذكر صراحة ضرورة تنفيذ `AyuMessageUtils` و`AyuHistoryHook` عند عمل fork مخصص (الأسطر 98–104). مصدر المستودع المفتوح يحيل إلى `com.radolyn.ayugram.proprietary` ولا يحتوي تنفيذ هذين الكلاسين؛ لذا تفاصيل مطابقة message fields، تحميل الرسائل التاريخية، ودمج/ترشيحها في hook غير قابلة للتحقق من هذا المستودع. لا ينبغي نقلها بالتخمين.

## حدود Telegram/الخادم وما يظل استنتاجًا

**مثبت:** آلية حفظ المراجعات المعروضة محلية، عبر Room DAO؛ المسار يقرأ الحالة القديمة من قاعدة الرسائل المحلية قبل الاستبدال. README يقول إن AyuSync يستطيع مزامنة message history (السطر 80–84)، لكن هذه الملفات لا تثبت بروتوكول المزامنة أو ضمان اكتمال تاريخ التعديلات.

**استنتاج محدود:** إذا لم يكن MoGram/AyuGram مثبتًا أو لم يكن لديه snapshot محلي عند حدوث تعديل (مثل تغييرات تمت أثناء عدم تشغيله قبل مزامنة الحالة الجديدة)، فالآلية الظاهرة لا تملك نسخة قديمة محلية لتسجيلها. كذلك لا توجد هنا واجهة Telegram API لاسترجاع تاريخ تعديلات قديم؛ لذلك لا يصح افتراض أن الخادم يعيد كل النسخ. يلزم اختبار تحديثات Telegram وفروع التخزين الفعلية في MoGram Lite، خصوصًا التعديلات التي تحدث عبر عميل آخر أو أثناء عدم الاتصال. السرية/المحادثات السرية لها مسار مغاير في `ChatActivity` للـ history hook (15795–15905)، لكن لا يوجد ما يثبت ضمن الملفات المتاحة دعم سجل التعديلات لهذه المحادثات تحديدًا.

## المراجع المباشرة

- [المستودع الرسمي وREADME](https://github.com/AyuGram/AyuGram4A) — README.md: 9–16، 39–46، 80–104.
- [AyuMessagesController.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java) — `onMessageEditedInner` 88–129؛ الاستعلامات 201–205.
- [MessagesStorage.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/MessagesStorage.java) — التقاط snapshot 13520–13547؛ force hook 4245–4267.
- [EditedMessageDao.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/EditedMessageDao.java) — `getAllRevisions` 21–22، `getLastRevision` 27–31.
- [AyuMessageBase.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/entities/AyuMessageBase.java) — حقول النموذج 12–50.
- [EditedMessage.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/entities/EditedMessage.java) — جدول Room والـ primary key 15–18.
- [AyuMessageHistory.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/AyuMessageHistory.java) — الاستعلام/القائمة 35–50، 110–128، 169–207.
- [ChatActivity.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java) — hook قائمة السياق 24237–24251؛ فتح الشاشة 25860–25868.
- [AyuConfig.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuConfig.java) — default والتصفية 81–84، 159–170.
- [AyuGramPreferencesActivity.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/preferences/AyuGramPreferencesActivity.java) — مفتاح الإعداد 410–414.
