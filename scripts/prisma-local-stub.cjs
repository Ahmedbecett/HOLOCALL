/**
 * Local dev-sandbox helper (NOT committed logic for production):
 * Parses prisma/schema.prisma and emits a typed stub of the generated
 * Prisma Client into node_modules/.prisma/client so `tsc` can type-check
 * the codebase in sandboxes where binaries.prisma.sh is unreachable.
 * In CI / Docker / Render, `prisma generate` runs with full network and
 * replaces this stub with the real client.
 */
const fs = require('fs');
const path = require('path');

const schemaPath = path.join(__dirname, '..', 'backend', 'prisma', 'schema.prisma');
const outDir = path.join(__dirname, '..', 'backend', 'node_modules', '.prisma', 'client');
fs.mkdirSync(outDir, { recursive: true });

const schema = fs.readFileSync(schemaPath, 'utf8');

// --- parse enums ---
const enums = {};
for (const m of schema.matchAll(/enum\s+(\w+)\s*\{([^}]*)\}/g)) {
  enums[m[1]] = m[2].split('\n').map((l) => l.trim().split(/\s+/)[0]).filter(Boolean);
}

// --- parse models ---
const models = {};
for (const m of schema.matchAll(/model\s+(\w+)\s*\{([^}]*)\}/g)) {
  const name = m[1];
  const fields = [];
  for (const line of m[2].split('\n')) {
    const t = line.trim();
    if (!t || t.startsWith('//') || t.startsWith('@@')) continue;
    const fm = t.match(/^(\w+)\s+(\??)([\w\[\]]+)(.*)$/);
    if (!fm) continue;
    let [, fname, , ftype] = fm;
    const optional = /^\?/.test(ftype) ? true : /(^|\s)(String|Profile|Avatar|User|Call)\?/.test(t);
    fields.push({ name: fname, type: ftype, optional });
  }
  models[name] = fields;
}

const scalar = (t) => {
  if (t.endsWith('[]')) return `${scalar(t.slice(0, -2))}[]`;
  if (t.endsWith('?')) return `${scalar(t.slice(0, -1))} | null`;
  switch (t) {
    case 'String': return 'string';
    case 'Boolean': return 'boolean';
    case 'Int': case 'Float': return 'number';
    case 'DateTime': return 'Date';
    case 'Json': return 'Prisma.JsonValue';
    default:
      if (enums[t]) return t;
      return `any`; // relation objects — typed loosely
  }
};

let dts = `/* AUTO-GENERATED LOCAL STUB — replaced by real prisma generate in CI/production */\n`;
dts += `export namespace Prisma {\n  export type JsonValue = any;\n  export type InputJsonValue = any;\n  export type SortOrder = 'asc' | 'desc';\n  export const JsonNull: unique symbol;\n  export const DbNull: unique symbol;\n  export const QueryMode: { default: 'default'; insensitive: 'insensitive' };\n  export type QueryMode = 'default' | 'insensitive';\n${Object.keys(models)
  .map(
    (m) =>
      `  export type ${m}WhereInput = any;\n  export type ${m}WhereUniqueInput = any;\n  export type ${m}OrderByWithRelationInput = any;`,
  )
  .join('\n')}\n}\n`;

for (const [ename, values] of Object.entries(enums)) {
  dts += `export const ${ename}: {\n${values.map((v) => `  ${v}: '${v}',`).join('\n')}\n};\n`;
  dts += `export type ${ename} = ${values.map((v) => `'${v}'`).join(' | ')};\n`;
}

for (const [mname, fields] of Object.entries(models)) {
  dts += `export interface ${mname} {\n`;
  for (const f of fields) dts += `  ${f.name}: ${scalar(f.type)};\n`;
  dts += `  [key: string]: any;\n}\n`;
}

const methods = [
  ['findUnique', 'Promise<T | null>'],
  ['findUniqueOrThrow', 'Promise<T>'],
  ['findFirst', 'Promise<T | null>'],
  ['findFirstOrThrow', 'Promise<T>'],
  ['findMany', 'Promise<T[]>'],
  ['create', 'Promise<T>'],
  ['createMany', 'Promise<{ count: number }>'],
  ['update', 'Promise<T>'],
  ['updateMany', 'Promise<{ count: number }>'],
  ['upsert', 'Promise<T>'],
  ['delete', 'Promise<T>'],
  ['deleteMany', 'Promise<{ count: number }>'],
  ['count', 'Promise<number>'],
  ['aggregate', 'Promise<any>'],
  ['groupBy', 'Promise<any[]>'],
  ['queryRaw', 'Promise<any>'],
  ['executeRaw', 'Promise<number>'],
];

for (const mname of Object.keys(models)) {
  dts += `export interface ${mname}Delegate {\n${methods
    .map(([m, r]) => `  ${m}(args?: any): ${r.replace('T', mname)};`)
    .join('\n')}\n}\n`;
}

dts += `export class PrismaClient {
  constructor(options?: any);
  $connect(): Promise<void>;
  $disconnect(): Promise<void>;
  $queryRaw(query: TemplateStringsArray | string, ...values: any[]): Promise<any>;
  $queryRawUnsafe(query: string, ...values: any[]): Promise<any>;
  $executeRaw(query: TemplateStringsArray | string, ...values: any[]): Promise<number>;
  $executeRawUnsafe(query: string, ...values: any[]): Promise<number>;
  $transaction<T>(fn: (client: PrismaClient) => Promise<T>, options?: any): Promise<T>;
  $on(event: string, callback: (...args: any[]) => void): void;
${Object.keys(models)
  .map((m) => {
    const lc = m.charAt(0).toLowerCase() + m.slice(1);
    return `  get ${lc}(): ${m}Delegate;`;
  })
  .join('\n')}
}
export default PrismaClient;
`;

for (const [fname, content] of [
  ['index.d.ts', dts],
  ['default.d.ts', `export * from './index';\nexport { default } from './index';\n`],
  [
    'index.js',
    `'use strict';\n/* Local stub — real generated client replaces this in CI/production. */\nfunction delegateStub(name) {\n  const handler = { get: () => async () => { throw new Error('Local Prisma stub: ' + name + ' is not connected to a database (sandbox build only)'); } };\n  return new Proxy({}, handler);\n}\nclass PrismaClient {\n  constructor() {\n    return new Proxy(this, { get: (target, prop) => target[prop] || delegateStub(String(prop)) });\n  }\n}\nmodule.exports = PrismaClient;\nmodule.exports.default = PrismaClient;\nObject.assign(module.exports, { Prisma: { JsonValue: null, ModelName: {} }, PrismaClient });\n`,
  ],
  ['default.js', `module.exports = require('./index');\n`],
]) {
  fs.writeFileSync(path.join(outDir, fname), content);
}

console.log(`Prisma stub written: ${Object.keys(models).length} models, ${Object.keys(enums).length} enums -> ${outDir}`);
