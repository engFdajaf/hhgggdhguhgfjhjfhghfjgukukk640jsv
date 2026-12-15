# بحث تنفيذ سجل الرسائل المحذوفة — 8 ديسمبر 2026

## النتيجة العملية

النمط الأوثق هو التقاط نسخة الرسالة قبل حذفها محليًا، مع محاولة جلبها من الذاكرة أو قاعدة الرسائل المحلية. في AyuGram4A، يلتقط مسار الحذف اليدوي الرسائل من الذاكرة أولًا ثم يرجع إلى MessagesStorage، ويحفظها في قاعدة Room مستقلة قبل متابعة الحذف. مسار تحديثات الحذف الواردة يقرأ الرسالة من التخزين قبل حذف صفها. يظل ذلك مشروطًا بوجود الرسالة على الجهاز؛ لا تحمل إشعارات الحذف النص الأصلي ولا تستعيد رسالة غير موجودة محليًا.[1]

في تنفيذ MoGram الحالي، `MessagesStorage.markMessagesAsDeletedInternal` كان يتجاوز فكّ بيانات الرسالة إذا كان `deleteFiles=false`، حتى عندما كان حفظ السجل مفعّلًا. هذا يمنع وصول الرسالة إلى دالة الأرشفة في بعض عمليات الحذف المحلية. كما أن المسار يقرأ جدول `messages_topics` بصورة منفصلة، ولم يكن يستدعي الأرشفة من صفوف ذلك الجدول. يجري إصلاح النقطتين بالتقاط البيانات قبل إزالة الصفوف.

المسارات القياسية التي فُحصت في exteraGram وNekoX وTelegram-FOSS لا تُظهر سجلًا محليًا للمحذوفات: الإشعار يحمل معرفات، ويُزال الصف المحلي من دون نسخة دائمة. تعذّر التحقق من مستودع Nekogram X بالرابط الذي جرى فحصه؛ أعاد GitHub حالة 404، لذلك لا يُستنتج من ذلك وجود الميزة أو غيابها.[2][3][4][5]

## المراجع

[1]: https://github.com/AyuGram/AyuGram4A/blob/7013145676d36d82ee13c02a89f72097b7490dcd/TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java#L6103-L6129 "AyuGram4A — حفظ الرسالة قبل الحذف"
[2]: https://github.com/exteraSquad/exteraGram/blob/b4d852f48f2734a0bee1a74a0939be621612262a/TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java#L21433-L21450 "exteraGram — تحديثات حذف الرسائل"
[3]: https://github.com/NekoX-Dev/NekoX/blob/3581a10f8ecaa0f6d42d7a77442742caf95c6a13/TMessagesProj/src/main/java/org/telegram/messenger/MessagesStorage.java#L13525-L13585 "NekoX — قراءة الصفوف أثناء الحذف"
[4]: https://github.com/Telegram-FOSS-Team/Telegram-FOSS/blob/10da5406ed92d30c6add3b25d40b2b3b6995d873/TMessagesProj/src/main/java/org/telegram/messenger/MessagesStorage.java#L13412-L13449 "Telegram-FOSS — حذف الرسائل المحلية"
[5]: https://github.com/Nekogram/Nekogram-X "Nekogram X — المستودع غير متاح للتحقق"
