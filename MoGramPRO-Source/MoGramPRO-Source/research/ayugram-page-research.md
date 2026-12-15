# موجز بحث: ميزات AyuGram4A وإمكان نقلها إلى MoGram Lite

## منهج القراءة

هذا الموجز يلخص الأدلة المتاحة من المستودع الرسمي المفتوح لـAyuGram4A، لا افتراضات مستنتجة من عنوان لقطة الشاشة. **عند التعارض، يجب أن تتقدم الشيفرة المنشورة على الافتراضات أو أوصاف الواجهة غير المثبتة.** كما أن غياب ميزة من الملفات المفحوصة لا يثبت استحالتها في إصدار آخر أو مكوّن غير منشور. روابط المصدر أدناه تُستخدم للاستشهاد المباشر.

## 1. الرسائل المحذوفة

**ما يفعله الأصل:** يلتقط العميل الرسالة المحذوفة من التخزين المحلي عند معالجة إشعار الحذف، ثم يحفظها في قاعدة Room مستقلة. المثبت في الواجهة علامة `ayuDeleted` ووقت الالتقاط/الحذف ضمن نافذة تفاصيل الرسالة؛ لا يثبت الكود شاشة أرشيف مستقلة للمحذوفات. [1]

**الإعدادات والبيانات:** حفظ المحذوفات مفعّل افتراضيًا، مع ضوابط لشمول البوتات وحفظ التفاعلات. يتضمن السجل معرفات الحساب والحوار والموضوع والرسالة والمرسل، وتواريخ ونصًا وتنسيقًا ومعلومات وسائط ورد/تحويل، بحسب الحقول المتاحة. لم يظهر حد احتفاظ عام في الملفات المفحوصة؛ لا يصح الجزم بأن السجل غير محدود. [1]

**النقل إلى MoGram Lite:** ممكن من حيث المبدأ عبر التقاط نسخة الرسالة قبل حذفها وتخزينها محليًا، لكنه مشروط بوجود الرسالة في التخزين المحلي وقت وصول التحديث. إشعار الحذف لا يحمل النص الأصلي، لذلك لا يستعيد محتوى لم يكن محفوظًا محليًا. معالجة المحادثات السرية منفصلة، كما أن أجزاء تحويل الرسائل المشار إليها في المصدر غير منشورة، فتحتاج بديلًا/تنفيذًا واختبارات. [1]

## 2. تاريخ تعديلات الرسائل

**ما يفعله الأصل:** عند استبدال رسالة محلية، يقارن العميل الحالة القديمة بالجديدة؛ ويحفظ snapshot قديمًا إذا تغير النص أو الوسيط. لا ينشئ revision إذا لم يتغير النص والوسيط. تُعرض النسخ المحفوظة من خيار سياقي على رسالة واردة من شخص آخر، بشرط وجود revisions. [2]

**الإعدادات والبيانات:** `saveMessagesHistory` مفعّل افتراضيًا، مع استثناء البوتات وفق الإعداد المشترك. لكل تعديل سجل مستقل، والاستعلام يرتب النسخ زمنيًا ويحددها بمعرف المستخدم والحوار والرسالة؛ حقل الموضوع موجود لكن الاستعلام المذكور لا يستخدمه مرشحًا. لم يظهر حد أقصى للمراجعات في DAO المفحوص. [2]

**النقل إلى MoGram Lite:** يتطلب التقاط الحالة السابقة قبل استبدالها، وقاعدة بيانات وDAO، وحفظ بيانات الوسائط، وإعدادًا وواجهة عرض. لا توجد هنا واجهة Telegram لاسترجاع تاريخ تعديل مفقود: إذا لم تكن النسخة السابقة لدى العميل، فلا يثبت هذا المسار إمكان استعادتها. دعم المحادثات السرية وتفاصيل بعض التحويلات غير محسومين بسبب مكونات غير منشورة. [2]

## 3. الاستثناءات

**ما يفعله الأصل:** في الشيفرة والإعدادات المفحوصة لا تظهر قائمة استثناءات حسب الدردشة أو المستخدم لسجلي الحذف والتعديل. الموجود مفتاحان عامان مستقلان لتفعيل حفظ المحذوفات والتعديلات، وتستطيع الدوال استثناء البوتات وفق `saveForBots`. [3]

**الإعدادات والبيانات:** الإعدادان مفعّلان افتراضيًا، واستثناء البوتات هو الاستثناء المرتبط بالمستخدم المثبت هنا. تفضيلات حفظ الوسائط بحسب نوع المحادثة إعداد منفصل، وليست دليلًا على استثناءات لسجل الرسائل. إعدادات القراءة وآخر ظهور المشار إليها في الأدلة عامة، لا قوائم استثناء دردشات. [3]

