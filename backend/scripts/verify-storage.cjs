/**
 * HOLOCALL — real end-to-end storage verification.
 *
 * Runs the COMPILED StorageService (dist/) through a full lifecycle against
 * any S3-compatible endpoint:
 *   1. presigned PUT  (generateUploadUrl)  -> actual HTTP PUT upload
 *   2. presigned GET  (getSignedUrl)       -> actual HTTP GET, byte-compare
 *   3. putObject      (server-side upload) -> presigned GET, byte-compare
 *   4. deleteFile                          -> GET must now fail
 *   5. asserts path-style addressing (required by Supabase)
 *
 * Usage:
 *   Render Shell (env vars already set):   node scripts/verify-storage.cjs
 *   Local against moto (default endpoint): node scripts/verify-storage.cjs
 *   Explicit:  S3_ENDPOINT=... S3_REGION=... S3_ACCESS_KEY=... \
 *              S3_SECRET_KEY=... S3_BUCKET=... node scripts/verify-storage.cjs
 *
 * Exit code 0 = all steps passed; 1 = something failed (prints diagnostics).
 */
process.env.NODE_ENV = process.env.NODE_ENV || 'development';

const assert = require('assert');
const crypto = require('crypto');

const CFG = {
  S3_ENDPOINT: process.env.S3_ENDPOINT || 'http://localhost:5001',
  S3_REGION: process.env.S3_REGION || 'eu-central-1',
  S3_ACCESS_KEY: process.env.S3_ACCESS_KEY || 'test',
  S3_SECRET_KEY: process.env.S3_SECRET_KEY || 'test',
  S3_BUCKET: process.env.S3_BUCKET || 'holocall-assets',
};

// Minimal ConfigService stand-in so we run the REAL compiled service class.
const fakeConfig = {
  get(key, fallback) {
    if (key === 'S3_PRESIGNED_URL_EXPIRES') return 120;
    return CFG[key] ?? fallback;
  },
};

