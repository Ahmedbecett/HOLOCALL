# أحدث نسخة APK — HOLOCALL

## 🧪 أحدث نسخة اختبار — Test build 150 (الحضور البشري الحقيقي: جسم كامل، ألوان طبيعية، لا هولوغرام)

> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 حتى نجاح اختبار جهازين.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-3b28ae7-build-150/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 66,037,479 B | `f563600e7706d4b5ea43dfec4f1907e19f97db61f4ca5286bca600e741b700ba` |
| arm32 | 52,738,767 B | `4de4835217ef262c8867b2cec4fa5bae22724cbd4dc5e3b69e49ba50a2ff0775` |
| x86_64 | 57,111,452 B | `ae3936dbb2c6ea638f98e6a77ff74ae8cb1c98b3e98a8a643b8c337eb7aed087` |
| universal | 163,461,502 B | `037e0eb17258698996e21f47058470646c885018c36646b932de60eaa1da96bf` |

**الجديد في 150:** المكالمة تبدأ بالشخص لا بمستطيل فيديو. القص يُبنى الآن من الإطار الأصلي (حتى 720px) بدل 256×144، فصار الوجه واضحًا. عرض فوتورياليستي جديد: ألوان طبيعية، حافة ناعمة، ظل تلامس، جدار محايد — بلا صبغة زرقاء ولا خطوط مسح. عند غياب القص: الفيديو الحقيقي بملء الشاشة بنسبة كاملة (لا قص للرأس/القدمين). أزرار تختفي تلقائيًا، وواجهة تتبع الوضع الفاتح/الداكن. التفاصيل: `docs/HUMAN_TELEPRESENCE_AR.md`.

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-3b28ae7-build-150

---

## 🧪 أحدث نسخة اختبار — Test build 148 (الشخصية البشرية الحقيقية man-in-t-shirt.glb)

> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 حتى نجاح اختبار جهازين.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-f977513-build-148/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 66,033,383 B | `f1180fed37821652e7ef26ce4f14e9c01c60e4c6c974af221f871ef5aabce613` |
| arm32 | 52,734,671 B | `7cf649316661e511fb76517ae36b37c075276f14c463e041c8099387d1cd7459` |
| x86_64 | 57,107,356 B | `f719d5c23b444b74b2892256810a315378dff1cbeb3db3f2093e8196fd0507aa` |
| universal | 163,457,406 B | `24d01e62907fc79493de53d7c74aa045db25f3b595fa08397e814cdf0887b421` |

**الجديد في 148:** الملف الذي رفعته `man-in-t-shirt.glb` (16.7 MB، 371,758 مثلثًا، نسيج 4096²) أصبح **هو** الشخص الظاهر في مسرح HOLOCALL: نسخة مُخفَّضة 74,350 مثلثًا ونسيج 1024² (1.8 MB) **مضمّنة داخل الـAPK** بمساره الأصلي وبنسيجه الأصلي (وجه، قميص، بنطال). لا هيكل ولا رسوم متحركة داخل الملف، لذا الحركة (دوران الرأس، فتح الفم مع الصوت، الدوران/التقريب باللمس) تُحسب في المحرك. تفاصيل وحدود: `docs/SCAN_3D_INTEGRATION_AR.md`.

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-f977513-build-148

---

## 🧪 أحدث نسخة اختبار — Test build 144 (جسم من طبقة واحدة: لا خطوط ولا ثقوب ولا وجه مشوّه)

> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 أدناه حتى نجاح اختبار جهازين.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-37c6284-build-144/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 65,027,264 B | `23f72af5f9c8953b82e5ee4e643b6184dba5028e54a730b9e6f0b1a4397351fc` |
| arm32 | 51,728,552 B | `5a4221ef69cb232ec1f87903081a5c0a69488fe9a941bbb6f8497e197cf3c319` |
| x86_64 | 56,101,237 B | `40d31aeabee2088da119f8e02d094bfbb05ed3c8bb052d71ea8938ee36423377` |
| universal | 162,451,287 B | `83de369337bbd1d32fd1d99bbe7d135ec8196b0890135a8605cfb5173eeec953` |

