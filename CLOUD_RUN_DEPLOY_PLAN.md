# خطة تجهيز ونشر HOLOCALL على Cloud Run (بدون JSON Key — خطة مجانية تماماً)

> Service Account المخصصة للتشغيل: `holocall-runtime@holocall-d288b.iam.gserviceaccount.com`
> المشروع: `holocall-d288b` — المصادقة عبر `applicationDefault()` (ADC) فقط.
> تاريخ المراجعة: 2026-11-27 — الفرع: `arena/ab23e251-holocall`

---

## 1) خلاصة مراجعة الكود — ما يستخدمه المشروع فعلياً اليوم

| المكوّن | الوضع الحالي في الكود | الأثر على Cloud Run |
|---|---|---|
| قاعدة البيانات | Prisma + Neon (Postgres) عبر `DATABASE_URL` | يكفي تمرير المتغير كما هو — **لا تغيير على Neon أو Prisma أو migrations** |
| الطوابير | Bull + ioredis → Redis خارجي (Upstash) عبر `REDIS_*` | يعمل من Cloud Run كما هو، متغيرات بيئة فقط |
| التخزين | Cloudflare R2 عبر AWS S3 SDK (`S3_*`) — **ليس Firebase Storage** | لا حاجة لأي Bucket في GCP ولا أي صلاحيات Storage |
| المصادقة | JWT خاص داخل NestJS (`JWT_SECRET`, `JWT_REFRESH_SECRET`) | Firebase Auth غير مستخدم → لا حاجة لأدوار Auth ولا custom tokens |
| إشعارات FCM | المتغيرات `FCM_*` معرّفة في `validation.schema.ts` لكن **الإرسال TODO** في `notifications.service.ts`، ولا يوجد `firebase-admin` في `package.json`، ولا endpoint لتسجيل `pushToken` (جدول `Device` جاهز في schema لكنه غير مستخدم) | **تُنفَّذ لاحقاً عبر ADC** — انظر القسم 5 |
| تطبيق Android | يوجد `HOLOCALLFirebaseMessagingService.kt` (TODO: إرسال التوكن للباكند)، ولا يوجد `google-services.json` ولا اعتماد firebase-messaging في Gradle | تجهيزات مجانية — انظر القسم 5 |
| الصحة | `GET /api/v1/health` موجودة وتفحص قاعدة البيانات | تصلح للاختبار بعد النشر |
| الحاوية | `backend/Dockerfile` (node:20-bookworm-slim) يقرأ `PORT` من البيئة | يعمل على Cloud Run مباشرة (`PORT=8080` تُحدَّده المنصة تلقائياً — لا تمرَّر يدوياً) |
| WebSockets | `signaling.gateway.ts` (Socket.IO) | مدعوم على Cloud Run مع `--timeout 3600` |

**الخلاصة:** الباكند لا يحتاج أي خدمة GCP وقت التشغيل غير Cloud Run نفسها + إذن إرسال FCM. لا Firebase Storage، لا Firestore، لا Firebase Auth.

---

## 2) الإجابة المباشرة عن الفوترة

- **نعم، يمكن تجهيز كل شيء الآن دون نشر.** كل ما يلي يُنجز اليوم بدون فوترة: صلاحيات IAM، تجهيزات الكود، السكربتات، التوثيق. النشر نفسه فقط هو ما يتوقف.
- **Cloud Run Admin API لا يمكن تفعيلها بدون ربط Billing Account — حتى مع الاستخدام المجاني.** هذا شرط من Google على مستوى تفعيل الـ API وليس تكلفة.
- **الخطة المجانية تماماً** (إن قرّرت ربط حساب فوترة لاحقاً):
  - الطبقة المجانية لـ Cloud Run في مناطق Tier 1 (ومنها `europe-west1` بلجيكا — الأقرب للجزائر): **180,000 vCPU-ثانية + 360,000 GiB-ثانية + 2 مليون طلب شهرياً مجاناً**.
  - يُبقي على `min-instances = 0` (النسخ النشطة دائماً لا تدخل ضمن المجاني).
  - إنشاء ميزانية (Budget) بحد 1$ مع تنبيهات بريدية — توقفك من أي فاتورة غير متوقعة.
  - الملفات الكبيرة تُنقل مباشرة من/إلى R2 عبر Presigned URLs ولا تمر عبر Cloud Run → بقاء الحركة الصادرة صغيرة جداً.
  - النتيجة: ضمن هذه الحدود الفاتورة = **0$**.