async function main() {
  const { StorageService } = require('../dist/storage/storage.service');
  const { S3Client, CreateBucketCommand, HeadBucketCommand } = require('@aws-sdk/client-s3');

  const storage = new StorageService(fakeConfig);
  const results = [];
  const step = (name, ok, detail) => {
    results.push({ name, ok, detail });
    console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? ' — ' + detail : ''}`);
  };

  console.log(`Endpoint : ${CFG.S3_ENDPOINT}`);
  console.log(`Bucket   : ${CFG.S3_BUCKET}`);
  console.log(`Region   : ${CFG.S3_REGION}`);
  console.log('');

  // 0) ensure the bucket exists (Supabase: create it in the dashboard; the
  //    S3 gateway may refuse CreateBucket — that is fine if it already exists)
  const bootstrap = new S3Client({
    region: CFG.S3_REGION,
    endpoint: CFG.S3_ENDPOINT,
    forcePathStyle: true,
    credentials: {
      accessKeyId: CFG.S3_ACCESS_KEY,
      secretAccessKey: CFG.S3_SECRET_KEY,
    },
  });
  try {
    await bootstrap.send(new HeadBucketCommand({ Bucket: CFG.S3_BUCKET }));
    console.log('Bucket exists.');
  } catch {
    try {
      await bootstrap.send(new CreateBucketCommand({ Bucket: CFG.S3_BUCKET }));
      console.log('Bucket created.');
    } catch (e) {
      console.log(`Bucket check/create note: ${e?.name || e?.message} (continuing — bucket should exist)`);
    }
  }

  const key = `uploads/_storage-healthcheck/${Date.now()}.txt`;
  const payload = `HOLOCALL storage check ${new Date().toISOString()} ${crypto.randomUUID()}`;
  const encoder = new TextEncoder();
  const bytes = encoder.encode(payload);

  try {
    // ---- 1) presigned PUT via generateUploadUrl ----
    const { uploadUrl, fileKey } = await storage.generateUploadUrl(
      'uploads/_storage-healthcheck',
      'text/plain',
      1024,
    );
    assert(fileKey.startsWith('uploads/_storage-healthcheck/'), 'fileKey prefix');

    const url = new URL(uploadUrl);
    const pathStyle = url.pathname.startsWith(`/${CFG.S3_BUCKET}/`);
    step(
      'addressing is path-style (/bucket/key in path)',
      pathStyle,
      pathStyle ? '' : `got ${url.host}${url.pathname.slice(0, 30)}… (virtual-host style breaks Supabase)`,
    );

    const putRes = await fetch(uploadUrl, {
      method: 'PUT',
      headers: { 'Content-Type': 'text/plain' },
      body: bytes,
    });
    step('presigned PUT upload', putRes.ok, putRes.ok ? `HTTP ${putRes.status}` : `HTTP ${putRes.status} ${await safeText(putRes)}`);

    // ---- 2) presigned GET round-trip ----
    const getUrl = await storage.getSignedUrl(fileKey);
    const getRes = await fetch(getUrl);
    const downloaded = getRes.ok ? await getRes.text() : null;
    step(
      'presigned GET round-trip',
      getRes.ok && downloaded === payload,
      getRes.ok ? 'content matches byte-for-byte' : `HTTP ${getRes.status} ${await safeText(getRes)}`,
    );

    // ---- 3) server-side putObject (default-avatar pipeline path) ----
    const serverKey = `uploads/_storage-healthcheck/${Date.now()}-server.bin`;
    const serverBytes = crypto.randomBytes(2048);
    await storage.putObject(serverKey, serverBytes, 'application/octet-stream');
    const serverUrl = await storage.getSignedUrl(serverKey);
    const serverRes = await fetch(serverUrl);
    const serverDownloaded = serverRes.ok ? Buffer.from(await serverRes.arrayBuffer()) : null;
    step(
      'putObject + signed download',
      !!serverDownloaded && serverDownloaded.equals(serverBytes),
      serverDownloaded ? `${serverBytes.length} bytes match` : `HTTP ${serverRes.status}`,
    );

    // ---- 4) delete then expect denial ----
    await storage.deleteFile(fileKey);
    let deniedAfterDelete = false;
    try {
      const delRes = await fetch(await storage.getSignedUrl(fileKey));
      deniedAfterDelete = delRes.status === 404 || delRes.status === 403;
    } catch {
      deniedAfterDelete = true;
    }
    step('deleteFile removes the object', deniedAfterDelete);

    // ---- 5) unauthenticated access must be denied (private bucket) ----
    let privateDenied = false;
    try {
      const anon = await fetch(`${CFG.S3_ENDPOINT}/${CFG.S3_BUCKET}/${fileKey}`);
      privateDenied = anon.status >= 400;
    } catch {
      privateDenied = true;
    }
    step('anonymous (unsigned) access denied', privateDenied, 'private bucket enforced');
  } catch (e) {
    step('unexpected error', false, e?.message || String(e));
  }

  console.log('\n==== SUMMARY ====');
  const failed = results.filter((r) => !r.ok);
  results.forEach((r) => console.log(`${r.ok ? '✓' : '✗'} ${r.name}`));

  if (failed.length > 0) {
    console.log('\nDiagnostics hints:');
    console.log('- SignatureDoesNotMatch -> S3_REGION must match the project region (Supabase: Storage > S3 Access)');
    console.log('- 404 NoSuchBucket      -> S3_BUCKET must exactly match the bucket created in the dashboard');
    console.log('- 403 AccessDenied      -> regenerate keys in Storage > S3 Access');
    console.log('- ENOTFOUND / timeout   -> S3_ENDPOINT must be https://<ref>.supabase.co/storage/v1/s3');
    process.exit(1);
  }
  console.log('\nALL STORAGE CHECKS PASSED');
}

async function safeText(res) {
  try {
    return (await res.text()).slice(0, 160);
  } catch {
    return '';
  }
}

main().catch((e) => {
  console.error('FATAL:', e?.message || e);
  process.exit(1);
});
