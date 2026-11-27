# 📥 HOLOCALL - دليل التحميل والتجربة على هاتفين

## 🎯 الهدف
تجربة الاتصال بين هاتفين باستخدام HOLOCALL.

---

## 📋 المتطلبات

### للبناء (مرة واحدة فقط):
- **Android Studio** (Hedgehog أو أحدث): https://developer.android.com/studio
- **JDK 17**
- **Node.js 18+** (للـ Backend)
- **PostgreSQL 15+** (قاعدة البيانات)
- **Redis 7+** (Cache)

### للتجربة على الهاتفين:
- هاتفين Android (Android 8.0+)
- اتصال إنترنت

---

## 🚀 خطوات البناء والتثبيت

### الخطوة 1: تحميل المشروع
```bash
git clone https://github.com/Ahmedbecett/HOLOCALL.git
cd HOLOCALL
```

### الخطوة 2: تشغيل Backend

```bash
# 1. تشغيل PostgreSQL و Redis (باستخدام Docker)
cd backend
docker-compose up -d

# 2. تثبيت التبعيات
npm install

# 3. نسخ ملف الإعدادات
cp .env.example .env
# (عدل .env حسب إعداداتك)

# 4. إنشاء قاعدة البيانات
npx prisma migrate dev

# 5. إضافة بيانات تجريبية
npm run prisma:seed

# 6. تشغيل الخادم
npm run start:dev
```

الخادم سيعمل على: `http://localhost:3000`
واجهة API docs: `http://localhost:3000/api/docs`

### الخطوة 3: بناء APK

```bash
cd ../android

# بناء نسخة Debug
./gradlew assembleDebug

# الـ APK سيكون في:
# app/build/outputs/apk/debug/app-debug.apk
```

### الخطوة 4: تثبيت على هاتفين

**الطريقة 1: عبر USB**
```bash
# فعّل USB Debugging على الهاتفين
adb devices  # تأكد من اكتشاف الأجهزة
adb -s <device1> install app/build/outputs/apk/debug/app-debug.apk
adb -s <device2> install app/build/outputs/apk/debug/app-debug.apk
```

**الطريقة 2: نقل ملف APK مباشرة**
1. انقل ملف `app-debug.apk` إلى الهاتفين (عبر USB أو مشاركة ملف)
2. على كل هاتف: Settings → Security → Allow unknown sources
3. افتح ملف APK وثبّته

### الخطوة 5: التجربة!

1. **افتح HOLOCALL** على الهاتف الأول
2. **أنشئ حساب** (مثلاً: ahmed / ahmed@test.com / Test1234!)
3. **افتح HOLOCALL** على الهاتف الثاني
4. **أنشئ حساب آخر** (مثلاً: sara / sara@test.com / Test1234!)
5. على الهاتف الأول: **ابحث عن sara** وأرسل طلب صداقة
6. على الهاتف الثاني: **اقبل طلب الصداقة**
7. على الهاتف الأول: **اضغط على أيقونة الاتصال** بجانب اسم sara
8. 🎉 **ستظهر شاشة الاتصال الواردة على الهاتف الثاني!**

---

## 🖥️ النسخ التجريبية على الويب

### Admin Dashboard
```
http://localhost:3001
```
لوحة إدارة لعرض إحصائيات المستخدمين والمكالمات.

### Web Demo (معاينة تفاعلية)
```
http://localhost:3002
```
معاينة تفاعلية لشاشات التطبيق في المتصفح.

---

## 🐛 حل المشاكل

### "Cannot connect to server"
- تأكد أن Backend يعمل على المنفذ 3000
- في نسخة Debug، الـ API URL هو `http://10.0.2.2:3000/api/v1/`

### "App crashes on launch"
- تأكد أن Android SDK 34 مثبت
- تحقق من `adb logcat` لمعرفة الخطأ

### "Build failed"
```bash
# نظّف المشروع وأعد البناء
cd android
./gradlew clean
./gradlew assembleDebug
```

---

## 📊 بنية المشروع

```
HOLOCALL/
├── android/          # تطبيق Android (Kotlin + Compose)
├── backend/          # الخادم الخلفي (Node.js + NestJS)
├── unity-avatar/     # محرك الشخصيات 3D (Unity)
├── admin-dashboard/  # لوحة الإدارة (Next.js)
└── web-demo/         # نسخة ويب تجريبية
```

---

## 🔑 حسابات تجريبية

| المستخدم | البريد | كلمة المرور |
|---------|--------|------------|
| Admin | admin@holocall.app | Admin123! |
| Ahmed | ahmed@test.com | Test1234! |
| Sara | sara@test.com | Test1234! |

---

## 📞 كيف يعمل الاتصال؟

```
هاتف A                          Backend Server                    هاتف B
  |                                   |                              |
  |-- POST /api/v1/calls -----------> |                              |
  |                                   |-- FCM Push Notification ---->|
  |                                   |         (Incoming Call)      |
  |                                   |                              |
  |<--- WebSocket Signaling --------->|<--- WebSocket Signaling -----|
  |                                   |                              |
  |<========= WebRTC P2P ===========>|                              |
  |    (Audio + Video + Avatar Data)  |                              |
```

1. هاتف A يرسل طلب اتصال للـ Backend
2. Backend يرسل إشعار FCM لهاتف B
3. هاتف B يظهر شاشة Incoming Call
4. عند القبول، يبدأ WebRTC Signaling
5. الاتصال المباشر P2P يبدأ مع عرض الشخصية 3D

---

*HOLOCALL v1.0 — See the person. Feel the presence.*
