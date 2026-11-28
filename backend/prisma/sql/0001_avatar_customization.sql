-- HOLOCALL — additive migration: avatar customization (clothing / appearance / pose / background)
--
-- This is an ADDITIVE, idempotent, zero-downtime change (Postgres 11+):
-- adding one JSONB column with a default. Existing rows keep their data.
--
-- HOW TO APPLY (choose ONE):
--   A) Plain SQL against Neon (safest, no migration tooling):
--      psql "$DATABASE_URL" -f prisma/sql/0001_avatar_customization.sql
--   B) Prisma tooling: create the matching migration file
--      (prisma/migrations/0001_avatar_customization/migration.sql with the
--      same statement) and run `npx prisma migrate deploy` after baselining
--      per backend/RENDER_DEPLOY.md ("Database safety gate").
--
-- IMPORTANT: apply this BEFORE deploying backend code that reads
-- Avatar.customization (the generated Prisma Client includes the column).
ALTER TABLE "avatars"
  ADD COLUMN IF NOT EXISTS "customization" JSONB NOT NULL DEFAULT '{}'::jsonb;
