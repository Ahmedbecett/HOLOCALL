# HOLOCALL — Product Specification v1

> «شاهد الشخص، واشعر بحضوره» — See the person. Feel the presence.
> هذا المستند يثبّت قرارات المنتج التقنية النهائية ويصف كيف يعمل التطبيق.

## 1) القرارات التقنية المثبتة

| القرار | الاختيار |
|---|---|
| اسم التطبيق | HOLOCALL |
| المنصة الأولى | Android |
| لغة البرمجة | Kotlin (Jetpack Compose) |
| المحرك ثلاثي الأبعاد | Unity (تحميل GLB + Lip Sync + Animation) |
| نوع الشخصيات | بشر واقعيون 3D من صور حقيقية بموافقة أصحابها |
| الاتصال | WebRTC (صوت/فيديو) عبر Socket.IO signaling |
| الخادم | Node.js (NestJS) |
| قاعدة البيانات | PostgreSQL (Neon) |
| التخزين | **Supabase Storage** بوابة S3 (`forcePathStyle`) — مجاني بالكامل بلا بطاقة؛ متوافق أيضاً مع R2/MinIO بنفس المتغيرات |
| الإشعارات | FCM HTTP v1 (ADC على Cloud Run، أو Service Account JSON سراً على Render) |
| نموذج العمل | مجاني أولاً مع خيارات مدفوعة لاحقاً |

## 2) الشكل والتجربة

**الشاشات الأساسية:**
1. **شاشة الاتصال الوارد** — الشخصية 3D + اسم المتصل + قبول/رفض (`IncomingCallActivity`).
2. **شاشة المكالمة** — الشخصية تتكلم وتتحرك مع الصوت (`CallActivity` + Unity + LipSync).
3. **إنشاء الشخصية** — رفع الصور → موافقة → إعادة بناء AI → Rigging → GLB (`AvatarCreationScreen`).
4. **تخصيص الشخصية** — الملابس والمظهر، وضعية الوقوف، الخلفية (`AvatarCustomizationScreen`).
5. **جهات الاتصال** — الأصدقاء والطلبات والمكالمات الأخيرة (`ContactsScreen` / `CallsScreen`).

**أنواع المكالمات** (`Call.callType`):
- `HOLOGRAM` — مكالمة صوتية تظهر فيها الشخصية ثلاثية الأبعاد (الوضع الافتراضي).
- `AUDIO` — مكالمة صوتية عادية (وضع التراجع عند ضعف الإنترنت).
- `VIDEO` — مكالمة فيديو بصورة الشخص الحقيقية (أو مجسمه).

## 3) البنية

```
HOLOCALL/
├── android/            # تطبيق Kotlin/Compose متعدد الوحدات
│   ├── app/            # MainActivity, NavHost, call screens, FCM, WebRTC
│   ├── core/           # network (Retrofit), database (Room), design, common
│   ├── feature/        # auth, home, contacts, calls, messages, profile, settings
│   └── avatar-sdk/     # عرض المجسم على Android (جسر نحو Unity)
├── unity-avatar/       # محرك الشخصية: ModelLoader, LipSync, Animations, Customization
├── backend/            # NestJS API (auth, users, contacts, calls, avatars, devices…)
├── web-demo/           # عرض توضيحي ويب
├── admin-dashboard/    # لوحة الإدارة (Next.js)
└── documentation/      # هذه الخطة والتوثيق
```

## 4) تدفقات العمل الأساسية

### إنشاء الإنسان الرقمي (4 مراحل)
1. **Photo Input** — صور من زوايا مختلفة، تُرفع مباشرة إلى R2 عبر Presigned URLs داخل مساحة المستخدم فقط (`storage/upload-url` يفرض `uploads/<userId>/…`).
2. **AI Reconstruction** — `POST /avatars/jobs` مع `consentConfirmed=true` (إلزامي) → طابور Bull.
3. **3D Rigging** — الهيكل وتعابير الوجه (`AvatarReconstructionProcessor`).
4. **Avatar Export** — GLB جاهز + preview + إشعار `AVATAR_COMPLETE` عبر FCM.

