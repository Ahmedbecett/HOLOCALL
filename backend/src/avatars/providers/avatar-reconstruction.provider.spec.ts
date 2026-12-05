import { ConfigService } from '@nestjs/config';
import {
  AvatarReconstructionError,
  AvatarReconstructionProvider,
} from './avatar-reconstruction.provider';
import { GeminiService } from '../../ai/gemini.service';
import { StorageService } from '../../storage/storage.service';

function makeValidGlbBuffer(): Buffer {
  const json = Buffer.from(JSON.stringify({ asset: { version: '2.0' } }) + '  ');
  const buf = Buffer.alloc(20 + json.length);
  buf.writeUInt32LE(0x46546c67, 0); // "glTF"
  buf.writeUInt32LE(2, 4);
  buf.writeUInt32LE(buf.length, 8);
  buf.writeUInt32LE(json.length, 12);
  buf.writeUInt32LE(0x4e4f534a, 16); // "JSON"
  json.copy(buf, 20);
  return buf;
}

function makeFakeStorage(photoBytes = Buffer.from([0xff, 0xd8, 0xff, 0xe0])): StorageService {
  return {
    getObject: jest.fn().mockResolvedValue({ body: photoBytes, contentType: 'image/jpeg' }),
    putObject: jest.fn().mockResolvedValue(undefined),
  } as unknown as StorageService;
}

function makeFakeGemini(configured = false): GeminiService {
  return {
    isConfigured: configured,
    analyzeAppearancePhotos: jest.fn().mockResolvedValue(null),
  } as unknown as GeminiService;
}

function buildProvider(env: Record<string, any>, gemini = makeFakeGemini(false)) {
  const config = {
    get: (key: string, fallback?: any) => (key in env ? env[key] : fallback),
  } as unknown as ConfigService;
  return new AvatarReconstructionProvider(config, gemini);
}

