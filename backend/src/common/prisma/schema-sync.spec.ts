import * as fs from 'fs';
import * as path from 'path';
import * as crypto from 'crypto';
import { SCHEMA_ENUMS, SCHEMA_HASH, SCHEMA_TABLES } from './schema-manifest.generated';
import { SchemaSyncRunner, SqlExecutor } from './schema-sync';

describe('SchemaSyncRunner', () => {
  it('manifest hash matches prisma/schema.prisma and includes recent models/columns', () => {
    const schemaPath = path.join(__dirname, '..', '..', '..', 'prisma', 'schema.prisma');
    const source = fs.readFileSync(schemaPath, 'utf8');
    const expectedHash = crypto.createHash('sha256').update(source).digest('hex').slice(0, 16);
    expect(SCHEMA_HASH).toBe(expectedHash);

    const users = SCHEMA_TABLES.find((t) => t.name === 'users');
    expect(users).toBeDefined();
    expect(users?.columns.some((c) => c.name === 'phone')).toBe(true);
    expect(users?.columns.some((c) => c.name === 'last_seen_at')).toBe(true);

    const avatars = SCHEMA_TABLES.find((t) => t.name === 'avatars');
    expect(avatars?.columns.some((c) => c.name === 'customization')).toBe(true);

    expect(SCHEMA_TABLES.some((t) => t.name === 'phone_otps')).toBe(true);
    expect(SCHEMA_TABLES.some((t) => t.name === 'member_nicknames')).toBe(true);
    expect(SCHEMA_ENUMS.MessageType).toContain('LOCATION');
  });

  it('performs zero DDL writes when database already matches schema', async () => {
    const colRows = SCHEMA_TABLES.flatMap((t) =>
      t.columns.map((c) => ({ table_name: t.name, column_name: c.name })),
    );
    const enumRows = Object.entries(SCHEMA_ENUMS).flatMap(([typname, vals]) =>
      vals.map((enumlabel) => ({ typname, enumlabel })),
    );

    const executed: string[] = [];
    const db: SqlExecutor = {
      $queryRawUnsafe: jest.fn(async (sql: string) => {
        if (sql.includes('information_schema.columns')) return colRows as any;
        if (sql.includes('pg_enum')) return enumRows as any;
        return [] as any;
      }),
      $executeRawUnsafe: jest.fn(async (sql: string) => {
        executed.push(sql);
        return 0;
      }),
    };

    const runner = new SchemaSyncRunner(db);
    const res = await runner.ensureSynced(false);

    expect(res.synced).toBe(true);
    expect(res.appliedCount).toBe(0);
    expect(executed).toHaveLength(0);
  });

  it('heals missing columns (users.phone, avatars.customization), missing tables (phone_otps, member_nicknames), and missing enum values without destructive SQL', async () => {
    const liveCols = new Set<string>(
      SCHEMA_TABLES.flatMap((t) => t.columns.map((c) => `${t.name}.${c.name}`)),
    );
    // Simulate the exact live drift that caused HTTP 500 on login
    liveCols.delete('users.phone');
    liveCols.delete('avatars.customization');
    for (const key of Array.from(liveCols)) {
      if (key.startsWith('phone_otps.') || key.startsWith('member_nicknames.')) {
        liveCols.delete(key);
      }
    }

    const liveEnums = new Set<string>(
      Object.entries(SCHEMA_ENUMS).flatMap(([t, vals]) => vals.map((v) => `${t}.${v}`)),
    );
    liveEnums.delete('MessageType.LOCATION');

    const executed: string[] = [];
    const db: SqlExecutor = {
      $queryRawUnsafe: jest.fn(async (sql: string) => {
        if (sql.includes('information_schema.columns')) {
          return Array.from(liveCols).map((k) => {
            const [table_name, column_name] = k.split('.');
            return { table_name, column_name };
          }) as any;
        }
        if (sql.includes('pg_enum')) {
          return Array.from(liveEnums).map((k) => {
            const [typname, enumlabel] = k.split('.');
            return { typname, enumlabel };
          }) as any;
        }
        return [] as any;
      }),
      $executeRawUnsafe: jest.fn(async (sql: string) => {
        executed.push(sql);
        // Simulate Postgres applying the additive DDL
        const addCol = sql.match(/ALTER TABLE "([^"]+)" ADD COLUMN IF NOT EXISTS "([^"]+)"/);
        if (addCol) liveCols.add(`${addCol[1]}.${addCol[2]}`);

        const createTbl = sql.match(/CREATE TABLE IF NOT EXISTS "([^"]+)"/);
        if (createTbl) {
          const spec = SCHEMA_TABLES.find((t) => t.name === createTbl[1]);
          spec?.columns.forEach((c) => liveCols.add(`${spec.name}.${c.name}`));
        }

        const addEnumVal = sql.match(/ALTER TYPE "([^"]+)" ADD VALUE IF NOT EXISTS '([^']+)'/);
        if (addEnumVal) liveEnums.add(`${addEnumVal[1]}.${addEnumVal[2]}`);

        return 0;
      }),
    };

    const runner = new SchemaSyncRunner(db);
    const res = await runner.ensureSynced(false);

    expect(res.parityBefore.ok).toBe(false);
    expect(res.parityBefore.missingColumns).toEqual(
      expect.arrayContaining(['users.phone', 'avatars.customization']),
    );
    expect(res.parityBefore.missingTables).toEqual(
      expect.arrayContaining(['phone_otps', 'member_nicknames']),
    );
    expect(res.parityBefore.missingEnumValues).toContain('MessageType.LOCATION');

    expect(res.synced).toBe(true);
    expect(res.parityAfter.ok).toBe(true);
    expect(res.errors).toHaveLength(0);

    // Guarantee strictly additive DDL (never DROP / DELETE / TRUNCATE)
    for (const stmt of executed) {
      expect(stmt).not.toMatch(/\b(DROP|TRUNCATE|DELETE\s+FROM)\b/i);
    }
    expect(executed.some((s) => s.includes('ADD COLUMN IF NOT EXISTS "phone" TEXT'))).toBe(true);
    expect(
      executed.some((s) =>
        s.includes('ADD COLUMN IF NOT EXISTS "customization" JSONB NOT NULL DEFAULT \'{}\'::jsonb'),
      ),
    ).toBe(true);
    expect(executed.some((s) => s.includes('CREATE TABLE IF NOT EXISTS "phone_otps"'))).toBe(true);
    expect(executed.some((s) => s.includes('CREATE TABLE IF NOT EXISTS "member_nicknames"'))).toBe(
      true,
    );
  });
});
