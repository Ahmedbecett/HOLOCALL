const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const ts = require('typescript');
const fs = require('node:fs');

test('native req/res, shared bootstrap, warm reuse and failure retry', async () => {
  let creates = 0;
  let fail = true;
  const noop = class { log() {} error() {} use() {} };
  const app = new Proxy({}, { get: (_, key) => {
    if (key === 'then') return undefined;
    if (key === 'get') return () => ({ get: (_, fallback) => fallback });
    if (key === 'init') return async () => { await new Promise(r => setTimeout(r, 10)); if (fail) throw Error('private secret'); };
    if (key === 'getHttpAdapter') return () => ({ getInstance: () => (req, res) => res.end(req.url) });
    return () => {};
  }});
  const builder = new Proxy({}, { get: (_, key) => key === 'build' ? () => ({}) : () => builder });
  const mocks = {
    '@nestjs/core': { NestFactory: { create: async () => { creates++; return app; } } },
    '@nestjs/common': { Logger: noop, ValidationPipe: noop },
    '@nestjs/swagger': { DocumentBuilder: class { constructor() { return builder; } }, SwaggerModule: { createDocument() {}, setup() {} } },
    helmet: { default: () => () => {} }, compression: () => () => {},
  };
  const exports = {};
  vm.runInNewContext(ts.transpileModule(fs.readFileSync('api/index.ts', 'utf8'), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2021 }
  }).outputText, { exports, require: name => mocks[name] || new Proxy({}, { get: () => noop }) });
  const response = () => ({ setHeader() {}, end(body) { this.body = body; } });
  const a = response(), b = response();
  await Promise.all([exports.default({}, a), exports.default({}, b)]);
  assert.equal(creates, 1);
  assert.equal(a.statusCode, 500);
  assert.ok(!a.body.includes('private secret'));
  fail = false;
  const c = response(), d = response();
  await Promise.all([exports.default({ url: '/api/v1/health?probe=1' }, c), exports.default({ url: '/api/docs' }, d)]);
  assert.equal(creates, 2);
  assert.equal(c.body, '/api/v1/health?probe=1');
  assert.equal(d.body, '/api/docs');
  await exports.default({ url: '/' }, response());
  assert.equal(creates, 2);
});
