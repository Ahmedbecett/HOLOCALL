/**
 * DI smoke test: compiles the FULL AppModule through @nestjs/testing and
 * spot-checks the exact dependency chain that crashed production boot on
 * Render (AvatarReconstructionProcessor <- AvatarReconstructionProvider,
 * which was never registered in AvatarsModule).
 *
 * Usage (local / sandbox, dummy env is enough — no real DB or Redis needed):
 *   cd backend
 *   DATABASE_URL=postgresql://u:p@localhost:5432/db \
 *   JWT_SECRET=smoke-test-jwt-secret-0123456789 \
 *   JWT_REFRESH_SECRET=smoke-test-refresh-secret-0123456789 \
 *   S3_ENDPOINT=https://dummy.supabase.co/storage/v1/s3 \
 *   S3_REGION=eu-central-1 S3_ACCESS_KEY=dummy S3_SECRET_KEY=dummy \
 *   S3_BUCKET=holocall-assets \
 *   node scripts/di-smoke.cjs
 *
 * Exit 0 = the whole DI graph resolves. Exit 1 prints the Nest resolution
 * error (the same one users would see at boot).
 */
const path = require('path');

const dist = path.join(__dirname, '..', 'dist');

async function main() {
  // Joi env validation runs when AppModule is imported — the dummy values
  // above satisfy it without touching any real service.
  const { Test } = require('@nestjs/testing');
  const { AppModule } = require(path.join(dist, 'app.module'));

  console.log('Compiling full AppModule dependency graph...');
  const moduleRef = await Test.createTestingModule({ imports: [AppModule] }).compile();

  const {
    AvatarReconstructionProcessor,
  } = require(path.join(dist, 'avatars', 'processors', 'avatar-reconstruction.processor'));
  const {
    AvatarReconstructionProvider,
  } = require(path.join(dist, 'avatars', 'providers', 'avatar-reconstruction.provider'));
  const { StorageService } = require(path.join(dist, 'storage', 'storage.service'));
  const { NotificationsService } = require(path.join(dist, 'notifications', 'notifications.service'));
  const { AvatarsService } = require(path.join(dist, 'avatars', 'avatars.service'));

  const checks = [
    ['AvatarReconstructionProcessor', moduleRef.get(AvatarReconstructionProcessor, { strict: false })],
    ['AvatarReconstructionProvider', moduleRef.get(AvatarReconstructionProvider, { strict: false })],
    ['AvatarsService', moduleRef.get(AvatarsService, { strict: false })],
    ['StorageService', moduleRef.get(StorageService, { strict: false })],
    ['NotificationsService', moduleRef.get(NotificationsService, { strict: false })],
  ];

  for (const [name, instance] of checks) {
    if (!instance) throw new Error(`${name} failed to instantiate`);
    console.log(`  ${name} instantiated`);
  }

  console.log('DI GRAPH OK');
  process.exit(0);
}

main().catch((err) => {
  console.error('DI SMOKE FAILED:', err && err.message ? err.message : err);
  process.exit(1);
});
