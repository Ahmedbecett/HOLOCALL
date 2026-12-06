#!/usr/bin/env node
/**
 * Emit plain PostgreSQL DDL from prisma/schema.prisma.
 *
 * Why: Prisma's engine binaries are not reachable in every sandbox/CI, but the
 * live app only needs the tables. This produces the same structure Prisma
 * Migrate would (enums, tables, PKs, uniques, indexes) so `npm run db:init`
 * can bootstrap a fresh Postgres — Supabase, Neon or local — for HOLOCALL.
 *
 * Usage: node scripts/ddl-from-prisma.mjs ../../../backend/prisma/schema.prisma > schema.sql
 */
import fs from 'node:fs';

const file = process.argv[2] || new URL('../../../backend/prisma/schema.prisma', import.meta.url).pathname;
const src = fs.readFileSync(file, 'utf8');

// Line-based block parsing: `@default("{}")` inside a JSON field would confuse
// a naive brace regex, so blocks end only on a line that is exactly "}".
const enumBlocks = [];
const modelBlocks = [];
let current = null;
for (const rawLine of src.split('\n')) {
  const line = rawLine.trim();
  const enumStart = /^enum\s+(\w+)\s*\{/.exec(line);
  const modelStart = /^model\s+(\w+)\s*\{/.exec(line);
  if (enumStart) {
    current = { kind: 'enum', name: enumStart[1], lines: [] };
    continue;
  }
  if (modelStart) {
    current = { kind: 'model', name: modelStart[1], lines: [] };
    continue;
  }
  if (line === '}') {
    if (current?.kind === 'enum')
      enumBlocks.push({ name: current.name, values: current.lines.map((l) => l.split(/\s+/)[0]).filter((v) => v && !v.startsWith('@') && !v.startsWith('//')) });
    if (current?.kind === 'model')
      modelBlocks.push({ name: current.name, lines: current.lines.filter((l) => l && !l.startsWith('//')) });
    current = null;
    continue;
  }
  if (current) current.lines.push(line);
}
const snake = (s) => s.replace(/([a-z0-9])([A-Z])/g, '$1_$2').toLowerCase();
const q = (s) => `"${s}"`;

const scalars = new Set(['String', 'Int', 'Float', 'Boolean', 'DateTime', 'Json', 'BigInt', 'Decimal']);
const enumNames = new Set(enumBlocks.map((e) => e.name));

function columnType(field) {
  const { type, attrs } = field;
  const native = /@db\.(\w+)(?:\(([^)]*)\))?/.exec(attrs);
  if (type === 'String') {
    if (native) {
      const [, kind, args] = native;
      if (kind === 'Uuid') return 'uuid';
      if (kind === 'VarChar' || kind === 'Char') return `varchar(${args || 255})`;
      if (kind === 'Text') return 'text';
    }
    return 'text';
  }
  if (type === 'Int') return 'integer';
  if (type === 'BigInt') return 'bigint';
  if (type === 'Float') return 'double precision';
  if (type === 'Decimal') return 'numeric';
  if (type === 'Boolean') return 'boolean';
  if (type === 'DateTime') return 'timestamptz';
  if (type === 'Json') return 'jsonb';
  if (enumNames.has(type)) return q(type);
  return 'text';
}

function columnDefault(field) {
  const m = /@default\(\s*(uuid\(\)|cuid\(\)|autoincrement\(\)|now\(\)|[^)]+?)\s*\)/.exec(field.attrs);
  if (!m) return '';
  const raw = m[1].trim();
  if (raw === 'now()') return ' DEFAULT now()';
  if (raw === 'uuid()' || raw === 'cuid()') return ' DEFAULT gen_random_uuid()';
  if (raw === 'autoincrement()') return '';
  if (raw === 'true' || raw === 'false') return ` DEFAULT ${raw}`;
  if (/^-?\d+(\.\d+)?$/.test(raw)) return ` DEFAULT ${raw}`;
  if (enumNames.has(field.type)) return ` DEFAULT '${raw.replace(/"/g, '')}'`;
  if (field.type === 'Json') return ` DEFAULT '{}'::jsonb`;
  return ` DEFAULT '${raw.replace(/^"|"$/g, '')}'`;
}

const out = [];
out.push('-- Generated from prisma/schema.prisma — HOLOCALL structural DDL');
out.push('CREATE EXTENSION IF NOT EXISTS pgcrypto;');
out.push('');

for (const e of enumBlocks) {
  out.push(`DO $$ BEGIN
  CREATE TYPE ${q(e.name)} AS ENUM (${e.values.map((v) => `'${v}'`).join(', ')});
EXCEPTION WHEN duplicate_object THEN NULL; END $$;`);
}
out.push('');

for (const model of modelBlocks) {
  const tableMap = /@@map\("(\w+)"\)/.exec(model.lines.join('\n'));
  const tableName = tableMap ? tableMap[1] : snake(model.name);
  const cols = [];
  const uniques = [];
  const indexes = [];

  for (const line of model.lines) {
    if (line.startsWith('@@')) {
      const index = /^@@index\(\[([^\]]+)\](?:\s*,?\s*type:\s*(\w+))?\)/.exec(line);
      if (index) {
        indexes.push(
          `CREATE INDEX IF NOT EXISTS ${q(`${tableName}_${index[1].replace(/[\[\]\s"]/g, '').replace(/,/g, '_')}_idx`)} ON ${q(tableName)} (${index[1]
            .split(',')
            .map((c) => {
              return snake(c.trim());
            })
            .join(', ')});`,
        );
      }
      const unique = /^@@unique\(\[([^\]]+)\]\)/.exec(line);
      if (unique) {
        uniques.push(
          `ALTER TABLE ${q(tableName)} ADD CONSTRAINT ${q(`${tableName}_${unique[1].replace(/[\[\]\s"]/g, '').replace(/,/g, '_')}_key`)} UNIQUE (${unique[1]
            .split(',')
            .map((c) => q(snake(c.trim())))
            .join(', ')});`,
        );
      }
      continue;
    }
    const m = /^(\w+)\s+(\w+)(\[\])?(\?)?/.exec(line);
    if (!m) continue;
    const [, name, type, list, optional] = m;
    if (list) continue; // relation arrays
    if (!scalars.has(type) && !enumNames.has(type)) continue; // relation fields
    const attrs = line.slice(m[0].length);
    const colName = /@map\("([^"]+)"\)/.exec(attrs)?.[1] || snake(name);
    let def = `${q(colName)} ${columnType({ type, attrs })}`;
    // Prisma's @updatedAt is applied by the client; in plain SQL give the column
    // a default so inserts that only set business fields still succeed.
    if (/@updatedAt\b/.test(attrs)) def += ' NOT NULL DEFAULT now()';
    else if (!optional) def += ' NOT NULL';
    def += columnDefault({ type, attrs });
    if (/@id\b/.test(attrs)) def += ' PRIMARY KEY';
    if (/@unique\b/.test(attrs) && !/@id\b/.test(attrs)) def += ' UNIQUE';
    cols.push(def);
  }

  out.push(`CREATE TABLE IF NOT EXISTS ${q(tableName)} (\n  ${cols.join(',\n  ')}\n);`);
  for (const u of uniques) {
    const constraint = /ADD CONSTRAINT "([^"]+)"/.exec(u)?.[1];
    out.push(`DO $$ BEGIN\n  ${u.replace(/;?$/, ';')}\nEXCEPTION WHEN duplicate_table THEN NULL; WHEN duplicate_object THEN NULL; END $$;`);
    void constraint;
  }
  out.push(...indexes);
  out.push('');
}

process.stdout.write(out.join('\n') + '\n');
