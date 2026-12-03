# أحدث نسخة APK — HOLOCALL

## 🧪 أحدث نسخة اختبار — Test build 121 (المكالمات + 3D + AI + المظهر)

> نسخة **اختبار** (Pre-release). الإصدار الرسمي يبقى build 114 أدناه حتى تنجح الاختبارات على جهازين.

**جهازك (arm64-v8a) — الرابط المباشر:**
https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-0ff2402-build-121/HOLOCALL-arm64.apk

| المعمارية | الحجم | SHA-256 |
|---|---|---|
| arm64 | 65,002,688 B | `1c09838463434ee46d815c9300e91a69d631d71902f5e52d56d938f293aa7e85` |
| arm32 | 51,703,976 B | `deed1e9ef7c9d019d3b90d22b2ade7bc3b1c0263fc7513e50f50690c8477e076` |
| x86_64 | 56,076,661 B | `618258a36416afa2eb1c99ddbdddb474dcfeab94c451921e6663f8e85fcf788b` |
| universal | 162,426,711 B | `51f43ba84bce0d5b8c6d4b96a939db44bcc22f3cf6318521cb01e093b19234b2` |

**ما أُصلح جذريًا:** (1) أزرار المكالمات — أخطاء البدء كانت تُبتلع، الآن Snackbar عربي + خيار «Voice Call» المفقود + زر فيديو صريح + سماح الخادم بالمكالمة بين من يملكان محادثة؛ (2) `uDepthOn has unmatched precision qualifier` — دقة صريحة لكل uniform/varying مشترك في البرامج الستة + أداة فحص في CI تُعيد إنتاج الخطأ على الشيفرة القديمة؛ (3) الإرسال المكرر في المحادثة (قفل ذرّي + نافذة 2 ثانية) وتحديث الوارد كل 2 ثانية؛ (4) المظهر System/Light/Dark بمصدر ألوان واحد بدل تثبيت الداكن؛ (5) HOLOCALL AI: إعادة محاولة + رسائل صادقة + `/health` يبلّغ `services.ai` (الآن: configured / gemini-2.0-flash).

**ما لم يُثبت:** المكالمات الفعلية بين جهازين، و3D بينهما، وتقرير Depth engine test — راجع `docs/DEVICE_TEST_MATRIX.md`.

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-0ff2402-build-121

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
