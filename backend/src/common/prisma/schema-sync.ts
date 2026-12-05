import { Logger } from '@nestjs/common';
import {
  SCHEMA_ENUMS,
  SCHEMA_HASH,
  SCHEMA_TABLES,
  SchemaColumnSpec,
  SchemaTableSpec,
} from './schema-manifest.generated';

export interface SqlExecutor {
  $queryRawUnsafe<T = unknown>(query: string, ...values: unknown[]): Promise<T>;
  $executeRawUnsafe(query: string, ...values: unknown[]): Promise<number>;
}

export interface SchemaParityReport {
  ok: boolean;
  schemaHash: string;
  missingEnums: string[];
  missingEnumValues: string[];
  missingTables: string[];
  missingColumns: string[];
  checkedAt: string;
  error?: string;
}

export interface SchemaSyncResult {
  synced: boolean;
  schemaHash: string;
  version: string;
  appliedCount: number;
  skippedCount: number;
  errors: Array<{ stmt: string; error: string }>;
  parityBefore: SchemaParityReport;
  parityAfter: SchemaParityReport;
}

function quoteIdent(name: string): string {
  return `"${name.replace(/"/g, '""')}"`;
}

function safeDefaultForExistingTable(col: SchemaColumnSpec): string | null {
  if (col.defaultSql) return col.defaultSql;
  if (col.nullable) return null;
  const upper = col.pgType.toUpperCase();
  if (upper === 'TEXT' || upper.startsWith('VARCHAR')) return "''";
  if (upper === 'INTEGER' || upper === 'BIGINT' || upper === 'DOUBLE PRECISION') return '0';
  if (upper.startsWith('DECIMAL')) return '0';
  if (upper === 'BOOLEAN') return 'false';
  if (upper.startsWith('TIMESTAMP')) return 'CURRENT_TIMESTAMP';
  if (upper === 'JSONB') return "'{}'::jsonb";
  return null;
}

export function buildCreateTableSql(table: SchemaTableSpec): string {
  const parts: string[] = [];
  const pkCols: string[] = [];

  for (const col of table.columns) {
    let def = `${quoteIdent(col.name)} ${col.pgType}`;
    if (!col.nullable) def += ' NOT NULL';
    if (col.defaultSql) def += ` DEFAULT ${col.defaultSql}`;
    parts.push(`  ${def}`);
    if (col.isPrimaryKey) pkCols.push(quoteIdent(col.name));
  }

  if (pkCols.length > 0) {
    parts.push(
      `  CONSTRAINT ${quoteIdent(`${table.name}_pkey`)} PRIMARY KEY (${pkCols.join(', ')})`,
    );
  }

  return `CREATE TABLE IF NOT EXISTS ${quoteIdent(table.name)} (\n${parts.join(',\n')}\n)`;
}

export function buildAddColumnSql(tableName: string, col: SchemaColumnSpec): string {
  const fallbackDefault = safeDefaultForExistingTable(col);
  let def = `${quoteIdent(col.name)} ${col.pgType}`;
  if (!col.nullable && fallbackDefault) {
    def += ` NOT NULL DEFAULT ${fallbackDefault}`;
  } else if (col.defaultSql) {
    def += ` DEFAULT ${col.defaultSql}`;
  }
  // If a NOT NULL column has no safe default (e.g. a newly added required UUID
  // on an already-populated table), add it nullable so existing rows are never
  // broken and queries stop throwing P2022 immediately.
  return `ALTER TABLE ${quoteIdent(tableName)} ADD COLUMN IF NOT EXISTS ${def}`;
}

export function buildCreateIndexSql(
  tableName: string,
  indexName: string,
  columns: string[],
  unique: boolean,
): string {
  const uniqueKw = unique ? 'UNIQUE ' : '';
  const colList = columns.map(quoteIdent).join(', ');
  return `CREATE ${uniqueKw}INDEX IF NOT EXISTS ${quoteIdent(indexName)} ON ${quoteIdent(tableName)}(${colList})`;
}