**النقل إلى MoGram Lite:** مطابقة السلوك الأصلي تعني نقل المفاتيح العامة واستثناء البوتات. إذا كانت لقطة الشاشة تقصد استثناءات لكل محادثة، فهذا السلوك غير مثبت في المصدر المفحوص، وسيكون إضافته توسعة جديدة: تخزين قائمة بمعرفات الحوارات وفحصها قبل حفظ كل تعديل أو حذف. [3]

## 4. المرفقات والتحكم في التخزين

**ما يفعله الأصل:** تحفظ سجلات الرسائل إحالات إلى مسارات وبيانات وسائط، والمجلد الظاهر للمرفقات هو `AyuGram/Saved Attachments` ضمن التنزيلات العامة، مع `.nomedia`. لكن الشيفرة المفتوحة لا تثبت أن كل نوع مصنف قابلًا للتنزيل يُنسخ فعلًا إلى الأرشيف. [4]

**الإعدادات والبيانات:** حفظ سجل المحذوفات والتعديلات منفصل عن `saveMedia`. إعداد حفظ الوسائط مفعّل افتراضيًا مع خيارات حسب فئات المحادثات؛ بعض الفئات العامة معطلة افتراضيًا. لم يظهر اختيار للمجلد، أو سقف مساحة/حجم، أو مدة احتفاظ، أو تنظيف تلقائي. تنظيف قاعدة Ayu لا يثبت حذف ملفات المرفقات معها. [4]

**النقل إلى MoGram Lite:** يتطلب نسخ المرفق قبل زواله أو استبداله، وربط بياناته بالسجل وتوفير إدارة متسقة لتنظيف قاعدة البيانات والملفات. إذا لم يكن الملف قد نُزّل محليًا، فمعرف الرسالة وحده لا يضمن استعادته. كما أن `AyuMessageUtils`، وهو جزء أساسي من مسار الوسائط، غير متاح في الشجرة المفتوحة؛ لذا يلزم تنفيذ واختبار مستقل، مع مراعاة قيود التخزين في Android. [4]

## 5. سجل القراءة

**ما يفعله الأصل:** الأدلة لا تثبت ميزة تسجل كل إيصال قراءة مع رسالة ووقت. الموجود بوضوح هو حفظ تاريخ التعديل والحذف، وبشكل منفصل مزامنة حالة القراءة الحالية للمحادثة عبر AyuSync. نموذج المزامنة يحوي `dialogId` و`untilId` و`unread`؛ هذه حالة/حد قراءة وليست سجل أحداث لكل رسالة أو قارئ. [5]

**الإعدادات والبيانات:** حفظ المحذوفات والتعديلات إعدادان مستقلان ومفعّلان افتراضيًا، و`saveForBots` يتحكم في شمول البوتات. تفعيل AyuSync منفصل عن إعدادات الحفظ. لا تظهر في الكيانات وDAO المفحوصة سجلات إيصالات منفردة أو سياسة احتفاظ موثقة. [5]

**النقل إلى MoGram Lite:** يمكن نقل مزامنة حالة القراءة بوصفها حالة محادثة إذا توفرت بنية مماثلة، لكن لا ينبغي تقديمها كسجل قراءة تاريخي. إنشاء سجل مفصل يتطلب التقاط أحداث وبنية تخزين جديدة، ولا تثبت أدلة AyuGram المتاحة أن Telegram يوفر تاريخًا كاملًا لاستعادته. [5]

## 6. تاريخ آخر ظهور

**ما يفعله الأصل:** لا يظهر في ملفات AyuGram4A المفحوصة تنفيذ أو واجهة لتاريخ آخر ظهور. الموجود هو استقبال تحديث حالة المستخدم الحالية (`TL_updateUserStatus`) ومسار إعداد خصوصية آخر ظهور المستخدم نفسه؛ وهذا لا يثبت تسجيل تاريخ نشاط الآخرين. [6]

**الإعدادات والبيانات:** لم تظهر إعدادات تشغيل سجل تاريخي، أو معدل جمع، أو مدة احتفاظ، أو قاعدة بيانات أحداث. حالات Telegram مثل «مؤخرًا» و«خلال أسبوع/شهر» تقريبية، ولا تحدد وقت اتصال دقيق. [6]