**الجديد في 144:** سبب الخطوط والثقوب كان **أسطحًا متطابقة**: جذعان يلتقيان عند نفس نصف القطر، وغطاء شعر + تسعة أشكال للوجه ملتصقة بالجمجمة — كل زوج متطابق يتصارع على العمق (z-fighting). أُعيد بناء الجسم: سطح مغلق واحد لكل جزء، والوجه (شعر، عينان بقزحية، حاجبان، أنف، فم) **ألوان رأس** لا هندسة إضافية. الشعر الطويل لا يغطي العينين.

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-37c6284-build-144

---

## 🧪 نسخة اختبار سابقة — build 139 (مخزن عمق 16-bit)


> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 أدناه حتى نجاح اختبار جهازين.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-40fc6c9-build-139/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 65,027,264 B | `74e9a216f6dfa7892461ce4d618d42e3c09684047504f4dad5ccc5a3500bc76a` |
| arm32 | 51,728,552 B | `6bf96e3a249c78787872d9d7e1e91fe4ece9c4b4ff9d4baf93476969cd6813d3` |
| x86_64 | 56,101,237 B | `d74daf6b072cf7d390846f1293b3c2b70989ffecb020c76719aae29c530e1535` |
| universal | 162,451,287 B | `46a8e9f807037870e1226b042575bb0c3764c58eef6fe45ce67697887b1c37a6` |

**الجديد في 139:** الجسم كان «يُرسم فوق نفسه»: لا يوجد depth buffer واختبار العمق مُعطَّل، فكل مثلث يغطي ما قبله (خطوط على الساقين، ثقوب، بقع سوداء، شعر مبعثر). الآن: طلب مخزن عمق 16-bit، مسح العمق كل إطار، ورسم الجسم باختبار عمق حقيقي + إضاءة على الوجهين.

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-40fc6c9-build-139

---

## 🧪 نسخة اختبار سابقة — build 136 (المكالمة المحجوبة + الخطأ الخام + الفقاعات + الصورة)


> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 أدناه حتى نجاح اختبار جهازين.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-6e77ceb-build-136/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 65,027,264 B | `d7ef8cd3684c8b0a25c99b223594b2db56a6e810abf88d966910b4addfb98914` |
| arm32 | 51,728,552 B | `cd9e8d488d0648f27ae7c76fe7fec6302fcec8403c740e9c30210339cbdcabe8` |
| x86_64 | 56,101,237 B | `29387bddeab1ae8b1b704b7b294593956b311da8f550610fcf3ddf35fd7b5282` |
| universal | 162,451,287 B | `fe7101cbba14b3671d10c4f08a83d62f0c217dcf0a26afd69ac92e9b005874ba` |

**الجديد في 136:**
- **«أحدكما في مكالمة أخرى» للأبد**: كان كل اتصال مقطوع (تطبيق أُغلق، شبكة سقطت) يبقى RINGING/CONNECTED في القاعدة بلا نهاية، فيمنع كل مكالمة لاحقة. الآن `expireStaleCalls()` يقفل الرنين >45 ث والمتصل >20 د قبل كل اتصال.
- **الخطأ ظهر JSON خامًا**: صار جملة عربية واحدة مفهومة، و`userMessage` من الخادم يُعرض كما هو.
- **الفقاعات كانت ممدودة**: `MessageMeta` كان `fillMaxWidth` فتتمدّد «CV» على ثلثي الشاشة. صارت تلتصق بالنص، والمسافات أضيق.
- **الصورة تدور بلا نهاية**: كانت تُفكّ بحجمها الأصلي (CV ممسوح 4000px) → تعليق/OOM. الآن 1024px كحد أقصى + كاش مُفعّل + رسالة «تعذّر تحميل الصورة» مع إعادة المحاولة.
- **الجسم كان شبحًا**: شادر جديد `SOLID` (إضاءة Lambert + لون بشرة دافئ، alpha=1) يُرسم بدون مزج إضافي — لكن يبقى داخل عمود الهولوغرام كخلفية.