export function buildAddForeignKeySql(
  tableName: string,
  fkName: string,
  columns: string[],
  refTable: string,
  refColumns: string[],
  onDelete: string,
): string {
  const localList = columns.map(quoteIdent).join(', ');
  const refList = refColumns.map(quoteIdent).join(', ');
  const safeName = fkName.replace(/'/g, "''");
  return (
    `DO $$ BEGIN ` +
    `IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = '${safeName}') THEN ` +
    `ALTER TABLE ${quoteIdent(tableName)} ADD CONSTRAINT ${quoteIdent(fkName)} ` +
    `FOREIGN KEY (${localList}) REFERENCES ${quoteIdent(refTable)}(${refList}) ` +
    `ON DELETE ${onDelete} ON UPDATE CASCADE; ` +
    `END IF; ` +
    `END $$`
  );
}

function isBenignAlreadyExistsError(error: unknown): boolean {
  const msg = String((error as { message?: string })?.message || error || '');
  return (
    /already exists/i.test(msg) ||
    /duplicate key value/i.test(msg) ||
    /\b42710\b/.test(msg) ||
    /\b42P07\b/.test(msg) ||
    /\b42701\b/.test(msg)
  );
}

/**
 * Automatic, strictly-additive, idempotent PostgreSQL schema synchronizer.
 *
 * Permanently eliminates Prisma P2021 / P2022 ("table/column does not exist")
 * HTTP 500 crashes after deployments by comparing the live `public` schema
 * against the build-time manifest generated from `prisma/schema.prisma` and
 * applying only missing enums, tables, columns, indexes, and foreign keys.
 */
export class SchemaSyncRunner {
  private readonly logger = new Logger(SchemaSyncRunner.name);
  private inFlight: Promise<SchemaSyncResult> | null = null;
  private lastParity: SchemaParityReport | null = null;
  private syncedForHash: string | null = null;

  constructor(private readonly db: SqlExecutor) {}

  get versionTag(): string {
    return `auto-sync-${SCHEMA_HASH}`;
  }

  getLastParity(): SchemaParityReport | null {
    return this.lastParity;
  }

  /**
   * Fast ground-truth inspection of `information_schema` and `pg_enum`.
   * Read-only, ~10ms on warm connections.
   */
  async checkParity(): Promise<SchemaParityReport> {
    const checkedAt = new Date().toISOString();
    try {
      const [colRows, enumRows] = await Promise.all([
        this.db.$queryRawUnsafe<Array<{ table_name: string; column_name: string }>>(
          `SELECT table_name, column_name
             FROM information_schema.columns
            WHERE table_schema = 'public'`,
        ),
        this.db.$queryRawUnsafe<Array<{ typname: string; enumlabel: string }>>(
          `SELECT t.typname, e.enumlabel
             FROM pg_type t
             JOIN pg_enum e ON t.oid = e.enumtypid
             JOIN pg_namespace n ON n.oid = t.typnamespace
            WHERE n.nspname = 'public'`,
        ),
      ]);

      const liveTables = new Map<string, Set<string>>();
      for (const row of colRows || []) {
        let cols = liveTables.get(row.table_name);
        if (!cols) {
          cols = new Set<string>();
          liveTables.set(row.table_name, cols);
        }
        cols.add(row.column_name);
      }

      const liveEnums = new Map<string, Set<string>>();
      for (const row of enumRows || []) {
        let vals = liveEnums.get(row.typname);
        if (!vals) {
          vals = new Set<string>();
          liveEnums.set(row.typname, vals);
        }
        vals.add(row.enumlabel);
      }

      const missingEnums: string[] = [];
      const missingEnumValues: string[] = [];
      for (const [enumName, values] of Object.entries(SCHEMA_ENUMS)) {
        const present = liveEnums.get(enumName);
        if (!present) {
          missingEnums.push(enumName);
        } else {
          for (const val of values) {
            if (!present.has(val)) {
              missingEnumValues.push(`${enumName}.${val}`);
            }
          }
        }
      }

      const missingTables: string[] = [];
      const missingColumns: string[] = [];
      for (const table of SCHEMA_TABLES) {
        const presentCols = liveTables.get(table.name);
        if (!presentCols) {
          missingTables.push(table.name);
        } else {
          for (const col of table.columns) {
            if (!presentCols.has(col.name)) {
              missingColumns.push(`${table.name}.${col.name}`);
            }
          }
        }
      }

      const ok =
        missingEnums.length === 0 &&
        missingEnumValues.length === 0 &&
        missingTables.length === 0 &&
        missingColumns.length === 0;

      const report: SchemaParityReport = {
        ok,
        schemaHash: SCHEMA_HASH,
        missingEnums,
        missingEnumValues,
        missingTables,
        missingColumns,
        checkedAt,
      };
      this.lastParity = report;
      if (ok) {
        this.syncedForHash = SCHEMA_HASH;
      }
      return report;
    } catch (error: unknown) {
      const report: SchemaParityReport = {
        ok: false,
        schemaHash: SCHEMA_HASH,
        missingEnums: [],
        missingEnumValues: [],
        missingTables: [],
        missingColumns: [],
        checkedAt,
        error: String((error as { message?: string })?.message || error).slice(0, 180),
      };
      this.lastParity = report;
      return report;
    }
  }

  /**
   * Ensures the live database has every enum, table, column, index, and FK in
   * `prisma/schema.prisma`. Single-flight per instance so concurrent requests
   * share one check. Pass `force = true` to bypass the in-memory cache (e.g.
   * after a P2022 error or from `/ops/additive`).
   */
  async ensureSynced(force = false): Promise<SchemaSyncResult> {
    if (!force && this.syncedForHash === SCHEMA_HASH && this.lastParity?.ok) {
      return {
        synced: true,
        schemaHash: SCHEMA_HASH,
        version: this.versionTag,
        appliedCount: 0,
        skippedCount: 0,
        errors: [],
        parityBefore: this.lastParity,
        parityAfter: this.lastParity,
      };
    }

    if (this.inFlight) {
      return this.inFlight;
    }

    this.inFlight = this.runSync(force).finally(() => {
      this.inFlight = null;
    });
    return this.inFlight;
  }

  private async runSync(force: boolean): Promise<SchemaSyncResult> {
    const parityBefore = await this.checkParity();

    if (parityBefore.error) {
      return {
        synced: false,
        schemaHash: SCHEMA_HASH,
        version: this.versionTag,
        appliedCount: 0,
        skippedCount: 0,
        errors: [{ stmt: 'checkParity', error: parityBefore.error }],
        parityBefore,
        parityAfter: parityBefore,
      };
    }

    // Even when tables/columns match, if `force` is true (e.g. /ops/additive),
    // still ensure indexes, foreign keys, and version marker are present.
    if (parityBefore.ok && !force) {
      this.syncedForHash = SCHEMA_HASH;
      return {
        synced: true,
        schemaHash: SCHEMA_HASH,
        version: this.versionTag,
        appliedCount: 0,
        skippedCount: 0,
        errors: [],
        parityBefore,
        parityAfter: parityBefore,
      };
    }

    const statements: string[] = [];

    // 1. Enums (create missing types; add missing values to existing types)
    const missingEnumSet = new Set(parityBefore.missingEnums);
    for (const [enumName, values] of Object.entries(SCHEMA_ENUMS)) {
      if (missingEnumSet.has(enumName)) {
        const quotedVals = values.map((v) => `'${v.replace(/'/g, "''")}'`).join(', ');
        statements.push(`CREATE TYPE ${quoteIdent(enumName)} AS ENUM (${quotedVals})`);
      }
    }
    for (const pair of parityBefore.missingEnumValues) {
      const [enumName, val] = pair.split('.');
      if (enumName && val) {
        statements.push(
          `ALTER TYPE ${quoteIdent(enumName)} ADD VALUE IF NOT EXISTS '${val.replace(/'/g, "''")}'`,
        );
      }
    }

    // 2. Tables & missing columns
    const missingTableSet = new Set(parityBefore.missingTables);
    const missingColSet = new Set(parityBefore.missingColumns);

    for (const table of SCHEMA_TABLES) {
      if (missingTableSet.has(table.name)) {
        statements.push(buildCreateTableSql(table));
      } else {
        for (const col of table.columns) {
          if (missingColSet.has(`${table.name}.${col.name}`)) {
            statements.push(buildAddColumnSql(table.name, col));
          }
        }
      }
    }

    // 3. Indexes (for newly created tables, tables that got new columns, or forced sync)
    const touchedTables = new Set<string>(missingTableSet);
    for (const colKey of missingColSet) {
      const [tbl] = colKey.split('.');
      if (tbl) touchedTables.add(tbl);
    }
    for (const table of SCHEMA_TABLES) {
      if (!force && !touchedTables.has(table.name)) continue;
      for (const idx of table.indexes) {
        statements.push(buildCreateIndexSql(idx.table, idx.name, idx.columns, idx.unique));
      }
    }

    // 4. Foreign keys (for newly created tables, tables that got new columns, or forced sync)
    for (const table of SCHEMA_TABLES) {
      if (!force && !touchedTables.has(table.name)) continue;
      for (const fk of table.foreignKeys) {
        statements.push(
          buildAddForeignKeySql(
            fk.table,
            fk.name,
            fk.columns,
            fk.refTable,
            fk.refColumns,
            fk.onDelete,
          ),
        );
      }
    }

    let appliedCount = 0;
    let skippedCount = 0;
    const errors: Array<{ stmt: string; error: string }> = [];

    if (statements.length > 0) {
      this.logger.warn(
        `Schema drift detected (missing tables=[${parityBefore.missingTables.join(',')}] columns=[${parityBefore.missingColumns.join(',')}] enums=[${parityBefore.missingEnums.join(',')}] enumValues=[${parityBefore.missingEnumValues.join(',')}]) — applying ${statements.length} additive DDL statements`,
      );
    }

    for (const stmt of statements) {
      try {
        await this.db.$executeRawUnsafe(stmt);
        appliedCount += 1;
      } catch (e: unknown) {
        if (isBenignAlreadyExistsError(e)) {
          skippedCount += 1;
          continue;
        }
        const msg = String((e as { message?: string })?.message || e).slice(0, 220);
        this.logger.error(`Additive DDL failed: ${stmt.slice(0, 100)} -> ${msg}`);
        errors.push({ stmt: stmt.slice(0, 120), error: msg });
      }
    }

    const parityAfter = await this.checkParity();

    if (parityAfter.ok) {
      this.syncedForHash = SCHEMA_HASH;
      await this.db
        .$executeRawUnsafe(
          'CREATE TABLE IF NOT EXISTS "_holocall_schema_version" ("version" TEXT NOT NULL, "appliedAt" TIMESTAMPTZ NOT NULL DEFAULT now())',
        )
        .catch(() => undefined);
      await this.db
        .$executeRawUnsafe(
          `INSERT INTO "_holocall_schema_version" ("version")
           SELECT $1 WHERE NOT EXISTS (SELECT 1 FROM "_holocall_schema_version" WHERE "version" = $1)`,
          this.versionTag,
        )
        .catch(() => undefined);
      if (appliedCount > 0) {
        this.logger.log(
          `Schema self-heal complete (${this.versionTag}): applied=${appliedCount}, skipped=${skippedCount}`,
        );
      }
    }

    return {
      synced: parityAfter.ok,
      schemaHash: SCHEMA_HASH,
      version: this.versionTag,
      appliedCount,
      skippedCount,
      errors,
      parityBefore,
      parityAfter,
    };
  }
}
