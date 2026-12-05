# HOLOCALL — Product Specification v1

> «شاهد الشخص، واشعر بحضوره» — See the person. Feel the presence.
> هذا المستند يثبّت قرارات المنتج التقنية النهائية ويصف كيف يعمل التطبيق.

## 1) القرارات التقنية المثبتة

| القرار | الاختيار |
|---|---|
| اسم التطبيق | HOLOCALL |
| المنصة الأولى | Android |
| لغة البرمجة | Kotlin (Jetpack Compose) |
| المحرك ثلاثي الأبعاد | محرك OpenGL ES 2.0 أصلي (`android/avatar-sdk` — glTF 2.0/GLB + ARCore Depth + Lip-Sync + MotionRetargeter) |
| نوع الشخصيات | بشر 3D عبر مزودي إعادة بناء حقيقيين (`meshy` / `tripo` / `http`) + بديل `parametric` + تحليل مظهر Gemini، بموافقة صريحة إلزامية |
| الاتصال | WebRTC (صوت/فيديو/هولوجرام) عبر Socket.IO signaling + خوادم STUN/TURN (Metered TURN أو coturn HMAC-SHA1) |
| الخادم | Node.js (NestJS) على **Vercel** (`https://holocall-backend.vercel.app`) |
| قاعدة البيانات والتخزين | **Supabase PostgreSQL** + **Supabase Storage** (بوابة S3 خاصة للمستخدم `uploads/<userId>/...`) |
| الإشعارات | Firebase FCM HTTP v1 (عبر `FIREBASE_SERVICE_ACCOUNT_JSON` في بيئة الخادم فقط) |
| نموذج العمل | باقات اشتراك فعلية عبر `/api/v1/subscriptions` (`FREE` / `PLUS` / `CREATOR`) مرتبطة بجدول `Subscription` |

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

## 7) البنية الإنتاجية ومزودو الذكاء الاصطناعي والـ TURN

| المكوّن | الخدمة الإنتاجية | متغيرات البيئة (الخادم فقط) |
|---|---|---|
| الخادم (API) | Vercel (`holocall-backend.vercel.app`) | `DATABASE_URL`, `JWT_SECRET`, `JWT_REFRESH_SECRET` |
| قاعدة البيانات والتخزين | Supabase PostgreSQL + Supabase Storage (S3) | `S3_ENDPOINT`, `S3_REGION`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_BUCKET` |
| WebRTC TURN | Metered TURN أو coturn HMAC-SHA1 | `METERED_TURN_USERNAME`/`PASSWORD` أو `TURN_STATIC_AUTH_SECRET`, `TURN_MAX_CREDENTIALS_PER_HOUR` |
| إعادة بناء 3D | Meshy / Tripo3D / HTTP مخصص + بديل `parametric` | `AVATAR_RECON_PROVIDER`, `AVATAR_RECON_API_KEY`, `AVATAR_RECON_API_URL`, `AVATAR_RECON_MAX_JOBS_PER_HOUR` |
| Gemini AI | Gemini Flash (`gemini-flash-latest` + احتياطي `2.5-flash`) | `GEMINI_API_KEY` (في بيئة الخادم فقط) |
| الإشعارات | Firebase FCM HTTP v1 | `FIREBASE_SERVICE_ACCOUNT_JSON` / `BASE64` |
| الاشتراكات | `/api/v1/subscriptions` (`FREE`/`PLUS`/`CREATOR`) | `STRIPE_WEBHOOK_SECRET`, `SUBSCRIPTION_CHECKOUT_BASE_URL` |
| لوحة الإدارة | `admin-dashboard` متصلة بـ `/api/v1/admin/*` | `ADMIN_USER_IDS`, `ADMIN_API_KEY` |

**إعادة بناء 3D الحقيقية (`AvatarReconstructionProvider`)**: تعمل خلف طابور Bull الحالي (`avatar-reconstruction`) ونفس حالات `avatar_jobs` (`PENDING -> UPLOADING -> PROCESSING -> RIGGING -> OPTIMIZING -> COMPLETED | FAILED`) دون تغيير أي عقد API أو مسار تخزين (`uploads/<userId>/...` -> `avatars/<userId>/...`). تدعم التبديل عبر `AVATAR_RECON_PROVIDER` بين `meshy` و`tripo` و`http` (لخادم TripoSR/Hunyuan3D أو Lume/Tao AI) مع `parametric` كبديل محلي مضمون، وحصة حماية ساعية وتحقق ثنائي من صيغة GLB.
**طبقة Gemini المفعّلة**: (1) تحليل صور المستخدم إلى سمات مظهر مقيدة بقائمة بيضاء صارمة؛ (2) `POST /avatars/me/customization/from-description` لتحويل الوصف النصي بأي لغة إلى تخصيص مطبق؛ (3) رفيق HOLOCALL AI ثلاثي الأبعاد (`CompanionService`) بحدود `MAX_TURNS=12` و`MAX_REPLY_CHARS=600`.

## 8) الحساب والمجموعات وMoments والاشتراكات

- **التسجيل والملف الشخصي**: اسم كامل (`displayName`) + `username` + بريد/هاتف + صورة ملف شخصي مرفوعة داخل مساحة المستخدم الخاصة.
- **المحادثات الجماعية (+3 أعضاء)**: إنشاء مجموعة للأصدقاء المقبولين، قائمة `members` و`memberCount`، توزيع إشعارات الرسائل لجميع الأعضاء، وإضافة عضو (`POST /conversations/:id/members`) أو مغادرة المجموعة (`DELETE /conversations/:id/members/me`).
- **HOLO Moments**: قصص نصية وصورية صالحة 24 ساعة للأصدقاء المقبولين فقط مع عداد مشاهدين وحذف للمؤلف فقط، متكاملة مع شاشة `MomentsScreen` على Android.
- **الاشتراكات**: `GET /subscriptions/plans`، `GET /subscriptions/me`، `POST /subscriptions/checkout`، `POST /subscriptions/cancel`، و`POST /subscriptions/webhook` المحمي بتوقيع HMAC-SHA256.

## 9) مزامنة قاعدة البيانات

يدعم الخادم مزامنة إضافية آمنة عبر `SchemaSyncRunner` + فحص `api-smoke.yml` على الإنتاج لضمان تطابق Prisma Schema مع Supabase دون حذف أي بيانات.

## 10) حالة الجاهزية للإطلاق

1. **مُنجز ومُختبر آلياً (CI + Jest + Android Unit Tests + APK Build)**:
   - الخادم الكامل (Auth, Contacts, Calls, Signaling, TURN ICE, Real 3D Reconstruction Adapters, Gemini AI, Group Chats, Moments, Subscriptions, Live Admin API).
   - لوحة الإدارة الحية (`admin-dashboard`) متصلة بالخادم بدون أرقام ثابتة.
   - تطبيق Android بواجهات Compose ومحرك OpenGL ES 2.0 (`avatar-sdk`) ورفيق HOLOCALL AI ثلاثي الأبعاد.
2. **يتطلب تحققاً ميدانياً على أجهزة فعلية قبل النشر العام**:
   - راجع قائمة التحقق التفصيلية في `docs/DEVICE_VERIFICATION_STATUS.md` (اختبار مكالمة بين جهازين على 4G/Wi-Fi، تتبع الوجه/الجسم على كاميرا فعلية، وحجب ARCore Depth).