**ما لم يُثبت:** مكالمة فعلية بين جهازين، والشكل النهائي للجسم على شاشة حقيقية (لا جهاز هنا).

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-6e77ceb-build-136

---

## 🧪 نسخة اختبار سابقة — build 133 (رسالة «انتهت الجلسة» + سلسلة التجديد)


> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 أدناه حتى نجاح اختبار جهازين.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-7a9b179-build-133/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 65,023,168 B | `f505c8a53a989175125f49658a966c03d5aacb204a506bd4cde7336f9634b5e9` |
| arm32 | 51,724,456 B | `89476405104ca98e17477a561da1d5399cb0f57cd144d088ce4d511815468368` |
| x86_64 | 56,097,141 B | `5c37903237ae72f5f19af19df6a4d1fc9da38c7a2daa53489a3558d162505689` |
| universal | 162,447,191 B | `f2e9e1099f5ecce31af511271568fa26b8458902f39a5e1e5b556592041de710` |

**الجديد في 133:** رسالة «Session expired» كانت زائفة: المطارد `IncomingCallWatcher` كان يسأل `/calls/incoming` كل 3 ثوانٍ حتى بعد الخروج، فيرد 401، فيعتبره المصادِق جلسة منتهية ويطرد المستخدم — كل 3 ثوانٍ. صار: لا طلب بلا جلسة، ولا رسالة انتهاء على شاشة الدخول، والنص عربي. + `GET /health/auth` يفحص سرّي JWT (توقيع/تحقق) في الإنتاج.
**ما لم يُثبت:** مكالمة بين جهازين، والشكل النهائي للشخصية على الشاشة.

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-7a9b179-build-133

---

## 🧪 نسخة اختبار سابقة — build 130 (جسم 3D حقيقي + سبب عطل AI)


> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 أدناه حتى نجاح اختبار جهازين.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-c1302ed-build-130/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 65,023,168 B | `d699109ca3d1af86a0fa18e9c3c686513cc0a73ae9da6beffd730952fb2ae1ff` |
| arm32 | 51,724,456 B | `9ed2f4739b122fda382b78a81a9273ff73becb4cba3e581f6dae78d7b58bc10a` |
| x86_64 | 56,097,141 B | `10e2f5922aa68c5b2c48bbe399710a3f1a9a6b8c8d4dda98d3c5a49d74f7b40e` |
| universal | 162,447,191 B | `89773a7f1aec5e851c19651484bcb11d012dc8f06dc874acb7dc98cb0b60cd57` |

**الجديد في 130:** جسم بشري ثلاثي الأبعاد مُهيكل يُبنى داخل التطبيق لكل شخصية (NOVA / ATLAS / LUMI ثلاث شخصيات مختلفة فعلًا: بشرة، شعر، ملابس، بنيان) مع تحريك الرأس وفتح الفك مع الصوت — لم يبقَ «شعاع أزرق». + رسالة المكالمة الفاشلة صارت تعرض رمز HTTP وسبب الخادم. + صور المحادثة 232×280 بنسبتها الحقيقية.
**سبب عطل AI كما أثبته المزوّد:** `gemini-2.0-flash` مُتقاعد (404) ثم `429` حصة مستهلكة؛ الافتراضي صار `gemini-flash-latest` مع بديل ونقطة `GET /health/ai` تعيد السبب الحقيقي.
**ما لم يُثبت:** مكالمة فعلية بين جهازين، الشكل البصري النهائي للشخصية على شاشة حقيقية، وتقرير Depth engine test.

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-c1302ed-build-130

---

## 🧪 نسخة اختبار سابقة — build 125 (المكالمات ترن فعلاً + 3D + AI + المظهر)

> أُبقيت للمقارنة: بناء 130 يشملها ويزيد.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-b823c65-build-125/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 65,006,784 B | `7f13075786b211375c720220533c21abbe55f67b30958eb028d7518aff666988` |
| arm32 | 51,708,072 B | `7db780b4380f634e50df93edbe73cb13ec3c5d061912b9c41b4fe74bd8dea1e8` |
| x86_64 | 56,080,757 B | `6dc6169fa59b4a2466f5ae1928e0ce7a434e6a9783259b94e67b5e58df8383f3` |
| universal | 162,430,807 B | `20c2eab2987080db44a3f84cb2e97f54f4c12263b2880bb7280a44915727f5e7` |