**النقل إلى MoGram Lite:** يمكن اعتبار معالج تحديث الحالة نقطة التقاط مقترحة إذا أُنشئت الميزة، لكن ذلك سيكون تطويرًا جديدًا لا نقلًا مثبتًا عن AyuGram4A. قد لا تصل التحديثات أثناء عدم الاتصال، وغياب تحديث لا يثبت غياب النشاط؛ لذلك لا يمكن ضمان سجل كامل أو أوقات دقيقة. [6]

## الخلاصة

الأدلة الأقوى تثبت تاريخًا محليًا للرسائل المعدّلة والمحذوفة، مع حفظ مشروط بما لدى العميل، وإعدادات وسائط منفصلة. أما «استثناءات الدردشات» و«سجل القراءة التفصيلي» و«تاريخ آخر ظهور» فلا تثبتها الشيفرة المفحوصة كما قد يوحي عنوان/تقسيم الواجهة؛ يجب التعامل معها كتوسعات غير مؤكدة، لا ميزات أصلية منقولة. [1][2][3][4][5][6]

## المراجع

[1] AyuGram4A الرسمي — https://github.com/AyuGram/AyuGram4A ؛ AyuConfig — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuConfig.java ؛ AyuMessagesController — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java ؛ DeletedMessageDao — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/DeletedMessageDao.java ؛ MessageDetailsPopupWrapper — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/exteragram/messenger/components/MessageDetailsPopupWrapper.java ؛ MessagesController — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java ؛ SecretChatHelper — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/SecretChatHelper.java ؛ AyuGramPreferencesActivity — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/preferences/AyuGramPreferencesActivity.java

[2] AyuGram4A الرسمي — https://github.com/AyuGram/AyuGram4A ؛ AyuMessagesController — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java ؛ MessagesStorage — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/MessagesStorage.java ؛ EditedMessageDao — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/EditedMessageDao.java ؛ AyuMessageBase — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/entities/AyuMessageBase.java ؛ EditedMessage — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/entities/EditedMessage.java ؛ AyuMessageHistory — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/AyuMessageHistory.java ؛ ChatActivity — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java ؛ AyuConfig — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuConfig.java ؛ AyuGramPreferencesActivity — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/preferences/AyuGramPreferencesActivity.java

[3] AyuGram/AyuGram4A، commit المفحوص `7013145676d36d82ee13c02a89f72097b7490dcd` — https://github.com/AyuGram/AyuGram4A ؛ AyuConfig — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuConfig.java ؛ AyuGramPreferencesActivity — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/preferences/AyuGramPreferencesActivity.java ؛ AyuMessagesController — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java ؛ AyuData — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/AyuData.java ؛ MessagesController — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java ؛ MessageSavingPreferencesActivity — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/preferences/MessageSavingPreferencesActivity.java

[4] AyuGram4A الرسمي وREADME — https://github.com/AyuGram/AyuGram4A ؛ AyuConfig — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuConfig.java#L81-L92 ؛ AyuMessagesController (مجلد المرفقات) — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java#L34-L60 ؛ AyuMessagesController (تسجيل التعديل والحذف) — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java#L70-L173 ؛ MessageSavingPreferencesActivity — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/preferences/MessageSavingPreferencesActivity.java ؛ AyuUtils — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuUtils.java#L256-L287 ؛ AyuMessageBase — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/entities/AyuMessageBase.java#L39-L50 ؛ AyuMessagesController (الحذف والتنظيف) — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java#L220-L245 ؛ README (المكونات غير المنشورة) — https://github.com/AyuGram/AyuGram4A/blob/rewrite/README.md#L98-L104

[5] README AyuGram4A — https://github.com/AyuGram/AyuGram4A/blob/rewrite/README.md ؛ AyuConfig — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/AyuConfig.java ؛ AyuDatabase — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/AyuDatabase.java ؛ AyuMessageBase — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/entities/AyuMessageBase.java ؛ EditedMessageDao — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/EditedMessageDao.java ؛ AyuMessagesController — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/messages/AyuMessagesController.java ؛ ChatActivity — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java ؛ AyuMessageHistory — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/ui/AyuMessageHistory.java ؛ SyncRead — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/sync/models/SyncRead.java ؛ AyuSyncController — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/com/radolyn/ayugram/sync/AyuSyncController.java ؛ وثائق AyuGram Android — https://docs.ayugram.one/android/

[6] README AyuGram4A — https://github.com/AyuGram/AyuGram4A/blob/rewrite/README.md ؛ MessagesController — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java ؛ PrivacySettingsActivity — https://github.com/AyuGram/AyuGram4A/blob/rewrite/TMessagesProj/src/main/java/org/telegram/ui/PrivacySettingsActivity.java ؛ Telegram API، `userStatus` — https://core.telegram.org/constructor/userStatus
