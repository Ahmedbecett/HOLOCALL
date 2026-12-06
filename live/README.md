# HOLOCALL Live — تطبيق الويب العامل

النسخة التي تعمل فعليًا الآن: https://holocall-live.vercel.app

- Next 16 (App Router) + React 19، عربي RTL
- Argon2id + JWT (access/refresh) مع تجديد تلقائي
- مكالمات WebRTC حقيقية: الصوت/الفيديو ينتقل بين الجهازين مباشرة
- إشارة مزدوجة: WebSocket على `/ws` (سيرفر Node) أو `/api/signal` عبر Postgres
  (تعمل تلقائيًا على الاستضافات بلا حالة مثل Vercel)
- قاعدة بيانات PostgreSQL واحدة بنفس مخطط تطبيق أندرويد وخدمة Nest

## تشغيل

```bash
npm install
# متغيرات: DATABASE_URL, JWT_SECRET, JWT_REFRESH_SECRET  (اختياري: GEMINI_API_KEY, METERED_TURN_*)
NODE_ENV=production node server.js      # http://localhost:3010
```

## اختبار

```bash
BASE=http://127.0.0.1:3010 node scripts/e2e.mjs    # 58 تأكيدًا
```

## مخطط قاعدة البيانات

```bash
node scripts/ddl-from-prisma.mjs ../backend/prisma/schema.prisma > schema.sql
psql "$DATABASE_URL" -f schema.sql
psql "$DATABASE_URL" -f scripts/extras.sql
```

## حسابات تجريبية

`sara.demo@holocall.app` / `HolocallDemo2026`

انظر `../docs/LIVE_DEPLOY_AUDIT_AR.md` للفحص الكامل بالأدلة.
