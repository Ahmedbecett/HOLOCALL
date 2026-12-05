import { ConfigService } from '@nestjs/config';
import { ForbiddenException } from '@nestjs/common';
import { AvatarsService } from './avatars.service';
import { StorageService } from '../storage/storage.service';
import { AvatarReconstructionProvider } from './providers/avatar-reconstruction.provider';
import { AvatarRiggingService } from './rigging/avatar-rigging.service';
import { PrismaService } from '../common/prisma/prisma.service';
import { GeminiService } from '../ai/gemini.service';

function makeValidGlb(): Buffer {
  const json = Buffer.from(JSON.stringify({ asset: { version: '2.0' } }) + '  ');
  const buf = Buffer.alloc(20 + json.length);
  buf.writeUInt32LE(0x46546c67, 0);
  buf.writeUInt32LE(2, 4);
  buf.writeUInt32LE(buf.length, 8);
  buf.writeUInt32LE(json.length, 12);
  buf.writeUInt32LE(0x4e4f534a, 16);
  json.copy(buf, 20);
  return buf;
}

describe('AvatarsService (zero-Redis / zero-S3 serverless reconstruction)', () => {
  const userId = '11111111-1111-1111-1111-111111111111';
  const validPhotoBase64 = Buffer.alloc(128, 0xff).toString('base64');

  function setup(envOverrides: Record<string, any> = {}) {
    const env: Record<string, any> = {
      AVATAR_RECON_PROVIDER: 'tripo',
      AVATAR_RIGGING_PROVIDER: 'tripo',
      JWT_SECRET: 'test-jwt-secret-for-hmac-signing',
      PUBLIC_API_BASE_URL: 'https://holocall-backend.vercel.app',
      API_PREFIX: 'api/v1',
      ...envOverrides,
    };
    const config = {
      get: (key: string, fallback?: any) => (key in env ? env[key] : fallback),
    } as unknown as ConfigService;

    const storage = new StorageService(config);

    const jobs = new Map<string, any>();
    const mediaRows = new Map<string, any>();
    const avatarState: any = { id: 'avatar-1', userId, modelStorageKey: null };

    const prisma = {
      avatar: {
        upsert: jest.fn().mockResolvedValue(avatarState),
        update: jest.fn().mockImplementation(async ({ data }) => {
          Object.assign(avatarState, data);
          return avatarState;
        }),
        findUnique: jest.fn().mockImplementation(async () => avatarState),
      },
      avatarJob: {
        create: jest.fn().mockImplementation(async ({ data }) => {
          const row = { id: 'job-1', ...data };
          jobs.set(row.id, row);
          return row;
        }),
        update: jest.fn().mockImplementation(async ({ where, data }) => {
          const cur = jobs.get(where.id) || { id: where.id };
          const next = { ...cur, ...data };
          jobs.set(where.id, next);
          return next;
        }),
        findUnique: jest.fn().mockImplementation(async ({ where }) => jobs.get(where.id) || null),
      },
      avatarAsset: {
        create: jest.fn().mockResolvedValue({ id: 'asset-1' }),
      },
      media: {
        create: jest.fn().mockImplementation(async ({ data }) => {
          const id = '22222222-2222-2222-2222-222222222222';
          const row = { id, ...data };
          mediaRows.set(id, row);
          return row;
        }),
        findUnique: jest
          .fn()
          .mockImplementation(async ({ where }) => mediaRows.get(where.id) || null),
        deleteMany: jest.fn().mockResolvedValue({ count: 1 }),
      },
    } as unknown as PrismaService;

    const provider = {
      submitPhotosDirect: jest.fn(),
      checkExternalJobOnce: jest.fn(),
      downloadValidatedModel: jest.fn(),
    } as unknown as AvatarReconstructionProvider;

    const rigging = {
      activeProvider: 'tripo',
      startTripoRigTask: jest.fn(),
      checkTripoRigTaskOnce: jest.fn(),
    } as unknown as AvatarRiggingService;

    const queue = { add: jest.fn() } as any;
    const gemini = { isConfigured: false } as unknown as GeminiService;

    const service = new AvatarsService(prisma, storage, config, gemini, provider, rigging, queue);

    return { service, storage, prisma, provider, rigging, queue, avatarState };
  }

  it('runs direct photo -> Tripo mesh -> Tripo rig -> DB-cached GLB & HMAC signed URL without Redis or S3', async () => {
    const { service, storage, provider, rigging, queue, avatarState } = setup();
    const glb = makeValidGlb();

    (provider.submitPhotosDirect as jest.Mock).mockResolvedValueOnce({
      providerJobId: 'tripo:mesh-task-1',
    });

    // Step 1: Submit real photo directly (zero S3, zero Redis)
    const created = await service.createJob(userId, {
      photosBase64: [`data:image/jpeg;base64,${validPhotoBase64}`],
      consentConfirmed: true,
      consentVersion: 'v1',
    });

    expect(created).not.toBeNull();
    expect(created!.jobStatus).toBe('PROCESSING');
    expect(created!.providerJobId).toBe('tripo:mesh-task-1');
    expect(queue.add).not.toHaveBeenCalled();

    // Step 2: Poll -> mesh finished -> starts Tripo rigging
    (provider.checkExternalJobOnce as jest.Mock).mockResolvedValueOnce({
      state: 'SUCCEEDED',
      modelUrl: 'https://cdn.tripo3d.ai/mesh.glb',
    });
    (rigging.startTripoRigTask as jest.Mock).mockResolvedValueOnce('tripo-rig:rig-task-2');

    const riggingJob = await service.getJobStatus('job-1', userId);
    expect(riggingJob?.jobStatus).toBe('RIGGING');
    expect(riggingJob?.providerJobId).toBe('tripo-rig:rig-task-2');

    // Step 3: Poll -> rigging finished -> downloads GLB and caches in Postgres Media
    (rigging.checkTripoRigTaskOnce as jest.Mock).mockResolvedValueOnce({
      state: 'SUCCEEDED',
      modelUrl: 'https://cdn.tripo3d.ai/rigged.glb',
    });
    (provider.downloadValidatedModel as jest.Mock).mockResolvedValueOnce(glb);

    const doneJob = await service.getJobStatus('job-1', userId);
    expect(doneJob?.jobStatus).toBe('COMPLETED');
    expect(avatarState.modelStorageKey).toBe('media:22222222-2222-2222-2222-222222222222');

    // Step 4: Signed URL works with zero S3 & verifies HMAC cleanly
    const signedUrl = await storage.getSignedUrl(avatarState.modelStorageKey);
    expect(signedUrl).toContain(
      'https://holocall-backend.vercel.app/api/v1/avatars/asset/22222222-2222-2222-2222-222222222222?',
    );
    const parsed = new URL(signedUrl);
    const exp = parsed.searchParams.get('exp')!;
    const sig = parsed.searchParams.get('sig')!;

    const asset = await service.fetchSignedAvatarAsset(
      '22222222-2222-2222-2222-222222222222',
      exp,
      sig,
    );
    expect(Buffer.from(asset.data).equals(glb)).toBe(true);

    // Tampered signature rejected
    await expect(
      service.fetchSignedAvatarAsset('22222222-2222-2222-2222-222222222222', exp, '0'.repeat(64)),
    ).rejects.toBeInstanceOf(ForbiddenException);
  });
});