### المكالمات
1. `POST /calls` → `RINGING` + إشعار `INCOMING_CALL` في قاعدة البيانات **و FCM Push** (full-screen intent على Android).
2. `POST /calls/:id/accept` → `CONNECTED` + `startedAt/answeredAt`.
3. Socket.IO namespace `/signaling` بمصادقة JWT إلزامية؛ الغرف هي call IDs والمشاركة تُتحقق من قاعدة البيانات؛ relay للـ offer/answer/ICE داخل الغرفة فقط.
4. `reject`/`end` → إشعار `MISSED_CALL` للطرف الآخر.

## 5) الأمان والخصوصية (غير قابلة للتفاوض)

- **الموافقة**: إنشاء الصورة الرمزية يتطلب `consentConfirmed=true` + `consentVersion` — الرفض = رفض API.
- **منع انتحال الشخصية**: صور الإدخال يجب أن تكون داخل مساحة المستخدم نفسه؛ إبلاغ `IMPERSONATION` عبر `/reports`؛ حجب فوري عبر `POST /reports/users/:id/block`.
- **الخصوصية**: ملفات GLB تُحمَّل بروابط موقعة للمالك فقط؛ صورة الطرف الآخر عبر `GET /users/:id/avatar` **للأصدقاء المقبولين فقط**؛ `GET /users/:id` يخفي حقول الموافقة والمفاتيح.
- **تنبيه الذكاء الاصطناعي**: كل ردود الصور الرمزية تحمل `aiGenerated: true` لعرضها في الواجهات.
- **الحذف**: `DELETE /avatars/me` (يحذف الملفات من R2 + السجلات) و`DELETE /users/me` (حذف ناعم للحساب).
- **التشفير**: WebRTC مشفّر بالتصميم (DTLS-SRTP)؛ signaling محمي بـ JWT.

## 6) تطبيق FCM — يعمل الآن على Render (مجاني) وعلى Cloud Run (ADC)

- `FcmService` بثلاث أنماط مصادقة بالترتيب، بلا أي مفتاح في Git:
  1. **Render (الآن)**: الصق ملف Firebase **Service Account** JSON في متغير `FIREBASE_SERVICE_ACCOUNT_JSON` من لوحة Render → Environment (أو صيغته Base64 في `FIREBASE_SERVICE_ACCOUNT_JSON_BASE64`). FCM نفسه مجاني بلا تكلفة لكل رسالة.
  2. `GOOGLE_APPLICATION_CREDENTIALS` لملف مركّب.
  3. **Cloud Run**: ADC بهوية `holocall-runtime` تلقائياً (الأدوار: `firebasecloudmessaging.admin` + `serviceAccountTokenCreator`).
- ملف **`google-services.json` للعميل (أندرويد) مُضمّن في المستودع** (`android/app/google-services.json`, مشروع `holocall-d288b`) — هذا ملف إعدادات عميل عام وليس مفتاحاً سرياً؛ إضافة google-services مفعّلة، والإشعارات تعمل عند أول تشغيل للتطبيق.
- تسجيل التوكنات: `PUT /devices` (يستدعيه Android عند كل `onNewToken` وبعد الدخول).

## 7) الخطة المجانية 100% — كيف يعمل كل شيء بصفر تكلفة

| المكوّن | الخدمة | التكلفة |
|---|---|---|
| الخادم | Render (Docker free) | 0$ |
| قاعدة البيانات | Neon free | 0$ |
| التخزين | Supabase Storage free (1GB / 5GB egress / 50MB per upload، بلا بطاقة) | 0$ |
| الإشعارات | Firebase FCM (Spark) | 0$ |
| الأفاتار | **الأفاتار الافتراضي المدمج** حتى وصول مفاتيح AI | 0$ |

