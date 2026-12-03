# أحدث نسخة APK — HOLOCALL

## 🧪 أحدث نسخة اختبار — Test build 125 (المكالمات ترن فعلاً + 3D + AI + المظهر)

> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 أدناه حتى نجاح اختبار جهازين.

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
