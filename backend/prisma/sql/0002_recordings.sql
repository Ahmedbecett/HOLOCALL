-- HOLOCALL — additive migration: recordings for holographic replay
-- Additive, idempotent: creates enum + table + indices, no data loss.
-- Requires: Postgres 11+, run before deploy with new code.

DO $$ BEGIN
  CREATE TYPE "RecordingStatus" AS ENUM ('RECORDING','SAVED','ARCHIVED','FAILED');
EXCEPTION WHEN duplicate_object THEN null;
END $$;

CREATE TABLE IF NOT EXISTS "recordings" (
  "id" UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  "call_id" UUID NOT NULL REFERENCES "calls"("id") ON DELETE CASCADE,
  "user_id" UUID NOT NULL REFERENCES "users"("id") ON DELETE CASCADE,
  "title" TEXT,
  "status" "RecordingStatus" NOT NULL DEFAULT 'RECORDING',
  "s3_key" TEXT,
  "duration_sec" INTEGER,
  "started_at" TIMESTAMPTZ NOT NULL DEFAULT now(),
  "ended_at" TIMESTAMPTZ,
  "created_at" TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS "recordings_user_id_idx" ON "recordings"("user_id");
CREATE INDEX IF NOT EXISTS "recordings_call_id_idx" ON "recordings"("call_id");