- **إن كانت البطاقة غير مقبولة نهائياً:** يبقى Render شغالاً كما هو، وكل التحضير أدناه يُنجز، ويصبح النشر على Cloud Run «أمراً واحداً» متى اتُّخذ القرار. لا توجد طريقة لنشر Cloud Run بدون ربط فوترة إطلاقاً.
- ربط الفوترة يتم داخل Google Cloud Console فقط. **لا تُرسل أي بيانات دفع أو مفاتيح في هذه المحادثة.**

---

## 3) صلاحيات IAM بدقة (بدون Owner/Editor)

### 3.1 أدوار `holocall-runtime` — وقت التشغيل

| الدور | مستوى المنح | السبب |
|---|---|---|
| `roles/firebasecloudmessaging.admin` | على المشروع | الإرسال عبر FCM HTTP v1: يمنح `cloudmessaging.messages.create` + `firebase.projects.get` فقط |
| `roles/iam.serviceAccountTokenCreator` | على حساب الخدمة **نفسه** | يسمح `signJwt`/`signBlob` عن بُعد عبر IAM Credentials API — هذا ما يعتمد عليه `firebase-admin` مع ADC لعدم وجود مفتاح JSON. لا يمنح صلاحية على أي موارد أخرى |

### 3.2 ما لا يُمنح أبداً
- `roles/firebase.admin` (أوسع من الحاجة بكثير)، `Editor`، `Owner`.
- أي دور Storage/GCS — الكود يستخدم R2 وليس Firebase Storage.
- أي دور Firestore/Database — لا يستخدم المشروع Firestore.

### 3.3 متطلبات Firebase Storage / FCM / signBlob تحديداً (الطلب رقم 5)
| الميزة | المطلوب فعلياً | هل نحتاجها الآن؟ |
|---|---|---|
| **FCM** (إرسال إشعارات Push) | `roles/firebasecloudmessaging.admin` على المشروع + تفعيل "Firebase Cloud Messaging API (V1)" (مفعّل افتراضياً لمشاريع Firebase الجديدة — يُتحقق منه في Firebase Console → Project settings → Cloud Messaging) | نعم — يُمنح الآن |
| **signBlob / signJwt** | `roles/iam.serviceAccountTokenCreator` على الحساب نفسه + تفعيل `iamcredentials.googleapis.com` | نعم — يُمنح الآن (بديل المفتاح JSON عند استخدام ADC) |
| **Firebase Storage** | لا شيء — **الكود لا يستخدمه** (R2 بدلاً منه). إن تُبنِّي إليه مستقبلاً: `roles/storage.objectAdmin` **على الـ Bucket فقط** + `signBlob` مغطى أصلاً بـ TokenCreator لإنشاء Signed URLs | لا — لا bucket ولا صلاحيات الآن |

### 3.4 أدوار مَن ينشر (حسابك الشخصي) — للمرجعية فقط
إن كنت مالك المشروع فأنت تملكها غالباً: `roles/run.admin`، `roles/iam.serviceAccountUser` على `holocall-runtime`، `roles/artifactregistry.writer`، `roles/cloudbuild.builds.builder` + `roles/storage.objectAdmin` (حاوية بناء Cloud Build).

---

## 4) الأوامر الجاهزة — ما يُنفَّذ الآن (بدون فوترة)

السكربت: **`deploy/cloud-run/00-prepare-iam.sh`** — يمنح الدورين أعلاه ويتحقق منهما. تغييرات IAM لا تتطلب فوترة. (إن رفض `gcloud services enable` تفعيل `iamcredentials.googleapis.com` بسبب الفوترة، انتقل سطره إلى ما بعد ربط الفوترة.)

التحقق اليدوي السريع:
```bash
gcloud projects get-iam-policy holocall-d288b \
  --flatten="bindings" --filter="bindings.members:serviceAccount:holocall-runtime@holocall-d288b.iam.gserviceaccount.com" \
  --format="table(bindings.role)"
```
المتوقع: `roles/firebasecloudmessaging.admin` فقط على مستوى المشروع (والدور الثاني يظهر على حساب الخدمة نفسه).

---

## 5) تجهيزات الكود المتبقية قبل النشر (كلها بدون فوترة)

