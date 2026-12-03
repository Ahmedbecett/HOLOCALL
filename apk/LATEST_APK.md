# 🧊 HOLOCALL — بناء 108: هولوغرام الشخص الحقيقي

**الإصدار:** 1.6.1 (versionCode 24) — Android 7.0+
**الالتزام:** `8e6bfea` (دمج PR #92 في `main`)
**CI:** `android-build` ✓ · `backend-test` ✓ · `crdb` ✓ · `Vercel production` ✓

---

## ⬇️ التحميل

| الملف | الحجم | لمن | رابط |
|---|---|---|---|
| **HOLOCALL-arm64.apk** ⭐ | 58.6 MB | أغلب الهواتف | [تحميل](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-8e6bfea-build-108/HOLOCALL-arm64.apk) |
| HOLOCALL-arm32.apk | 47 MB | هواتف 32-bit | [تحميل](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-8e6bfea-build-108/HOLOCALL-arm32.apk) |
| HOLOCALL-x86_64.apk | 49 MB | محاكيات | [تحميل](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-8e6bfea-build-108/HOLOCALL-x86_64.apk) |
| HOLOCALL-universal.apk | 141 MB | كل الأجهزة | [تحميل](https://github.com/Ahmedbecett/HOLOCALL/releases/download/holocall-1.6.1-8e6bfea-build-108/HOLOCALL-universal.apk) |

صفحة الإصدار: https://github.com/Ahmedbecett/HOLOCALL/releases/tag/holocall-1.6.1-8e6bfea-build-108

---

## كيف تستخدم الميزة على الهاتف

1. اتصل بالطرف الآخر (فيديو أو مكالمة 3D).
2. في مكالمة الفيديو: اضغط زر **«3D»** (الزر الأزرق في المنتصف) ← شغّل **3D Hologram**.
3. سيُعزل جسم الطرف الآخر عن الخلفية ويظهر **واقفًا كهولوغرام** فوق قاعدة الإسقاط،
   بألوانه الحقيقية، مع انعكاس أرضي وشبكة منظور وتوهّج حواف.
4. «Avatar View» = نصف/كامل/رأس فقط · «Environment» = تبديل لوحة الألوان · «3D Effects» = الجزيئات.

> على الأجهزة الضعيفة: عزل الشخص يعمل ~5 إطارات/ثانية فقط ويُشغَّل عند الطلب، فلا يؤثر على مكالمة فيديو عادية.

---

## ما تغيّر تقنيًا

| الملف | التغيير |
|---|---|
| `avatar-sdk/.../HologramRenderer.kt` | 4 تمريرات حجمية + rim/استدارة + زيغ لوني + تضييق منظوري + parallax من دوران الرأس + شبكة أرضية + تخزين الهندسة |
| `app/.../webrtc/LivePersonSegmenter.kt` | قص حول جسم الشخص (bbox) + تصحيح النسبة الحقيقية بعد تمديد 256×144 + بناء من مصفوفة البكسل |
| `feature-calls/.../ActiveCallScreen.kt` | زر «3D Hologram» أصبح فعّالًا في مكالمات الفيديو + الافتراضي فيديو خام |
| `app/.../call/CallActivity.kt` | `ensurePersonSegmenter()` — تشغيل العزل عند الطلب فقط |

### حدود تقنية (بصراحة)
هذا **إسقاط 2.5D حجمي** مبني على فيديو أحادي العدسة: العمق مُحاكى بشرائح وparallax وتظليل، وليس إعادة بناء ثلاثية الأبعاد بالمعنى الهندسي (يحتاج كاميرا عمق أو شبكة ML للعمق). لكن النتيجة البصرية هي «شخص واقف فوق الشاشة» كما في الصورة المرجعية، بشكله الحقيقي.
