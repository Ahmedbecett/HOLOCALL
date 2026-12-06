-- Additional tables/columns used by HOLOCALL Live beyond the Prisma models.
-- Kept separate and idempotent so it can be applied to any HOLOCALL database.

CREATE TABLE IF NOT EXISTS device_info (
  user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  manufacturer varchar(40),
  model varchar(60),
  battery int,
  network varchar(20),
  consent boolean NOT NULL DEFAULT false,
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS live_presence (
  user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  conversation_id uuid,
  speaking boolean NOT NULL DEFAULT false,
  mood varchar(20),
  updated_at timestamptz NOT NULL DEFAULT now()
);