**الجديد في 125:** المستقبِل صار يرن فعلاً — `GET /calls/incoming` + `IncomingCallWatcher` كل 3ث (كان الرن معتمدًا على FCM وحده، والخادم بلا حساب خدمة Firebase فلم يصل أي رن). + حارس `callId` يمنع شاشة مكالمة وهمية.
**المدموج من قبل:** إصلاح `uDepthOn` precision (بأداة فحص في CI)، أزرار المكالمات برسائل عربية + خيار Voice، منع تكرار الرسائل، تحديث الوارد 2ث، مظهر System/Light/Dark، وإعادة محاولة AI.

**ما لم يُثبت:** مكالمة فعلية بين جهازين، الرن والتطبيق مغلق (يحتاج سر Firebase)، 3D بين جهازين، وتقرير Depth engine test.
التقرير الشامل: `docs/FULL_AUDIT_REPORT_AR.md`.

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-b823c65-build-125

---

## ✅ آخر إصدار رسمي

**الإصدار:** `holocall-1.6.1-2943148-build-114`
**أساس البناء:** `main@2943148` (دمج PR #95)
**صفحة الإصدار:** https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-2943148-build-114

## ما الجديد

1. **إصلاح انهيار `uTime has unmatched precision qualifier`** في منصة الـ 3D (كان يُغلق التطبيق في المكالمة على أجهزة مثل itel A665L). الحل: عزل متغيّر الزمن في الـ vertex بدقة `highp` + عدم إسقاط التطبيق عند رفض أي shader.
2. **صور المحادثة**: فقاعة بنسبة أبعاد حقيقية (بلا ارتفاع مفروض ولا إطار أسود)، خلفية شفافة بعد التحميل، أقصى 320×380dp، ودعم كل مصادر الوسائط (`db:`, `https`, `content://`, ملفات محلية) مع هيدر مصادقة للوسائط الخاصة فقط.
3. **عارض صور كامل الشاشة**: تكبير بالقرص 1×–5×، سحب، نقر مزدوج، إغلاق بالنقر.

## التحميل

| المعمارية | الملف | الحجم | SHA-256 |
|---|---|---|---|
| arm64 | [`HOLOCALL-arm64.apk`](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-2943148-build-114/HOLOCALL-arm64.apk) | 61,497,344 B | `153f43bb0bdb1cdae530fe2e3ca288520b16c538e2502dde79b7f467fa3dab30` |
| arm32 | [`HOLOCALL-arm32.apk`](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-2943148-build-114/HOLOCALL-arm32.apk) | 49,352,750 B | `62a82884f380862e837f7c7c43a18d64de75bd82449b03f9a59d57c600fa590d` |
| x86_64 | [`HOLOCALL-x86_64.apk`](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-2943148-build-114/HOLOCALL-x86_64.apk) | 51,429,280 B | `b53589211ba9b8df70332e74a6f8048512549a24dc209367bd478ad76adca893` |
| universal | [`HOLOCALL-universal.apk`](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-2943148-build-114/HOLOCALL-universal.apk) | 147,661,962 B | `08f0d19120a132c05cd66635372424abf1d4b7d22118d66481299bde18f36ba8` |

للتحقق: `sha256sum HOLOCALL-arm64.apk` يجب أن يطابق القيمة أعلاه.

## ملاحظات صريحة

- الهوامش السوداء في الصورة المُرسلة موجودة **داخل ملف الصورة نفسه**؛ التطبيق الآن لا يضيف أي إطار.
- SYSTEM B (الشخص الحقيقي) = إسقاط **2.5D** بموافقة الطرف الآخر، وليس إعادة بناء حجمية.
- SYSTEM A (الشخصية AI) = كيان رقمي لا يمثل أي إنسان حقيقي.
- التحقق تم عبر CI (بناء + اختبارات + APK)؛ لا يوجد جهاز هنا لقياس الأداء الحقيقي.
