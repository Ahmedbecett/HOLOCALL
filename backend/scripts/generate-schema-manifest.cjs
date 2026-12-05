/**
 * HOLOCALL — Automatic Prisma Schema Manifest Generator (zero dependencies).
 *
 * Parses backend/prisma/schema.prisma and emits
 * backend/src/common/prisma/schema-manifest.generated.ts so the runtime
 * SchemaSyncRunner and /ops/additive ALWAYS know every enum, table, column,
 * index, and foreign key defined in Prisma — with zero manual SQL lists to
 * keep in sync.
 *
 * Runs automatically as part of `npm run build` (and `npm run schema:manifest`).
 */
'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const SCHEMA_PATH = path.join(__dirname, '..', 'prisma', 'schema.prisma');
const OUT_PATH = path.join(
  __dirname,
  '..',
  'src',
  'common',
  'prisma',
  'schema-manifest.generated.ts',
);

const SCALAR_TYPES = new Set([
  'String',
  'Int',
  'BigInt',
  'Float',
  'Decimal',
  'Boolean',
  'DateTime',
  'Json',
  'Bytes',
]);

function stripComments(line) {
  let inQuotes = false;
  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (ch === '"' && line[i - 1] !== '\\') {
      inQuotes = !inQuotes;
    } else if (!inQuotes && ch === '/' && line[i + 1] === '/') {
      return line.slice(0, i);
    }
  }
  return line;
}

function parseBlockArgs(text, attrName) {
  const re = new RegExp(`${attrName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}\\(([^)]*)\\)`);
  const m = text.match(re);
  return m ? m[1].trim() : null;
}

function parseFieldList(argText) {
  const m = argText.match(/\[([^\]]+)\]/);
  if (!m) return [];
  return m[1]
    .split(',')
    .map((s) => s.trim().replace(/^["']|["']$/g, ''))
    .filter(Boolean);
}

function mapPgType(prismaType, rest, enumNames) {
  if (enumNames.has(prismaType)) {
    return `"${prismaType}"`;
  }
  if (prismaType === 'String') {
    if (/@db\.Uuid\b/.test(rest)) return 'UUID';
    const vc = rest.match(/@db\.VarChar\((\d+)\)/);
    if (vc) return `VARCHAR(${vc[1]})`;
    return 'TEXT';
  }
  switch (prismaType) {
    case 'Int':
      return 'INTEGER';
    case 'BigInt':
      return 'BIGINT';
    case 'Float':
      return 'DOUBLE PRECISION';
    case 'Decimal':
      return 'DECIMAL(65,30)';
    case 'Boolean':
      return 'BOOLEAN';
    case 'DateTime':
      return 'TIMESTAMP(3)';
    case 'Json':
      return 'JSONB';
    case 'Bytes':
      return 'BYTEA';
    default:
      throw new Error(`Unsupported Prisma scalar type: ${prismaType}`);
  }
}

function mapDefaultSql(prismaType, pgType, rest, enumNames) {
  const m = rest.match(/@default\(([^)]*(?:\([^)]*\))?[^)]*)\)/);
  if (!m) {
    if (/@updatedAt\b/.test(rest) && prismaType === 'DateTime') {
      return 'CURRENT_TIMESTAMP';
    }
    return null;
  }
  const raw = m[1].trim();
  if (raw === 'uuid()') return 'gen_random_uuid()';
  if (raw === 'now()') return 'CURRENT_TIMESTAMP';
  if (raw === 'true' || raw === 'false') return raw;
  if (/^-?\d+(\.\d+)?$/.test(raw)) return raw;
  if (raw.startsWith('"') && raw.endsWith('"')) {
    const unquoted = raw.slice(1, -1).replace(/'/g, "''");
    if (pgType === 'JSONB') return `'${unquoted}'::jsonb`;
    return `'${unquoted}'`;
  }
  if (enumNames.has(prismaType)) {
    return `'${raw}'::"${prismaType}"`;
  }
  return null;
}

