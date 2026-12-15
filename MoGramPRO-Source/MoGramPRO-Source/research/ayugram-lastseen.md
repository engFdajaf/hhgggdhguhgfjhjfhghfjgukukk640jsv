# AyuGram4A — سجل آخر ظهور/النشاط

## الخلاصة الموثقة

المستودع الرسمي هو [AyuGram/AyuGram4A](https://github.com/AyuGram/AyuGram4A)، والفرع الافتراضي `rewrite`. صفحة README تعرّف المشروع كفورك exteraGram، وتذكر ميزات مثل وضع التخفي وسجل الرسائل، لكنها لا تذكر «Last-seen history» كميزة ولا تصف إعدادًا أو شاشة لها [1]. فحص ملفات Java وموارد الواجهة في الفرع الحالي لم يُظهر تنفيذًا مخصصًا لتسجيل تاريخ آخر ظهور. لذلك لا يوجد سند رسمي في الشفرة المتاحة يثبت مين بيتسجل، معدل التحديث، دقة الوقت، مدة الاحتفاظ، أو شكل واجهة سجل مستقل.

الكود العام من Telegram داخل المشروع يعالج تحديث `TL_updateUserStatus` في `MessagesController.java`، ويحدّث حالة المستخدم الحالية. تحديدًا يحوّل `TL_userStatusRecently/LastWeek/LastMonth` لقيم انتهاء اصطناعية `-100/-101/-102` ثم يسند الحالة لـ`currentUser.status`، وذلك في السطور 15341–15361 تقريبًا [2]. هذا مسار استقبال/تحديث الحالة الحالية، مش دليل على حفظ سجل تاريخي. أما شاشة الخصوصية القياسية لآخر ظهور فهي إعداد من يمكنه رؤية آخر ظهورك، وليست سجل متابعة للآخرين [3].

## القيود والاعتبارات للتنفيذ في MoGram Lite

- **مؤكد من الشفرة:** نقطة مناسبة للالتقاط هي مسار معالجة `TL_updateUserStatus` في `MessagesController.java`؛ يجب أخذ الحالة الأصلية والتوقيت وقت وصول التحديث قبل أي تحويل لـ`expires` إلى قيم تقريبية، ثم حفظ الحدث محليًا.
- **غير مثبت في AyuGram4A:** لا توجد في الملفات المفحوصة واجهة سجل، قاعدة بيانات أحداث، سياسة احتفاظ، أو مهمة polling. لا تنقل قيمًا أو إعدادات مفترضة على أنها سلوك أصلي.
- **قيد بروتوكولي معروف من دلالات حالات Telegram الممثلة هنا:** الحالات `recently/within a week/within a month` لا تكشف توقيتًا دقيقًا؛ لا يمكن للتطبيق استنتاج وقت الدخول/الخروج الحقيقي منها. كما أن تحديثات العميل لا تضمن التقاط كل انتقال إذا كان التطبيق غير متصل أو لم يستلم/يعالج التحديث. بناء سجل زمني دقيق من استعلامات متكررة ليس مضمونًا من API؛ لا تُعامل غياب حدث كدليل أن المستخدم لم يكن Online.
- **ملاحظة مصدر:** README الحالي يصف AyuGram4A بأنه فورك exteraGram، ويقول إن مزايا exteraGram الاحتكارية غير مضمنة [1]. كما تشير تعليمات بناء الفورك إلى ضرورة تنفيذ `AyuMessageUtils` و`AyuHistoryHook`، أي أن بعض وظائف السجل قد تتطلب كودًا غير مشمول؛ لا يثبت هذا تحديدًا أن ميزة آخر ظهور هي المقصودة.

## المصادر

[1]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/README.md "README المستودع الرسمي لـ AyuGram4A" — سطور 10–20، 39–52، 98–105.

[2]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java "معالجة تحديث حالة المستخدم" — `TL_updateUserStatus`، السطور 15341–15361.

[3]: https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/ui/PrivacySettingsActivity.java "صف إعداد آخر ظهور ضمن إعدادات الخصوصية" — `lastSeenRow`، السطور 624–627 وقراءة الصف قرب 921–928.

[4]: https://core.telegram.org/constructor/userStatus "تعريفات Telegram لبُنى حالة المستخدم" — `userStatusOnline`, `userStatusOffline`, والحالات التقريبية.