**إعداد Supabase Storage في 4 خطوات**: أنشئ مشروعاً مجانياً → Storage → New bucket باسم `holocall-assets` **Private** → Storage → S3 Access → Generate key → ضع في Render:
```
S3_ENDPOINT=https://<project-ref>.supabase.co/storage/v1/s3
S3_REGION=<region من صفحة S3 Access>
S3_ACCESS_KEY=<access key>
S3_SECRET_KEY=<secret>
S3_BUCKET=holocall-assets
```

**الأفاتار الافتراضي المجاني**: كل عملية إنشاء شخصية تكتمل اليوم بمجسم بشري افتراضي جاهز (`backend/assets/default_avatar.glb`, glTF 2.0 صالح ~10KB بملابس مطابقة للهوية البصرية) + معاينة PNG — يُخزَّن في R2 بمفاتيح المستخدم ويظهر فعلياً في المكالمات عبر `GET /users/:id/avatar` (للأصدقاء المقبولين، روابط موقعة صالحة ساعة).
**طبقة Gemini (مفعّلة الآن، اختيارية)**: مع `GEMINI_API_KEY` في بيئة الخادم — (1) عند إنشاء الشخصية يفحص Gemini صور المستخدم ويستخرج المظهر (شعر/بشرة/ملابس/بنية) بقيم محصورة في قوائم الواجهة ويُدمج في `Avatar.customization` تلقائياً؛ (2) `POST /avatars/me/customization/from-description` يحول وصف المستخدم بالكلام (بأي لغة) إلى تخصيص مطبق. بدون المفتاح: لا تحليل، والسلوك كالسابق تماماً. كل قيم AI تُفلتر عبر قائمة بيضاء قبل الحفظ (لا يمكن للنموذج حقن قيم خارج قوائم الواجهة).
**ملاحظة صادقة**: Gemini لا يولّد نماذج GLB ثلاثية الأبعاد — لا توجد خدمة مجانية موثوقة لهذا اليوم. المسار الفعلي: الهيومان الافتراضي + تخصيص ذكي من الصور/الكلام. لاستبدال المسار كاملاً بنموذج مُولَّد: ننفّذ الدوال الثلاث في `AvatarReconstructionProvider` (uploadFiles/processAvatar/downloadResult) — لا يتغير أي شيء آخر (الطابور، الحالات، التخزين، الإشعارات، الواجهات).

## 8) الحساب مثل أي تطبيق اجتماعي

- التسجيل: اسم كامل (Full Name) + username + بريد + كلمة مرور — حقل الاسم مضاف الآن في شاشة أندرويد ويُخزَّن كـ `displayName`.
- صورة الملف الشخصي: رفع عبر `POST storage/upload-url` (رابط PUT موقّع إلى R2 داخل مساحة المستخدم) ثم `PATCH profiles/me` بـ `profileImageKey` — نموذج أندرويد يدعمه الآن.

## 9) ترتيب تطبيق تغيير قاعدة البيانات (عمود واحد جديد)

`Avatar.customization` (JSONB) — **إضافي فقط**، ولا يُطبَّق على Neon إلا عبر:
```bash
psql "$DATABASE_URL" -f backend/prisma/sql/0001_avatar_customization.sql
```
ثم نشر الكود الجديد. لا `db push` ولا migrations جديدة على الإنتاج — راجع `backend/RENDER_DEPLOY.md`.

## 10) خطة التطوير المرحلية

1. **المرحلة الحالية**: API كامل (auth, contacts, calls, avatars, devices, FCM) + تطبيق Android بواجهات كاملة + محرك Unity + أفاتار افتراضي يعمل + إشعارات FCM حية.
2. **التالية**: كاميرا/رفع صور فعلي داخل `AvatarCreationScreen`، رفع صورة الملف الشخصي في الواجهة، موفّر إعادة بناء AI عند وصول المفاتيح، TURN server مجاني (coturn على أي VPS أو MetaRTC) للمكالمات عبر NAT الصارم.
3. **الإطلاق**: اختبار أمان/خصوصية، أداء وبطارية، نسخة تجريبية، ثم نشر أول إصدار.