describe('AvatarReconstructionProvider', () => {
  const originalFetch = global.fetch;

  afterEach(() => {
    global.fetch = originalFetch;
    jest.restoreAllMocks();
  });

  it('defaults to parametric mode (and accepts legacy placeholder alias)', async () => {
    const provider = buildProvider({ AVATAR_RECON_PROVIDER: 'placeholder' });
    expect(provider.activeProvider).toBe('parametric');

    const storage = makeFakeStorage();
    const upload = await provider.uploadFiles(['uploads/u1/front.jpg'], storage);
    expect(upload.providerJobId).toMatch(/^local-job-/);

    const result = await provider.processAvatar(upload.providerJobId, upload.appearance);
    expect(result.modelBuffer).toBeDefined();
    expect(result.modelBuffer!.readUInt32LE(0)).toBe(0x46546c67);

    await provider.downloadResult(result, 'avatars/u1/model.glb', 'avatars/u1/preview.png', storage);
    expect(storage.putObject).toHaveBeenCalledWith(
      'avatars/u1/model.glb',
      expect.any(Buffer),
      'model/gltf-binary',
    );
  });

  it('reconstructs via Meshy multi-image-to-3d (upload -> poll -> download validated GLB)', async () => {
    const glb = makeValidGlbBuffer();
    const png = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

    const fetchMock = jest
      .fn()
      // 1) POST /multi-image-to-3d
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({ result: 'meshy-task-123' }),
      })
      // 2) GET poll #1 -> IN_PROGRESS
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({ status: 'IN_PROGRESS' }),
      })
      // 3) GET poll #2 -> SUCCEEDED
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({
          status: 'SUCCEEDED',
          model_urls: { glb: 'https://cdn.meshy.ai/model.glb' },
          thumbnail_url: 'https://cdn.meshy.ai/thumb.png',
        }),
      })
      // 4) GET GLB binary
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        arrayBuffer: async () => glb,
      })
      // 5) GET preview binary
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        arrayBuffer: async () => png,
      });
    global.fetch = fetchMock as any;

    const provider = buildProvider({
      AVATAR_RECON_PROVIDER: 'meshy',
      AVATAR_RECON_API_KEY: 'test-meshy-key',
      AVATAR_RECON_POLL_INTERVAL_MS: 10,
      AVATAR_RECON_POLL_TIMEOUT_MS: 5000,
    });
    const storage = makeFakeStorage();

    const upload = await provider.uploadFiles(
      ['uploads/u1/front.jpg', 'uploads/u1/side.jpg'],
      storage,
    );
    expect(upload.providerJobId).toBe('meshy-multi:meshy-task-123');

    const result = await provider.processAvatar(upload.providerJobId, upload.appearance);
    expect(result.modelSize).toBe(glb.byteLength);
    expect(result.previewSize).toBe(png.byteLength);

    await provider.downloadResult(result, 'avatars/u1/m.glb', 'avatars/u1/p.png', storage);
    expect(storage.putObject).toHaveBeenCalledTimes(2);
    expect(fetchMock).toHaveBeenCalledTimes(5);
  });

  it('reconstructs via generic self-hosted HTTP provider', async () => {
    const glb = makeValidGlbBuffer();
    global.fetch = jest
      .fn()
      .mockResolvedValueOnce({ ok: true, status: 200, json: async () => ({ jobId: 'srv-42' }) })
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({ status: 'SUCCEEDED', modelUrl: 'https://recon.local/srv-42.glb' }),
      })
      .mockResolvedValueOnce({ ok: true, status: 200, arrayBuffer: async () => glb }) as any;

    const provider = buildProvider({
      AVATAR_RECON_PROVIDER: 'http',
      AVATAR_RECON_API_URL: 'https://recon.local',
      AVATAR_RECON_POLL_INTERVAL_MS: 10,
    });
    const storage = makeFakeStorage();

    const upload = await provider.uploadFiles(['uploads/u1/front.jpg'], storage);
    expect(upload.providerJobId).toBe('http:srv-42');

    const result = await provider.processAvatar(upload.providerJobId, upload.appearance);
    expect(result.modelBuffer!.equals(glb)).toBe(true);
    expect(result.previewBuffer!.byteLength).toBeGreaterThan(0); // auto-generated preview PNG
  });

  it('throws structured PROVIDER_NOT_CONFIGURED when API key is missing (no raw 500)', async () => {
    const provider = buildProvider({ AVATAR_RECON_PROVIDER: 'meshy' });
    const storage = makeFakeStorage();

    await expect(provider.uploadFiles(['uploads/u1/front.jpg'], storage)).rejects.toMatchObject({
      name: 'AvatarReconstructionError',
      code: 'PROVIDER_NOT_CONFIGURED',
    });
  });

  it('enforces hourly vendor quota to prevent runaway billing', async () => {
    global.fetch = jest
      .fn()
      .mockResolvedValue({ ok: true, status: 200, json: async () => ({ jobId: 'ok-1' }) }) as any;

    const provider = buildProvider({
      AVATAR_RECON_PROVIDER: 'http',
      AVATAR_RECON_API_URL: 'https://recon.local',
      AVATAR_RECON_MAX_JOBS_PER_HOUR: 1,
    });
    const storage = makeFakeStorage();

    await provider.uploadFiles(['uploads/u1/a.jpg'], storage);
    await expect(provider.uploadFiles(['uploads/u1/b.jpg'], storage)).rejects.toMatchObject({
      code: 'PROVIDER_QUOTA_EXCEEDED',
    });
  });

  it('rejects corrupt non-GLB binary returned by external provider', async () => {
    global.fetch = jest
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({ status: 'SUCCEEDED', modelUrl: 'https://recon.local/bad.glb' }),
      })
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        arrayBuffer: async () => Buffer.from('NOT_A_GLB_FILE_AT_ALL'),
      }) as any;

    const provider = buildProvider({
      AVATAR_RECON_PROVIDER: 'http',
      AVATAR_RECON_API_URL: 'https://recon.local',
      AVATAR_RECON_POLL_INTERVAL_MS: 10,
    });

    await expect(provider.processAvatar('http:bad', null)).rejects.toBeInstanceOf(
      AvatarReconstructionError,
    );
  });

  it('degrades gracefully to parametric when AVATAR_RECON_FALLBACK_TO_PARAMETRIC=true', async () => {
    const provider = buildProvider({
      AVATAR_RECON_PROVIDER: 'meshy',
      AVATAR_RECON_FALLBACK_TO_PARAMETRIC: 'true',
    });
    const storage = makeFakeStorage();

    const upload = await provider.uploadFiles(['uploads/u1/front.jpg'], storage);
    expect(upload.providerJobId).toMatch(/^local-fallback-/);
    expect(upload.photoNotice).toContain('parametric fallback');

    const result = await provider.processAvatar(upload.providerJobId, upload.appearance);
    expect(result.modelBuffer!.readUInt32LE(0)).toBe(0x46546c67);
  });
});
