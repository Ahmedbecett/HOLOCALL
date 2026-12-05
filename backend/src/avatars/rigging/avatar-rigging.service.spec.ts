import { ConfigService } from '@nestjs/config';
import { AvatarRiggingService } from './avatar-rigging.service';
import { ReconstructionResult } from '../providers/avatar-reconstruction.provider';

function makeGlb(gltfJson: Record<string, unknown>): Buffer {
  let str = JSON.stringify(gltfJson);
  while (Buffer.byteLength(str, 'utf8') % 4 !== 0) str += ' ';
  const jsonBuf = Buffer.from(str, 'utf8');
  const buf = Buffer.alloc(20 + jsonBuf.length);
  buf.writeUInt32LE(0x46546c67, 0); // "glTF"
  buf.writeUInt32LE(2, 4);
  buf.writeUInt32LE(buf.length, 8);
  buf.writeUInt32LE(jsonBuf.length, 12);
  buf.writeUInt32LE(0x4e4f534a, 16); // "JSON"
  jsonBuf.copy(buf, 20);
  return buf;
}

function buildRiggingService(env: Record<string, any>): AvatarRiggingService {
  const config = {
    get: (key: string, fallback?: any) => (key in env ? env[key] : fallback),
  } as unknown as ConfigService;
  return new AvatarRiggingService(config);
}

describe('AvatarRiggingService', () => {
  const originalFetch = global.fetch;

  afterEach(() => {
    global.fetch = originalFetch;
    jest.restoreAllMocks();
  });

  it('inspects GLB skins/joints honestly when rigging provider is none', async () => {
    const svc = buildRiggingService({ AVATAR_RIGGING_PROVIDER: 'none' });
    const unrigged = makeGlb({ asset: { version: '2.0' } });
    const rigged = makeGlb({
      asset: { version: '2.0' },
      skins: [{ joints: [0, 1, 2, 3, 4] }],
    });

    expect(svc.inspectGlbRig(unrigged)).toEqual({ hasSkin: false, jointCount: 0 });
    expect(svc.inspectGlbRig(rigged)).toEqual({ hasSkin: true, jointCount: 5 });

    const resUnrigged = await svc.rigAvatar(
      {
        modelStorageKey: '',
        previewStorageKey: '',
        modelSize: unrigged.byteLength,
        previewSize: 10,
        modelBuffer: unrigged,
        sourceProvider: 'tripo',
      },
      'tripo:task-1',
    );
    expect(resUnrigged.rigged).toBe(false);

    const resRigged = await svc.rigAvatar(
      {
        modelStorageKey: '',
        previewStorageKey: '',
        modelSize: rigged.byteLength,
        previewSize: 10,
        modelBuffer: rigged,
        sourceProvider: 'tripo',
      },
      'tripo:task-2',
    );
    expect(resRigged.rigged).toBe(true);
  });

  it('rigs unrigged GLB via isolated headless Blender microservice', async () => {
    const unrigged = makeGlb({ asset: { version: '2.0' } });
    const rigged = makeGlb({
      asset: { version: '2.0' },
      skins: [{ joints: [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12] }],
    });

    const fetchMock = jest.fn().mockResolvedValueOnce({
      ok: true,
      status: 200,
      arrayBuffer: async () => rigged,
    });
    global.fetch = fetchMock as any;

    const svc = buildRiggingService({
      AVATAR_RIGGING_PROVIDER: 'blender',
      AVATAR_RIGGING_API_URL: 'https://blender-worker.internal:8080',
      AVATAR_RIGGING_API_KEY: 'worker-secret',
    });

    const input: ReconstructionResult = {
      modelStorageKey: '',
      previewStorageKey: '',
      modelSize: unrigged.byteLength,
      previewSize: 10,
      modelBuffer: unrigged,
      sourceProvider: 'trellis',
    };

    const out = await svc.rigAvatar(input, 'trellis:job-1');
    expect(out.rigged).toBe(true);
    expect(out.modelBuffer!.equals(rigged)).toBe(true);
    expect(fetchMock).toHaveBeenCalledWith(
      'https://blender-worker.internal:8080/rig',
      expect.objectContaining({
        method: 'POST',
        headers: expect.objectContaining({
          'Content-Type': 'model/gltf-binary',
          Authorization: 'Bearer worker-secret',
        }),
      }),
    );
  });

  it('rigs Tripo3D model via Tripo v2 animate_rig and preserves unrigged mesh on failure', async () => {
    const unrigged = makeGlb({ asset: { version: '2.0' } });
    const rigged = makeGlb({
      asset: { version: '2.0' },
      skins: [{ joints: [0, 1, 2, 3] }],
    });

    global.fetch = jest
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({ code: 0, data: { task_id: 'rig-task-55' } }),
      })
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({
          code: 0,
          data: { status: 'success', output: { model: 'https://cdn.tripo3d.ai/rigged.glb' } },
        }),
      })
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        arrayBuffer: async () => rigged,
      }) as any;

    const svc = buildRiggingService({
      AVATAR_RIGGING_PROVIDER: 'tripo',
      AVATAR_RECON_API_KEY: 'tsk_live_example',
      AVATAR_RECON_POLL_INTERVAL_MS: 10,
    });

    const out = await svc.rigAvatar(
      {
        modelStorageKey: '',
        previewStorageKey: '',
        modelSize: unrigged.byteLength,
        previewSize: 10,
        modelBuffer: unrigged,
        sourceProvider: 'tripo',
      },
      'tripo:orig-task-1',
    );
    expect(out.rigged).toBe(true);
    expect(out.modelBuffer!.equals(rigged)).toBe(true);

    // On transient failure, keeps valid unrigged mesh intact & sets rigged=false honestly
    global.fetch = jest.fn().mockResolvedValueOnce({ ok: false, status: 503 }) as any;
    const fallbackOut = await svc.rigAvatar(
      {
        modelStorageKey: '',
        previewStorageKey: '',
        modelSize: unrigged.byteLength,
        previewSize: 10,
        modelBuffer: unrigged,
        sourceProvider: 'tripo',
      },
      'tripo:orig-task-2',
    );
    expect(fallbackOut.rigged).toBe(false);
    expect(fallbackOut.modelBuffer!.equals(unrigged)).toBe(true);
  });
});
