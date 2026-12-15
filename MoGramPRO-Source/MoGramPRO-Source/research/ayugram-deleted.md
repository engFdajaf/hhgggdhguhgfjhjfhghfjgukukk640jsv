# AyuGram4A — سجل الرسائل المحذوفة

**الخلاصة الموثقة:** المصدر الرسمي الحالي هو [AyuGram/AyuGram4A](https://github.com/AyuGram/AyuGram4A)، فرعه الافتراضي `rewrite`. README يصف حفظ الرسائل كتاريخ دائم لا كـ cache، ويذكر «Messages history (flexible)» وmarks قابلة للتخصيص. الميزة مبنية على التقاط محلي للرسالة قبل/عند معالجة إشعار الحذف، ثم حفظ نسخة في Room؛ ليست استرجاعًا لرسالة محذوفة من خادم Telegram.

## السلوك والبيانات

`AyuConfig.java` (82–96، 146–157) يضبط حفظ المحذوفات افتراضيًا `true`، ويفصل حفظ سجل التعديلات؛ اختيار حفظ الرسائل من البوتات يتحكم به `saveForBots`، وهو افتراضيًا true (92). `AyuMessagesController.java` (146–172) يمنع التسجيل إن أوقف الإعداد أو كان البوت مستثنى، ويتجنب التكرار بحسب المستخدم/الحوار/الموضوع/معرّف الرسالة. ينسخ وقت الالتقاط والحقول والوسائط عبر `AyuMessageUtils.map` و`mapMedia`، ويضيف التفاعلات إذا `saveReactions` مفعّل (افتراضيًا true؛ `AyuConfig.java` 94–95). ملفات التحويل نفسها مستوردة من `com.radolyn.ayugram.proprietary.AyuMessageUtils` وغير موجودة في الريبو، لذلك لا يمكن الجزم بتفاصيل التحويل أو أنواع الوسائط التي تنجح.

الكيان `AyuMessageBase.java` (12–50) يعرّف metadata: user/dialog/grouped/peer/from/topic/message IDs، تاريخ الرسالة ووقت إنشاء سجل الالتقاط، flags، edit date/views، بيانات forward، reply، النص وTL entities، مسارات media/thumbnail، document type/serialized attributes وmime type. `DeletedMessage` يضيف مفتاح `fakeId`. مخطط Room 13 (`TMessagesProj/schemas/com.radolyn.ayugram.database.AyuDatabase/13.json`, 70–71 وما يليها) يسجل جدول `DeletedMessage` وحقولًا مثل `userId`, `dialogId`, `messageId`, `date`, `deletedDate`, `text`, `mediaPath`, `flags`, `editDate`, `out`. تحفظ التفاعلات في كيان/جدول منفصل مرتبط بـ fake ID، مع count وchosen وemoji أو custom document (`AyuMessagesController.java` 170–197؛ `DeletedMessageFull.java` 17–25).

## الالتقاط والعرض والاحتفاظ

في تحديثات Telegram، `MessagesController.java` يجمع `TL_updateDeleteMessages` إلى حوار مجهول `0` (14289–14299) و`TL_updateDeleteChannelMessages` إلى حوار القناة (14777–14791). Hook AyuGram قبل معالجة الحذف، يعمل عند وجود `deletedMessages` والإعداد فعالًا، ويحاول حل الحوار 0 من التخزين المحلي ثم يجلب كل رسالة بـ `MessagesStorage.getMessage` ويستدعي `onMessageDeleted`؛ بعدها يرسل إشعارًا محليًا لإبطال الواجهة (15192–15233). وجود الرسالة محليًا إذن مدخل ظاهر في هذا المسار، لكن شرط النجاح الدقيق عند كون الرسالة null غير قابل للإثبات دون كود `AyuMessageUtils` و`AyuSavePreferences` الكامل.

هناك مسار خاص للمحادثات السرية/رسائل TTL في `SecretChatHelper.java` (116–145) يقرأ الرسائل من التخزين قبل حذفها اعتمادًا على random IDs. كما أن `MessagesController.deleteMessages` يتعامل مع الرسائل السرية وTTL والحذف اليدوي لسجل محذوف سابق (6103–6172). إعداد الحفظ يغيّر `ChatObject.isNotInChat` كي لا يعتبر العضو المطرود/المغادر خارج المحادثة بالطريقة المعتادة (1661–1671)، ما يسمح بتحميل بعض بيانات الحوار بعد الطرد، لكنه لا يعيد محتوى حذف الخادم.

العرض المؤكد المتاح من الكود هو علامة `ayuDeleted` داخل نافذة تفاصيل الرسالة: `MessageDetailsPopupWrapper.java` (94–103) تستعلم من قاعدة Ayu وتعرض تاريخ الالتقاط/الحذف. DAO يدعم جلب رسالة بعينها أو نطاق IDs مع `LIMIT` يمرره المستدعي، أو مجموعة grouped ID (`DeletedMessageDao.java` 22–47). لا أجد في الملفات المفتوحة شاشة أرشيف محذوفات مستقلة أو ضمانًا لطريقة ترتيبها؛ لا ينبغي اعتبارها مثبتة من هذا المصدر. يوجد زر إعداد «SaveDeletedMessages» (`AyuGramPreferencesActivity.java` 410–412).

لا يظهر حد زمني أو سقف ثابت أو مهمة تنظيف تلقائي في DAO/المواضع التي فُحصت. استعلام النطاق يطبق حدًا يحدده caller، وسجل بعينه يمكن حذفه صراحة؛ `AyuMessagesController.delete` يحذف كذلك ملف الوسائط المرتبط (220–235). لذلك الأدق: لم يوثق الكود المفحوص retention/limit عالميًا، وليس أن السجل غير محدود قطعًا.

## القيود وخطافات النقل إلى MoGram Lite

المسارات الأساسية للنقل هي: تجميع `TL_updateDeleteMessages` و`TL_updateDeleteChannelMessages` في `MessagesController.processUpdates`، التقاط الرسالة من `MessagesStorage` قبل مسحها، حفظها في قاعدة مستقلة `AyuDatabase` عبر `AyuMessagesController`, ثم إظهار علامة/تفاصيل الحذف في `MessageDetailsPopupWrapper`. راعِ الحوارات مجهولة الهوية للقناة/الحوار 0، ومفاتيح الحساب والحوار والموضوع والرسالة، وإشعار invalidation؛ مسار secret chat منفصل.

الحد التقني: Telegram update deletion لا يحمل نص الرسالة الأصلية في هذا المسار؛ العميل يحتاج نسخة سابقة مخزنة محليًا عند وصول update. بناءً على hook الذي يجلب الرسالة من التخزين، إذا لم تكن النسخة محليًا وقتها فلا يوجد في هذا المصدر سبيل لاستعادتها من update نفسه. هذا استنتاج مباشر من شكل الكود، وليس تصريحًا من AyuGram عن كل الحالات. كذلك يفصل README صراحة أن `AyuMessageUtils` و`AyuHistoryHook` مطلوب تطبيقهما عند عمل fork (README قسم How to build، البنود 2–3)، و`AyuHistoryHook` غير موجود في الشجرة الحالية. لذلك المصدر المفتوح لا يكشف المنطق الكامل ولا يجوز نسخه سطرًا بسطر اعتمادًا عليه وحده.

## المصادر

- [المستودع وREADME الرسمي](https://github.com/AyuGram/AyuGram4A) — `README.md`, قسم What's this fork even about? وFeatures list وHow to build.
- [AyuConfig.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuConfig.java) — 81–96، 146–170.
- [AyuMessagesController.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java) — 146–197، 208–235.
- [AyuMessageBase.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/entities/AyuMessageBase.java) — 12–50؛ [DeletedMessageDao.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/DeletedMessageDao.java) — 22–47؛ [Room schema 13](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/schemas/com.radolyn.ayugram.database.AyuDatabase/13.json) — 70 وما بعدها.
- [MessagesController.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java) — 6103–6172، 14289–14300، 14777–14791، 15192–15233.
- [SecretChatHelper.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/SecretChatHelper.java) — 116–145؛ [ChatObject.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/ChatObject.java) — 1661–1671.
- [MessageDetailsPopupWrapper.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/exteragram/messenger/components/MessageDetailsPopupWrapper.java) — 94–103؛ [AyuGramPreferencesActivity.java](https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/preferences/AyuGramPreferencesActivity.java) — 410–412.