1. **إضافة `firebase-admin` وإنشاء `FcmService` عبر ADC** (بدل متغيرات `FCM_*` ومسار المفتاح JSON):
   ```ts
   // backend/src/notifications/fcm.service.ts — مقترح
   import { initializeApp, applicationDefault } from 'firebase-admin/app';
   import { getMessaging } from 'firebase-admin/messaging';

   @Injectable()
   export class FcmService {
     private enabled = false;
     constructor(config: ConfigService) {
       try {
         // على Cloud Run: يحمل الهوية من خادم metadata تلقائياً (بدون أي مفتاح)
         // على Render/محلياً: يبقى معطلاً إن لم تتوفر ADC — لا يكسر الإقلاع
         initializeApp({ credential: applicationDefault() });
         this.enabled = true;
       } catch (e) {
         this.logger.warn('FCM disabled: no ADC credentials found');
       }
     }
     sendToDevice(token: string, title: string, body: string, data?: Record<string, string>) {
       if (!this.enabled || !token) return;
       return getMessaging().send({ token, notification: { title, body }, data });
     }
   }
   ```
   - متغيرات `FCM_PROJECT_ID/FCM_PRIVATE_KEY/FCM_CLIENT_EMAIL` **تُحذف من مخطط التحقق والنشر** — `applicationDefault()` يكتشف المشروع تلقائياً من Cloud Run.
2. **Endpoint لتسجيل توكن الجهاز**: `POST /api/v1/devices` (أو ضمن auth) يكتب في `Device.pushToken` — الحقل موجود في schema ولا يحتاج أي تغيير على قاعدة البيانات.
3. **ربط `createNotification` بالإرسال** عبر `FcmService` مع عزل الأعطال (فشل الإرسال لا يفشل الطلب الرئيسي).
4. **تطبيق Android (مجاني):** تسجيل التطبيق `com.holocall.app` في Firebase Console → تنزيل `google-services.json` → إضافة `com.google.gms.google-services` + `firebase-messaging` في Gradle → تنفيذ `onNewToken` لإرسال التوكن إلى الـ endpoint الجديد.
5. **لا شيء آخر على Neon/Prisma**: لا `migrate deploy` ولا `db push` وقت النشر — الـ `CMD` في Dockerfile هو `node dist/main` فقط (تم التحقق)، وسكربت النشر لا يشغل أي أمر migrate.
6. اختبار محلي لمسار ADC بدون مفتاح JSON: على جهازك `gcloud auth application-default login` ثم تشغيل الباكند — يجب أن يعمل `initializeApp` بدون `GOOGLE_APPLICATION_CREDENTIALS`.

---

## 6) متغيرات البيئة على Cloud Run (نقلها من render.yaml)

| المتغير | القيمة | سر؟ |
|---|---|---|
| `NODE_ENV` | `production` | لا |
| `API_PREFIX` | `api/v1` | لا |
| `DATABASE_URL` | نفس قيمة Neon الحالية دون أي تعديل | نعم |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_USERNAME` / `REDIS_PASSWORD` / `REDIS_TLS` | نفس قيم Upstash | كلمة المرور نعم |
| `JWT_SECRET` / `JWT_REFRESH_SECRET` | نفس القيم | نعم |
| `S3_ENDPOINT` / `S3_REGION` / `S3_ACCESS_KEY` / `S3_SECRET_KEY` / `S3_BUCKET` | نفس قيم R2 | نعم |
| `S3_PRESIGNED_URL_EXPIRES` | `3600` | لا |
| `CORS_ORIGINS` | أثناء الانتقال: أصول العملاء **+ أي أصل تجريبي** مفصولة بفواصل | لا |
| `STUN_SERVER` / `TURN_SERVER_URL` / `TURN_USERNAME` / `TURN_PASSWORD` | كما في Render | نعم |
| `AVATAR_RECON_PROVIDER` | `placeholder` | لا |
| `PORT` | **لا تُمرَّر** — Cloud Run يضبطها (8080) تلقائياً | — |
| `FCM_*` | **تُحذف نهائياً** — تستبدلها ADC | — |

أثناء الانتقال: يُفضَّل نقل القيم السرية إلى Secret Manager لاحقاً (مع `roles/secretmanager.secretAccessor` للـ SA و`--set-secrets`) — تحصين اختياري لا يمنع النشر.

---

## 7) النشر عند اكتمال الشروط (يتطلب ربط الفوترة)

السكربت: **`deploy/cloud-run/10-deploy.sh`** — يفعل بالترتيب:
1. تفعيل الـ APIs: `run.googleapis.com`, `artifactregistry.googleapis.com`, `iamcredentials.googleapis.com`, `cloudbuild.googleapis.com`.
2. إنشاء مستودع Artifact Registry `holocall` في `europe-west1`.
3. بناء الصورة ودفعها من مجلد `backend/` عبر Cloud Build.
4. النشر بهوية `holocall-runtime` مع:
   - `--allow-unauthenticated` (الـ API عامة والحماية بـ JWT داخل التطبيق — نفس نمط Render الحالي؛ أي تقييد OIDC على مستوى Cloud Run سيكسر عملاء Android/web).
   - `--min-instances 0 --max-instances 2` (بقاء ضمن المجاني).
   - `--timeout 3600` (اتصالات WebSocket طويلة للمكالمات).
   - `--cpu 1 --memory 1Gi` (Prisma + sharp؛ يمكن تخفيضها إلى 512Mi لاحقاً).
   - `--env-vars-file` مؤقت يُبنى من متغيرات صَدَفك المحلية (لا تُكتب الأسرار في الملفات ولا في Git).
   - لا يوجد أي أمر migrations في النشر أو في الحاوية.
5. طباعة رابط الخدمة.

القيم السرية تُصدَّر محلياً قبل التشغيل (في صَدَفك فقط):
```bash
export DATABASE_URL='...' JWT_SECRET='...' JWT_REFRESH_SECRET='...' \
       REDIS_HOST='...' REDIS_PASSWORD='...' S3_ENDPOINT='...' \
       S3_ACCESS_KEY='...' S3_SECRET_KEY='...' S3_BUCKET='...' \
       CORS_ORIGINS='https://origin1,https://origin2'
