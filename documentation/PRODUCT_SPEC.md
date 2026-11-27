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
| التخزين | Cloudflare R2 (S3-compatible) للصور والنماذج |
| الإشعارات | FCM HTTP v1 عبر ADC (بدون مفتاح JSON) |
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

## 6) تطبيق FCM عبر ADC (بدون مفتاح JSON)

- `FcmService` يستخدم `firebase-admin` + `applicationDefault()`.
- على Cloud Run: الهوية `holocall-runtime@…` تُكتشف تلقائياً؛ الأدوار المطلوبة: `roles/firebasecloudmessaging.admin` (مشروع) + `roles/iam.serviceAccountTokenCreator` (على الحساب نفسه).
- أماكن أخرى بدون ADC (مثل Render حالياً): الإرسال يتخطى بهدوء ولا يكسر الطلبات.
- تسجيل التوكنات: `PUT /devices` (يستدعيه Android عند كل `onNewToken` وبعد الدخول).

## 7) ترتيب تطبيق تغيير قاعدة البيانات (عمود واحد جديد)

`Avatar.customization` (JSONB) — **إضافي فقط**، ولا يُطبَّق على Neon إلا عبر:
```bash
psql "$DATABASE_URL" -f backend/prisma/sql/0001_avatar_customization.sql
```
ثم نشر الكود الجديد. لا `db push` ولا migrations جديدة على الإنتاج — راجع `backend/RENDER_DEPLOY.md`.

## 8) خطة التطوير المرحلية

1. **المرحلة الحالية**: API كامل (auth, contacts, calls, avatars, devices, FCM) + تطبيق Android بواجهات كاملة + محرك Unity.
2. **التالية**: كاميرا/رفع صور حقيقي داخل `AvatarCreationScreen`، موفّر إعادة بناء AI فعلي (بدل placeholder)، TURN server للمكالمات عبر NAT الصارم، اختبار جودة النماذج على أجهزة Android.
3. **الإطلاق**: اختبار أمان/خصوصية، أداء وبطارية، نسخة تجريبية، ثم نشر أول إصدار.
