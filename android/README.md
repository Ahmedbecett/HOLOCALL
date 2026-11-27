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

## الإعداد المطلوب لتفعيل الإشعارات (FCM)

المشروع يُبنى بدون Firebase config، لكن لاستقبال المكالمات الواردة (Push):

1. أنشئ مشروع Firebase وأضف تطبيق Android بالحزمة `com.holocall.app`.
2. نزّل `google-services.json` وضعه في `android/app/google-services.json` (لا يُرفع إلى Git).
3. فعّل الإضافة في `android/app/build.gradle.kts`:
   ```kotlin
   plugins {
       // ... الموجود
       id("com.google.gms.google-services")
   }
   ```
   وأضف في `android/build.gradle.kts` ضمن `plugins`:
   ```kotlin
   id("com.google.gms.google-services") version "4.4.0" apply false
   ```
4. خدمات الإشعارات تعمل عبر `HOLOCALLFirebaseMessagingService` وتسجّل توكن الجهاز تلقائياً في `PUT /devices`.

## عنوان الخادم (API)

- Debug: `http://10.0.2.2:3000/api/v1/` (محاكي أندرويد → localhost)
- Release: `https://api.holocall.app/api/v1/`
- تُضبط في `android/core/core-network/build.gradle.kts` عبر `BuildConfig`.

## البناء

```bash
./gradlew assembleDebug
```
CI يبني APK تلقائياً في `.github/workflows/ci.yml`.