function parseSchema(source) {
  const enums = {};
  const rawModels = [];

  const lines = source.split(/\r?\n/);
  let currentKind = null;
  let currentName = null;
  let currentBody = [];

  for (const rawLine of lines) {
    const line = stripComments(rawLine).trim();
    if (!line) continue;

    if (!currentKind) {
      const em = line.match(/^enum\s+(\w+)\s*\{$/);
      if (em) {
        currentKind = 'enum';
        currentName = em[1];
        currentBody = [];
        continue;
      }
      const mm = line.match(/^model\s+(\w+)\s*\{$/);
      if (mm) {
        currentKind = 'model';
        currentName = mm[1];
        currentBody = [];
        continue;
      }
      continue;
    }

    if (line === '}') {
      if (currentKind === 'enum') {
        enums[currentName] = currentBody
          .map((l) => l.split(/\s+/)[0])
          .filter((v) => v && !v.startsWith('@'));
      } else if (currentKind === 'model') {
        rawModels.push({ modelName: currentName, body: currentBody });
      }
      currentKind = null;
      currentName = null;
      currentBody = [];
      continue;
    }

    currentBody.push(line);
  }

  const enumNames = new Set(Object.keys(enums));
  const modelToTable = new Map();
  const modelFieldToCol = new Map();

  // Pass 1: discover table names and scalar field -> DB column mappings
  for (const m of rawModels) {
    let tableName = m.modelName;
    const fieldMap = new Map();
    for (const line of m.body) {
      const mapArg = parseBlockArgs(line, '@@map');
      if (mapArg) {
        tableName = mapArg.replace(/^["']|["']$/g, '');
        continue;
      }
      if (line.startsWith('@@')) continue;
      const fm = line.match(/^(\w+)\s+(\w+)(\[\]|\?)?(.*)$/);
      if (!fm) continue;
      const [, fieldName, fieldType, modifier, rest] = fm;
      if (modifier === '[]') continue;
      if (!SCALAR_TYPES.has(fieldType) && !enumNames.has(fieldType)) continue;
      const colMap = parseBlockArgs(rest, '@map');
      const colName = colMap ? colMap.replace(/^["']|["']$/g, '') : fieldName;
      fieldMap.set(fieldName, colName);
    }
    modelToTable.set(m.modelName, tableName);
    modelFieldToCol.set(m.modelName, fieldMap);
  }

  // Pass 2: build full table specs (columns, indexes, foreign keys)
  const tables = [];
  for (const m of rawModels) {
    const tableName = modelToTable.get(m.modelName);
    const fieldMap = modelFieldToCol.get(m.modelName);
    const columns = [];
    const indexes = [];
    const foreignKeys = [];
    const seenIndexNames = new Set();

    const addIndex = (idx) => {
      if (!seenIndexNames.has(idx.name)) {
        seenIndexNames.add(idx.name);
        indexes.push(idx);
      }
    };

    for (const line of m.body) {
      if (line.startsWith('@@unique')) {
        const arg = parseBlockArgs(line, '@@unique');
        const fields = parseFieldList(arg || '');
        const cols = fields.map((f) => fieldMap.get(f) || f);
        if (cols.length > 0) {
          addIndex({
            name: `${tableName}_${cols.join('_')}_key`,
            table: tableName,
            columns: cols,
            unique: true,
          });
        }
        continue;
      }
      if (line.startsWith('@@index')) {
        const arg = parseBlockArgs(line, '@@index');
        const fields = parseFieldList(arg || '');
        const cols = fields.map((f) => fieldMap.get(f) || f);
        if (cols.length > 0) {
          addIndex({
            name: `${tableName}_${cols.join('_')}_idx`,
            table: tableName,
            columns: cols,
            unique: false,
          });
        }
        continue;
      }
      if (line.startsWith('@@')) continue;

      const fm = line.match(/^(\w+)\s+(\w+)(\[\]|\?)?(.*)$/);
      if (!fm) continue;
      const [, fieldName, fieldType, modifier, rest] = fm;

      // Relation field -> extract FK if it declares fields: [...] and references: [...]
      if (!SCALAR_TYPES.has(fieldType) && !enumNames.has(fieldType)) {
        const relMatch = rest.match(/@relation\(([^)]+)\)/);
        if (relMatch) {
          const relArgs = relMatch[1];
          const fieldsM = relArgs.match(/fields:\s*\[([^\]]+)\]/);
          const refsM = relArgs.match(/references:\s*\[([^\]]+)\]/);
          if (fieldsM && refsM) {
            const localFields = fieldsM[1]
              .split(',')
              .map((s) => s.trim())
              .filter(Boolean);
            const refFields = refsM[1]
              .split(',')
              .map((s) => s.trim())
              .filter(Boolean);
            const localCols = localFields.map((f) => fieldMap.get(f) || f);
            const refTable = modelToTable.get(fieldType) || fieldType;
            const refFieldMap = modelFieldToCol.get(fieldType) || new Map();
            const refCols = refFields.map((f) => refFieldMap.get(f) || f);
            const onDeleteM = relArgs.match(/onDelete:\s*(\w+)/);
            const onDelete =
              onDeleteM && onDeleteM[1] === 'Cascade'
                ? 'CASCADE'
                : onDeleteM && onDeleteM[1] === 'SetNull'
                  ? 'SET NULL'
                  : 'RESTRICT';
            foreignKeys.push({
              name: `${tableName}_${localCols.join('_')}_fkey`,
              table: tableName,
              columns: localCols,
              refTable,
              refColumns: refCols,
              onDelete,
            });
          }
        }
        continue;
      }

      if (modifier === '[]') continue;

      const colName = fieldMap.get(fieldName) || fieldName;
      const pgType = mapPgType(fieldType, rest, enumNames);
      const nullable = modifier === '?';
      const defaultSql = mapDefaultSql(fieldType, pgType, rest, enumNames);
      const isPrimaryKey = /@id\b/.test(rest);
      const isUnique = /@unique\b/.test(rest);

      columns.push({
        name: colName,
        pgType,
        nullable,
        defaultSql,
        isPrimaryKey,
        isUnique,
      });

      if (isUnique) {
        addIndex({
          name: `${tableName}_${colName}_key`,
          table: tableName,
          columns: [colName],
          unique: true,
        });
      }
    }

    tables.push({
      name: tableName,
      columns,
      indexes,
      foreignKeys,
    });
  }

  return { enums, tables };
}

function main() {
  const source = fs.readFileSync(SCHEMA_PATH, 'utf8');
  const schemaHash = crypto.createHash('sha256').update(source).digest('hex').slice(0, 16);
  const { enums, tables } = parseSchema(source);

  const output = `/* eslint-disable */
// AUTO-GENERATED from backend/prisma/schema.prisma by scripts/generate-schema-manifest.cjs
// DO NOT EDIT MANUALLY — regenerated automatically on every \`npm run build\`.

export interface SchemaColumnSpec {
  name: string;
  pgType: string;
  nullable: boolean;
  defaultSql: string | null;
  isPrimaryKey: boolean;
  isUnique: boolean;
}

export interface SchemaIndexSpec {
  name: string;
  table: string;
  columns: string[];
  unique: boolean;
}

export interface SchemaForeignKeySpec {
  name: string;
  table: string;
  columns: string[];
  refTable: string;
  refColumns: string[];
  onDelete: string;
}

export interface SchemaTableSpec {
  name: string;
  columns: SchemaColumnSpec[];
  indexes: SchemaIndexSpec[];
  foreignKeys: SchemaForeignKeySpec[];
}

export const SCHEMA_HASH = ${JSON.stringify(schemaHash)};

export const SCHEMA_ENUMS: Record<string, string[]> = ${JSON.stringify(enums, null, 2)};

export const SCHEMA_TABLES: SchemaTableSpec[] = ${JSON.stringify(tables, null, 2)};
`;

  fs.mkdirSync(path.dirname(OUT_PATH), { recursive: true });
  fs.writeFileSync(OUT_PATH, output, 'utf8');
  const totalCols = tables.reduce((n, t) => n + t.columns.length, 0);
  console.log(
    `[schema-manifest] hash=${schemaHash} enums=${Object.keys(enums).length} tables=${tables.length} columns=${totalCols}`,
  );
}

if (require.main === module) {
  main();
}

module.exports = { parseSchema };
