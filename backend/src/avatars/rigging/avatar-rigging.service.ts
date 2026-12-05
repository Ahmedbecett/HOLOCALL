import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { ReconstructionResult } from '../providers/avatar-reconstruction.provider';

export type SupportedRiggingProvider = 'none' | 'tripo' | 'blender';

export interface RiggingInspection {
  hasSkin: boolean;
  jointCount: number;
}

const GLB_MAGIC_LE = 0x46546c67; // "glTF"
const GLB_JSON_CHUNK_TYPE = 0x4e4f534a; // "JSON"

/**
 * Independent Avatar Rigging Layer (separated from 3D mesh reconstruction).
 *
 * Configured via `AVATAR_RIGGING_PROVIDER`:
 *  - `none` (default): Inspects GLB `skins`/`joints` truthfully without altering mesh.
 *  - `tripo`:          Runs Tripo3D v2 OpenAPI `animate_rig` on Tripo-generated tasks
 *                      using `AVATAR_RECON_API_KEY` (server-side only).
 *  - `blender`:        Delegates to an isolated headless Blender HTTP microservice
 *                      (`AVATAR_RIGGING_API_URL`, GPL-compliant CLI subprocess isolation).
 */
@Injectable()
export class AvatarRiggingService {
  private readonly logger = new Logger(AvatarRiggingService.name);
  private readonly provider: SupportedRiggingProvider;
  private readonly riggingApiUrl: string | undefined;
  private readonly riggingApiKey: string | undefined;
  private readonly tripoApiKey: string | undefined;
  private readonly tripoBaseUrl: string;
  private readonly pollTimeoutMs: number;
  private readonly pollIntervalMs: number;

  constructor(private readonly configService: ConfigService) {
    const raw = (this.configService.get<string>('AVATAR_RIGGING_PROVIDER', 'none') || 'none')
      .trim()
      .toLowerCase();
    this.provider = raw === 'tripo' || raw === 'blender' ? raw : 'none';
    this.riggingApiUrl =
      this.configService.get<string>('AVATAR_RIGGING_API_URL')?.trim().replace(/\/+$/, '') ||
      undefined;
    this.riggingApiKey =
      this.configService.get<string>('AVATAR_RIGGING_API_KEY')?.trim() || undefined;
    this.tripoApiKey = this.configService.get<string>('AVATAR_RECON_API_KEY')?.trim() || undefined;
    this.tripoBaseUrl =
      this.configService.get<string>('AVATAR_RECON_API_URL')?.trim().replace(/\/+$/, '') ||
      'https://api.tripo3d.ai/v2/openapi';
    this.pollTimeoutMs = Math.max(
      1_000,
      Number(this.configService.get<number>('AVATAR_RECON_POLL_TIMEOUT_MS')) || 120_000,
    );
    this.pollIntervalMs = Math.max(
      10,
      Number(this.configService.get<number>('AVATAR_RECON_POLL_INTERVAL_MS')) || 3_000,
    );
  }

  get activeProvider(): SupportedRiggingProvider {
    return this.provider;
  }

  /**
   * Inspects the glTF 2.0 JSON chunk of a GLB buffer to determine honestly
   * whether the mesh already carries a skeletal rig (`skins` with `joints`).
   */
  inspectGlbRig(buffer?: Buffer): RiggingInspection {
    if (!buffer || buffer.byteLength < 20 || buffer.readUInt32LE(0) !== GLB_MAGIC_LE) {
      return { hasSkin: false, jointCount: 0 };
    }
    try {
      const chunkLength = buffer.readUInt32LE(12);
      const chunkType = buffer.readUInt32LE(16);
      if (chunkType !== GLB_JSON_CHUNK_TYPE || 20 + chunkLength > buffer.byteLength) {
        return { hasSkin: false, jointCount: 0 };
      }
      const jsonStr = buffer.subarray(20, 20 + chunkLength).toString('utf8');
      const gltf = JSON.parse(jsonStr) as {
        skins?: Array<{ joints?: unknown[] }>;
      };
      const skins = Array.isArray(gltf.skins) ? gltf.skins : [];
      const jointCount = skins.reduce(
        (sum, s) => sum + (Array.isArray(s?.joints) ? s.joints.length : 0),
        0,
      );
      return { hasSkin: skins.length > 0 && jointCount > 0, jointCount };
    } catch {
      return { hasSkin: false, jointCount: 0 };
    }
  }

