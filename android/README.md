# HOLOCALL Android

تطبيق Kotlin / Jetpack Compose متعدد الوحدات (single-activity, Compose Navigation).

## الوحدات

| الوحدة | المحتوى |
|---|---|
| `:app` | MainActivity, HolocallNavHost, شاشات المكالمات (Incoming/Active), WebRtcManager, خدمة FCM |
| `:core:core-network` | Retrofit client, AuthInterceptor, TokenManager (DataStore), نماذج API |
| `:core:core-database` | Room (تخزين محلي) |
| `:core:core-design` | الثيم والألوان والمكوّنات المشتركة |
| `:core:core-common` | أدوات مشتركة (Result, Extensions) |
| `:feature:feature-auth` | تسجيل الدخول وإنشاء الحساب |
| `:feature:feature-home` | الشاشة الرئيسية |
| `:feature:feature-contacts` | الأصدقاء وطلبات الصداقة |
| `:feature:feature-calls` | سجل المكالمات وشاشة المكالمة النشطة |
| `:feature:feature-messages` | المحادثات |
| `:feature:feature-profile` | الملف الشخصي، إنشاء الصورة الرمزية، **تخصيصها** (ملابس/مظهر/وضعية/خلفية) |
| `:feature:feature-settings` | الإعدادات |
| `:avatar-sdk` | جسر عرض المجسم ثلاثي الأبعاد |

## الإشعارات (FCM) — جاهزة ومضمّنة ✅

- `android/app/google-services.json` (مشروع `holocall-d288b`) **مُضمّن في المستودع** — هذا ملف إعدادات عميل عام وليس مفتاحاً سرياً، وإضافة `com.google.gms.google-services` مفعّلة.
- `HOLOCALLFirebaseMessagingService` يسجل توكن الجهاز تلقائياً في `PUT /devices` عند أول تشغيل وعند كل تجديد توكن.
- **الخادم**: لتفعيل الإرسال على Render، الصق ملف Firebase *Service Account* (Firebase Console → Project settings → Service accounts → Generate new private key) في متغير البيئة `FIREBASE_SERVICE_ACCOUNT_JSON` من لوحة Render → Environment. لا ترسله أبداً في المحادثة أو Git.
- أزرار المكالمات تعمل حتى بدون إشعارات (حالة التطبيق المفتوح تستقبل عبر Socket.IO).

## عنوان الخادم (API)

- Debug / Release: `https://holocall-backend.vercel.app/api/v1/`
- Socket.IO: `https://holocall-0968.onrender.com`
- تُضبط في `android/core/core-network/build.gradle.kts` عبر `BuildConfig`.

## البناء

```bash
./gradlew assembleDebug
```
CI يبني APK تلقائياً في `.github/workflows/ci.yml`.
