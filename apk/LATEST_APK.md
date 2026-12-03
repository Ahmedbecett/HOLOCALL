# أحدث نسخة APK — HOLOCALL

**الإصدار:** `holocall-1.6.1-cc54004-build-112`
**أساس البناء:** `main@cc54004` (دمج PR #94)
**صفحة الإصدار:** https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-cc54004-build-112

## ما الجديد

1. **موافقة الطرف الآخر قبل الحضور 3D** — لا يُعرض أي شخص حقيقي كمجسّم ثلاثي الأبعاد قبل موافقته داخل المكالمة؛ قبلها تبقى المكالمة فيديو عادي، وعند الرفض رجوع صريح للفيديو.
2. **حركة رأس طبيعية للشخصية AI** مدفوعة بطاقة الصوت الحقيقية (بدل الوقوف الجامد)، مع مزامنة الشفاه الحقيقية.
3. تحديث توثيق `docs/DUAL_PRESENCE_SYSTEM.md` ببروتوكول الموافقة.

## التحميل

| المعمارية | الملف | الحجم | SHA-256 |
|---|---|---|---|
| arm64 | [`HOLOCALL-arm64.apk`](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-cc54004-build-112/HOLOCALL-arm64.apk) | 61,493,248 B | `2a7d1bee91f9572f3605309e86674e7eeb1bd6a3a331cee39e8f288eabe19673` |
| arm32 | [`HOLOCALL-arm32.apk`](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-cc54004-build-112/HOLOCALL-arm32.apk) | 49,348,654 B | `440e249932909bed85792761e65444182d09beea2da300010c1c6a75e8f2c64a` |
| x86_64 | [`HOLOCALL-x86_64.apk`](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-cc54004-build-112/HOLOCALL-x86_64.apk) | 51,425,184 B | `61026084934f3619b9e97e79d292a8ecf57ab68876be790f4acf36eadc75b603` |
| universal | [`HOLOCALL-universal.apk`](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-cc54004-build-112/HOLOCALL-universal.apk) | 147,657,866 B | `0f207716878d642248c747d735813401880fa00d606dc264e5ac8c63bb8be245` |

للتحقق: `sha256sum HOLOCALL-arm64.apk` يجب أن يطابق القيمة أعلاه.

## ملاحظة صريحة

- SYSTEM B (الشخص الحقيقي) = إسقاط **2.5D** لملامحه الحقيقية فوق الشاشة، وليس إعادة بناء حجمية كاملة.
- SYSTEM A (الشخصية AI) = كيان رقمي لا يمثل أي إنسان حقيقي ولا يحل محله.
- الاختبار تم عبر CI (بناء + اختبارات + APK)، ولا يوجد جهاز/محاكي هنا لقياس الأداء الحقيقي؛ أرقام الأداء أهداف لا قياسات.
