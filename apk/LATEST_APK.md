# HOLOCALL — بناء 110 (نظامان للحضور) 🤖 🧊

**الإصدار:** 1.6.1 (versionCode 24) — Android 7.0+
**الالتزام:** `a0658c8` (دمج PR #93 في `main`)
**CI:** `android-build` ✓ · `backend-test` ✓ · `crdb` ✓ · `Vercel production` ✓

---

## ⬇️ التحميل

| الملف | الحجم | لمن | رابط |
|---|---|---|---|
| **HOLOCALL-arm64.apk** ⭐ | 58.7 MB | أغلب الهواتف | [تحميل](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-a0658c8-build-110/HOLOCALL-arm64.apk) |
| HOLOCALL-arm32.apk | 47 MB | هواتف 32-bit | [تحميل](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-a0658c8-build-110/HOLOCALL-arm32.apk) |
| HOLOCALL-x86_64.apk | 49 MB | محاكيات | [تحميل](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-a0658c8-build-110/HOLOCALL-x86_64.apk) |
| HOLOCALL-universal.apk | 141 MB | كل الأجهزة | [تحميل](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-a0658c8-build-110/HOLOCALL-universal.apk) |

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-a0658c8-build-110

---

## 🤖 A — HOLOCALL AI (شخصية 3D رقمية)

**كيف:** الرئيسية ← بطاقة **HOLOCALL AI** ← اختر شخصية ← اكتب أو اضغط الميكروفون.

| | |
|---|---|
| العقل | Gemini عبر الخادم (`/api/v1/ai/companion/chat`) |
| الصوت | TTS على الجهاز + **مزامنة شفاه من طاقة الصوت الحقيقية** (WAV RMS كل 40ms) |
| الاستماع | `SpeechRecognizer` على الجهاز — الصوت لا يغادر الهاتف |
| الشخصيات | NOVA (ودود) · ATLAS (تقني) · LUMI (لغات) |
| التخزين | **لا شيء** — لا صفوف في قاعدة البيانات، لا حفظ صوت |

⚠️ يحتاج `GEMINI_API_KEY` على الخادم (Vercel). بدونه تظهر رسالة «غير مفعّل» بصدق.

## 🧊 B — الحضور البشري الحقيقي (داخل المكالمة)

مكالمة فيديو ← زر **3D** ← «3D Hologram» ← يظهر الطرف الآخر واقفًا كهولوغرام بملامحه الحقيقية.

---

## 🔐 SHA-256
```
arm64     d41b150bb6fe9e39dd9300049f17118e90ea7f3a2bbeeab0c373e89ff26723ac
arm32     e13b04223af81265366f7bf901825ce2ba9eb28325fbc95019f4058c33c46c8a
x86_64    9d104344813524565d9c5d38a2789761c1e7fd3078c556b0aa4dd94119f3088c
universal 5d3610a805d1f9ac1d6ff4edf1570edb366ea22e0214665331ef46a70179889e
```

📄 التقرير الكامل (ما ينفَّذ الآن / ما يحتاج أجهزة / الخطة): `docs/DUAL_PRESENCE_SYSTEM.md`
