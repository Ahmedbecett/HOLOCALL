# محرك إعادة البناء ثلاثي الأبعاد والهولوغرام بالذكاء الاصطناعي في HOLOCALL

> وثيقة معمارية وهندسية وقانونية مرجعية لمحرك توليد الأفاتار ثلاثي الأبعاد في **HOLOCALL** (مع الحفاظ الكامل على هوية التطبيق وواجهته ومنطق المكالمات والأداء على أجهزة أندرويد المتوسطة).

---

## 1. البنية المعمارية المفصولة إلى 7 طبقات (Layered Architecture)

تعمل كل طبقة بشكل مستقل ويمكن تبديل مزود الذكاء الاصطناعي من إعدادات الخادم (`ENV`) فقط دون إعادة بناء تطبيق أندرويد أو المساس بالواجهة:

| الطبقة | المسؤولية الفعلية | التنفيذ داخل المستودع |
|---|---|---|
| **1. Avatar Reconstruction Service** | استقبال صور المستخدم بموافقة صريحة (`consentConfirmed=true` + `consentVersion`)، التحقق من ملكية المسار (`uploads/<userId>/`), الجدولة عبر Bull Queue، حفظ النموذج النهائي (`avatars/<userId>/model_<ts>.glb`) وإعادة استخدامه في كل المكالمات دون إعادة التوليد. | `backend/src/avatars/avatars.{controller,service}.ts`<br>`backend/src/avatars/processors/avatar-reconstruction.processor.ts` |
| **2. AI 3D Generation Provider** | طبقة موحدة تدعم التبديل عبر `AVATAR_RECON_PROVIDER`:<br>• `tripo`: **Tripo3D v2 OpenAPI** (صورة واحدة `image_to_model` أو متعددة الزوايا `multiview_to_model`)<br>• `trellis`: **Microsoft TRELLIS** (خادم GPU ذاتي الاستضافة – رخصة MIT)<br>• `hunyuan3d`: **Tencent Hunyuan3D-2** (خادم GPU ذاتي الاستضافة)<br>• `meshy` / `http` / `parametric` | `backend/src/avatars/providers/avatar-reconstruction.provider.ts`<br>`services/avatar-gpu-worker/server.py` |
| **3. Avatar Rigging Service** | طبقة مستقلة عن التوليد لتجهيز الهيكل العظمي (Armature + Automatic Weights) وتقليل المضلعات إلى ≤30,000 مثلث لأجهزة أندرويد المتوسطة، عبر `AVATAR_RIGGING_PROVIDER`:<br>• `none`: فحص صادق لوجود `skins`/`joints` في ملف GLB<br>• `tripo`: Tripo v2 `animate_rig`<br>• `blender`: خدمة Blender headless معزولة عبر CLI subprocess | `backend/src/avatars/rigging/avatar-rigging.service.ts`<br>`services/avatar-gpu-worker/blender_rig.py` |
| **4. Body Tracking Engine** | تتبع حركة الرأس والجذع والذراعين واليدين والقدمين على الجهاز (`MediaPipe Pose/Holistic`) وتحويلها إلى دوران مفاصل (`MotionRetargeter` مع معادلات دوران الذراع/الساق المصححة والمختبرة). | `android/avatar-sdk/src/main/kotlin/com/holocall/avatar/motion/MotionRetargeter.kt` |
| **5. Facial Animation Engine** | تتبع تعابير الوجه والعينين وزاوية الرأس (`ML Kit FaceDetection` / `FaceTrackingSink`) ومزامنة حركة الشفاه مع الصوت (`LipSync`). (يمكن إضافة `OpenSeeFace` بترخيص BSD-2-Clause لخيارات تتبع أدق على سطح المكتب/الهاتف). | `android/app/src/main/kotlin/com/holocall/app/webrtc/FaceTrackingSink.kt` |
| **6. Real-Time Synchronization** | بث بيانات الحركة وتعابير الوجه والصوت لحظياً عبر WebRTC DataChannel & MediaStream مع خوادم STUN/TURN (Metered + coturn HMAC). | `backend/src/ice/ice.service.ts` + Android WebRTC layer |
| **7. AR Rendering Engine** | عرض المجسم ثلاثي الأبعاد بالحجم الحقيقي فوق شاشة الهاتف ودمجه مع الغرفة عبر `ARCore` و `OpenGL ES` (مع `DEPTH16` occlusion و MiDaS depth ومراجعة دقة GLSL ES). ويمكن عرض نفس ملفات `.glb` على الويب عبر `Three.js` (MIT). | `android/app/src/main/kotlin/com/holocall/app/ar/ArHologramView.kt`<br>`android/app/src/main/kotlin/com/holocall/app/depth/MidasDepthEstimator.kt` |