./deploy/cloud-run/10-deploy.sh
```

---

## 8) الاختبار وقطع الانتقال (Render يبقى شغالاً حتى النهاية)

السكربت: **`deploy/cloud-run/20-smoke-test.sh <SERVICE_URL>`** — يفحص:
1. `/api/v1/health` → `healthy` (قاعدة البيانات up).
2. `/api/docs` → 200.
3. مسار محمي بدون توكن → **401** (الحماية تعمل).
4. CORS preflight → رؤوس `Access-Control-Allow-*`.
5. مصافحة Socket.IO `/socket.io/?EIO=4&transport=polling` → 200 (WebSockets تعمل).
6. تحقق إضافي من أن الخدمة تعمل بهوية `holocall-runtime` (`gcloud run services describe ... --format 'value(template.serviceAccountName)'`).

**ترتيب قطع الانتقال (لا تُنفَّذ إلا بعد نجاح الاختبارات أعلاه وفترة تجريبية):**
1. اختبار تسجيل مستخدم + تسجيل دخول + إرسال رسالة + مصافحة مكالمة بين جهازين على نسخة Cloud Run.
2. تحديث `CORS_ORIGINS` وقاعدة عملاء Android/web-demo إلى رابط Cloud Run (العملاء يقرؤون الـ API URL من إعداد — التغيير قابل للعكس).
3. مراقبة سجلات Cloud Run (`gcloud run services logs read holocall-api --region europe-west1`) والتنبيهات.
4. **فقط بعد التأكد**: تعطيل/حذف خدمة Render — وقبل ذلك تبقى كخطة تراجع فورية (إعادة رابط API في العملاء إلى Render).

---

## 9) قواعد صارمة (لا تفعل)

- لا مفتاح JSON خاص بأي حساب خدمة — لا إنشاء ولا تخزين.
- لا `Owner` ولا `Editor` ولا `roles/firebase.admin` على `holocall-runtime`.
- لا تعديل على Neon أو `prisma/schema.prisma` أو تشغيل migrations (لا يوجد مجلد migrations أصلاً — الحاجز في `RENDER_DEPLOY.md` يبقى سارياً).
- لا `prisma db push` على قاعدة الإنتاج.
- لا تعطيل أو حذف خدمة Render قبل إتمام الفترة التجريبية على Cloud Run.
- لا أسرار في المحادثة ولا في Git — كل القيم تُصدَّر محلياً أو تُدار في consoles.

---

## 10) قائمة التحقق النهائية قبل النقر على Deploy

- [ ] `roles/firebasecloudmessaging.admin` ممنوح لـ `holocall-runtime` (على المشروع).
- [ ] `roles/iam.serviceAccountTokenCreator` ممنوح لـ `holocall-runtime` (على نفسه).
- [ ] `iamcredentials.googleapis.com` مفعّل.
- [ ] `FcmService` بـ ADC مدمج + `POST /api/v1/devices` للتوكن + ربط الإشعارات.
- [ ] `google-services.json` مضاف لتطبيق Android وإرسال التوكن منفَّذ.
- [ ] `google-services` + `firebase-messaging` في Gradle و`HOLOCALLFirebaseMessagingService.onNewToken` يرسل للباكند.
- [ ] سكربت `00-prepare-iam.sh` نُفِّذ ونجح تحقق الأدوار.
- [ ] كل متغيرات القسم 6 جاهزة محلياً للتصدير (بدون `PORT` وبدون `FCM_*`).
- [ ] حساب فوترة مربوط (قرار منفصل) + Budget بحد 1$ مع تنبيهات.
- [ ] اختبارات `20-smoke-test.sh` خضراء على Cloud Run قبل أي تغيير على Render أو العملاء.