  /**
   * Non-blocking serverless helper: submits Tripo3D v2 `animate_rig` and
   * returns `tripo-rig:<taskId>` immediately so `GET /avatars/jobs/:id` can
   * poll it across requests without Redis or long-running workers.
   */
  async startTripoRigTask(originalProviderJobId: string): Promise<string | null> {
    if (this.provider !== 'tripo' || !originalProviderJobId.startsWith('tripo:')) {
      return null;
    }
    if (!this.tripoApiKey || this.tripoApiKey.startsWith('REPLACE_WITH_')) {
      return null;
    }
    const originalTaskId = originalProviderJobId.replace(/^tripo:/, '');
    try {
      const res = await fetch(`${this.tripoBaseUrl}/task`, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${this.tripoApiKey}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          type: 'animate_rig',
          original_model_task_id: originalTaskId,
          out_format: 'glb',
        }),
      });
      if (!res.ok) return null;
      const json = (await res.json()) as { code?: number; data?: { task_id?: string } };
      if ((json.code && json.code !== 0) || !json.data?.task_id) return null;
      return `tripo-rig:${json.data.task_id}`;
    } catch (err) {
      this.logger.warn(
        `startTripoRigTask failed (${err instanceof Error ? err.message : err}); continuing with unrigged mesh`,
      );
      return null;
    }
  }

  /**
   * Single non-blocking poll for a `tripo-rig:<taskId>` job.
   */
  async checkTripoRigTaskOnce(rigProviderJobId: string): Promise<{
    state: 'PENDING' | 'SUCCEEDED' | 'FAILED';
    modelUrl?: string;
    error?: string;
  }> {
    if (!this.tripoApiKey || this.tripoApiKey.startsWith('REPLACE_WITH_')) {
      return { state: 'FAILED', error: 'AVATAR_RECON_API_KEY not configured' };
    }
    const rigTaskId = rigProviderJobId.replace(/^tripo-rig:/, '');
    try {
      const res = await fetch(`${this.tripoBaseUrl}/task/${encodeURIComponent(rigTaskId)}`, {
        method: 'GET',
        headers: { Authorization: `Bearer ${this.tripoApiKey}` },
      });
      if (!res.ok) return { state: 'FAILED', error: `Tripo rig poll HTTP ${res.status}` };
      const json = (await res.json()) as {
        data?: { status?: string; output?: { model?: string; pbr_model?: string } };
      };
      const st = (json.data?.status || '').toLowerCase();
      if (st === 'success') {
        const modelUrl = json.data?.output?.model || json.data?.output?.pbr_model;
        return modelUrl
          ? { state: 'SUCCEEDED', modelUrl }
          : { state: 'FAILED', error: 'Tripo rig completed without model URL' };
      }
      if (st === 'failed' || st === 'cancelled' || st === 'expired' || st === 'banned') {
        return { state: 'FAILED', error: `Tripo rig ended with status ${st}` };
      }
      return { state: 'PENDING' };
    } catch (err) {
      return { state: 'FAILED', error: err instanceof Error ? err.message : String(err) };
    }
  }

  /**
   * Runs the configured rigging stage on a reconstructed GLB.
   * Never fabricates a dummy rig — if rigging is disabled or fails transiently,
   * keeps the validated reconstructed GLB intact and sets `rigged` truthfully.
   */
  async rigAvatar(
    result: ReconstructionResult,
    providerJobId: string,
  ): Promise<ReconstructionResult> {
    const inspection = this.inspectGlbRig(result.modelBuffer);
    if (inspection.hasSkin) {
      this.logger.log(
        `GLB already contains skeletal rig (${inspection.jointCount} joints); skipping external rigging`,
      );
      return { ...result, rigged: true };
    }

    if (this.provider === 'none' || !result.modelBuffer || result.sourceProvider === 'parametric') {
      return { ...result, rigged: inspection.hasSkin };
    }

    if (this.provider === 'tripo') {
      return this.rigWithTripo(result, providerJobId);
    }

    if (this.provider === 'blender') {
      return this.rigWithBlenderWorker(result);
    }

    return { ...result, rigged: false };
  }

  private async rigWithTripo(
    result: ReconstructionResult,
    providerJobId: string,
  ): Promise<ReconstructionResult> {
    if (!providerJobId.startsWith('tripo:')) {
      this.logger.warn(
        `Tripo rigging skipped: source job '${providerJobId}' was not produced by Tripo3D`,
      );
      return { ...result, rigged: false };
    }
    if (!this.tripoApiKey || this.tripoApiKey.startsWith('REPLACE_WITH_')) {
      this.logger.warn('Tripo rigging skipped: AVATAR_RECON_API_KEY is not configured');
      return { ...result, rigged: false };
    }

    const originalTaskId = providerJobId.replace(/^tripo:/, '');
    try {
      const submitRes = await fetch(`${this.tripoBaseUrl}/task`, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${this.tripoApiKey}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          type: 'animate_rig',
          original_model_task_id: originalTaskId,
          out_format: 'glb',
        }),
      });
      if (!submitRes.ok) {
        this.logger.warn(`Tripo animate_rig submission returned HTTP ${submitRes.status}`);
        return { ...result, rigged: false };
      }

      const submitJson = (await submitRes.json()) as {
        code?: number;
        data?: { task_id?: string };
      };
      const rigTaskId = submitJson.data?.task_id;
      if ((submitJson.code && submitJson.code !== 0) || !rigTaskId) {
        this.logger.warn(`Tripo animate_rig rejected (code=${submitJson.code ?? 'unknown'})`);
        return { ...result, rigged: false };
      }

      const deadline = Date.now() + this.pollTimeoutMs;
      while (Date.now() < deadline) {
        const pollRes = await fetch(`${this.tripoBaseUrl}/task/${encodeURIComponent(rigTaskId)}`, {
          method: 'GET',
          headers: { Authorization: `Bearer ${this.tripoApiKey}` },
        });
        if (!pollRes.ok) {
          this.logger.warn(`Tripo animate_rig poll returned HTTP ${pollRes.status}`);
          return { ...result, rigged: false };
        }
        const pollJson = (await pollRes.json()) as {
          data?: {
            status?: string;
            output?: { model?: string; pbr_model?: string };
          };
        };
        const st = (pollJson.data?.status || '').toLowerCase();
        if (st === 'success') {
          const riggedUrl = pollJson.data?.output?.model || pollJson.data?.output?.pbr_model;
          if (!riggedUrl) return { ...result, rigged: false };
          const dl = await fetch(riggedUrl);
          if (!dl.ok) return { ...result, rigged: false };
          const riggedBuf = Buffer.from(await dl.arrayBuffer());
          if (riggedBuf.byteLength < 20 || riggedBuf.readUInt32LE(0) !== GLB_MAGIC_LE) {
            this.logger.warn('Tripo animate_rig returned invalid GLB; preserving unrigged mesh');
            return { ...result, rigged: false };
          }
          const postInspect = this.inspectGlbRig(riggedBuf);
          this.logger.log(
            `Tripo animate_rig succeeded (${riggedBuf.byteLength} bytes, joints=${postInspect.jointCount})`,
          );
          return {
            ...result,
            modelBuffer: riggedBuf,
            modelSize: riggedBuf.byteLength,
            rigged: postInspect.hasSkin,
          };
        }
        if (st === 'failed' || st === 'cancelled' || st === 'expired' || st === 'banned') {
          this.logger.warn(`Tripo animate_rig ended with status ${st}`);
          return { ...result, rigged: false };
        }
        await this.sleep(Math.min(this.pollIntervalMs, Math.max(10, deadline - Date.now())));
      }
      this.logger.warn('Tripo animate_rig timed out; preserving unrigged mesh');
      return { ...result, rigged: false };
    } catch (err) {
      this.logger.warn(
        `Tripo animate_rig failed cleanly (${err instanceof Error ? err.message : err}); preserving unrigged mesh`,
      );
      return { ...result, rigged: false };
    }
  }

  private async rigWithBlenderWorker(result: ReconstructionResult): Promise<ReconstructionResult> {
    if (!this.riggingApiUrl || !result.modelBuffer) {
      this.logger.warn('Blender rigging skipped: AVATAR_RIGGING_API_URL is not configured');
      return { ...result, rigged: false };
    }

    try {
      const headers: Record<string, string> = {
        'Content-Type': 'model/gltf-binary',
      };
      if (this.riggingApiKey) {
        headers.Authorization = `Bearer ${this.riggingApiKey}`;
      }

      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), Math.min(this.pollTimeoutMs, 120_000));
      const res = await fetch(`${this.riggingApiUrl}/rig`, {
        method: 'POST',
        headers,
        body: new Uint8Array(result.modelBuffer),
        signal: controller.signal,
      }).finally(() => clearTimeout(timer));

      if (!res.ok) {
        this.logger.warn(`Headless Blender rigging service returned HTTP ${res.status}`);
        return { ...result, rigged: false };
      }

      const riggedBuf = Buffer.from(await res.arrayBuffer());
      if (riggedBuf.byteLength < 20 || riggedBuf.readUInt32LE(0) !== GLB_MAGIC_LE) {
        this.logger.warn('Blender rigging service returned invalid GLB; preserving unrigged mesh');
        return { ...result, rigged: false };
      }

      const postInspect = this.inspectGlbRig(riggedBuf);
      this.logger.log(
        `Blender rigging completed (${riggedBuf.byteLength} bytes, joints=${postInspect.jointCount})`,
      );
      return {
        ...result,
        modelBuffer: riggedBuf,
        modelSize: riggedBuf.byteLength,
        rigged: postInspect.hasSkin,
      };
    } catch (err) {
      this.logger.warn(
        `Blender rigging service unavailable (${err instanceof Error ? err.message : err}); preserving unrigged mesh`,
      );
      return { ...result, rigged: false };
    }
  }

  private sleep(ms: number): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, ms));
  }
}