---

## 2. مراجعة التراخيص القانونية والاستخدام التجاري (تم التحقق مباشرة من المستودعات الرسمية)

| المشروع | الترخيص الرسمي | الاستخدام التجاري | قيود وملاحظات قانونية إلزامية |
|---|---|---|---|
| **Microsoft TRELLIS** (`microsoft/TRELLIS`) | **MIT License** | ✅ مسموح عالمياً بلا قيود إقليمية أو حدود مستخدمين | **الخيار المفتوح المصدر الموصى به كافتراضي عالمي** للخادم الذاتي (خاصةً لأي مستخدمين في أوروبا/بريطانيا/كوريا). |
| **Tencent Hunyuan3D-2** (`Tencent-Hunyuan/Hunyuan3D-2`) | **Tencent Hunyuan 3D 2.0 Community License** | ⚠️ مشروط (< 1 مليون مستخدم نشط شهرياً MAU) | **مهم جداً:** يستثني صراحةً الاستخدام داخل **الاتحاد الأوروبي (EU) والمملكة المتحدة (UK) وكوريا الجنوبية (South Korea)**؛ يتطلب ترخيصاً مكتوباً فوق 1M MAU (`hunyuan3d@tencent.com`)؛ يمنع تدريب نماذج AI منافسة على مخرجاته؛ يتطلب الإشارة للاستخدام دون الادعاء بالانتماء لـ Tencent؛ مخرجات GLB ملك للتطبيق/المستخدم. |
| **Blender** (`blender/blender`) | **GNU GPL v3** | ✅ مسموح بشرط العزل التشغيلي | يجب تشغيله **حصرياً كعملية CLI خارجية معزولة** (`blender --background --python blender_rig.py`) عبر خدمة HTTP منفصلة (`services/avatar-gpu-worker`) دون ربط مكتباته داخل كود HOLOCALL. ملفات `.glb` الناتجة لا تخضع لـ GPL. |
| **MediaPipe** (`google-ai-edge/mediapipe`) | **Apache-2.0** | ✅ مسموح تجارياً | الاحتفاظ بإشعارات حقوق النشر والإسناد. |
| **OpenSeeFace** (`emilianavt/OpenSeeFace`) | **BSD-2-Clause** | ✅ مسموح تجارياً | الاحتفاظ بإشعار حقوق النشر. |
| **Three.js** (`mrdoob/three.js`) | **MIT License** | ✅ مسموح تجارياً | مناسب لأي معاينة ويب مستقبلية لملفات `.glb`. |
| **Google ARCore SDK** | **Apache-2.0** | ✅ مسموح تجارياً | يعمل على أجهزة أندرويد الداعمة لـ ARCore مع مسار بديل (`MiDaS` / وضع 3D بدون ARCore) للأجهزة المتوسطة. |
| **Tripo3D API** | خدمة تجارية مدفوعة (Credits) | ✅ وفق شروط Tripo3D | مثالي لمرحلة الاختبار والإطلاق الأولي قبل استئجار/تشغيل خادم GPU ذاتي. |

---

## 3. سياسة الصدق الهندسي والأمان وإدارة التكلفة

1. **سرية المفاتيح**: `AVATAR_RECON_API_KEY` و `AVATAR_RIGGING_API_KEY` تُحفظ حصراً في متغيرات بيئة الخادم (Vercel / GPU Worker) ولا تدخل أبداً كود أندرويد أو Git.
2. **لا نماذج وهمية عند الفشل**:
   - عند ضبط `AVATAR_RECON_FALLBACK_TO_PARAMETRIC=false` (الوضع الموصى به للإنتاج الصادق)، فإن نفاد رصيد Tripo (`HTTP 402` أو رمز `2010`) أو فشل خادم GPU يُنهي المهمة برمز خطأ واضح (`PROVIDER_INSUFFICIENT_CREDITS` / `PROVIDER_NOT_CONFIGURED` / `PROVIDER_UPSTREAM_ERROR`) ولا يولّد أبداً مجسماً مزيفاً يقدمه على أنه شبيه المستخدم.
   - إذا اختار المشغّل تفعيل `AVATAR_RECON_FALLBACK_TO_PARAMETRIC=true` أثناء الاختبار، يتم وسم النتيجة صراحةً بـ `isFallback: true` وبإشعار واضح في السجلات.
3. **إعادة الاستخدام وتقليل التكلفة**:
   - لا تبدأ أي عملية توليد دون موافقة صريحة (`consentConfirmed: true` + `consentVersion`).
   - يُخزَّن المجسم في التخزين السحابي الخاص بالمستخدم ويُعاد تحميله في جميع المكالمات اللاحقة دون إعادة توليده.
   - حماية الميزانية بحد أقصى بالساعة (`AVATAR_RECON_MAX_JOBS_PER_HOUR=20`) وإحصائيات استهلاك فورية (`getUsageStats()`).
4. **أداء أجهزة أندرويد المتوسطة**:
   - تحديد عدد المضلعات في Tripo و Meshy و Blender عند `30,000` مثلث كحد أقصى (`face_limit` / `RIG_TARGET_TRIS`).
   - حجم GLB أقصى `50 MB` مع تحقق فوري من ترويسة `glTF` الثنائية (`0x46546c67`).

---

## 4. متغيرات البيئة للتبديل الفوري بين المزودين

### الخيار 1: Tripo3D (الإطلاق الأولي السريع)
```env
AVATAR_RECON_PROVIDER=tripo
AVATAR_RECON_API_KEY=tsk_... # مفتاح Tripo الحقيقي (حصراً على الخادم)
AVATAR_RECON_FALLBACK_TO_PARAMETRIC=false
AVATAR_RECON_MAX_JOBS_PER_HOUR=20
AVATAR_RIGGING_PROVIDER=tripo
```

### الخيار 2: خادم GPU ذاتي (Microsoft TRELLIS – موصى به عالمياً) + Blender Headless
```env
AVATAR_RECON_PROVIDER=trellis
AVATAR_RECON_TRELLIS_URL=https://<your-gpu-worker-host>:8080
AVATAR_RECON_API_KEY=<worker-shared-secret>
AVATAR_RECON_FALLBACK_TO_PARAMETRIC=false
AVATAR_RECON_MAX_JOBS_PER_HOUR=60
AVATAR_RIGGING_PROVIDER=blender
AVATAR_RIGGING_API_URL=https://<your-gpu-worker-host>:8080
AVATAR_RIGGING_API_KEY=<worker-shared-secret>
```

### الخيار 3: خادم GPU ذاتي (Tencent Hunyuan3D-2 – خارج EU/UK/KR فقط)
```env
AVATAR_RECON_PROVIDER=hunyuan3d
AVATAR_RECON_HUNYUAN_URL=https://<your-gpu-worker-host>:8080
AVATAR_RECON_API_KEY=<worker-shared-secret>
AVATAR_RECON_FALLBACK_TO_PARAMETRIC=false
AVATAR_RIGGING_PROVIDER=blender
AVATAR_RIGGING_API_URL=https://<your-gpu-worker-host>:8080
```
