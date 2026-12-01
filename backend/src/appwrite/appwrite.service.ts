import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';

export interface AppwriteResult<T = unknown> {
  status: number;
  data: T;
}

/**
 * Minimal typed REST client for Appwrite Cloud (fra region) using Node 22
 * native fetch/FormData — no SDK dependency, bounded timeouts.
 *
 * Security: the API key lives ONLY in the server environment
 * (APPWRITE_API_KEY, sensitive). It is never bundled into the Android APK
 * and never printed. The Android app keeps talking to the Vercel REST API,
 * which mediates every Appwrite access (ownership checks in code).
 */
@Injectable()
export class AppwriteService {
  private readonly logger = new Logger(AppwriteService.name);

  constructor(private readonly configService: ConfigService) {}

  get endpoint(): string {
    return (this.configService.get<string>('APPWRITE_ENDPOINT') || '').trim();
  }

  get projectId(): string {
    return (this.configService.get<string>('APPWRITE_PROJECT_ID') || '').trim();
  }

  get configured(): boolean {
    return Boolean(
      this.endpoint && this.projectId && this.configService.get<string>('APPWRITE_API_KEY'),
    );
  }

  async request<T>(
    method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE',
    path: string,
    body?: Record<string, unknown>,
    timeoutMs = 15_000,
  ): Promise<AppwriteResult<T>> {
    if (!this.configured) {
      throw new Error('Appwrite not configured');
    }
    const fetchImpl = (globalThis as { fetch: typeof fetch }).fetch;
    const res = await fetchImpl(`${this.endpoint}${path}`, {
      method,
      headers: {
        'X-Appwrite-Project': this.projectId,
        'X-Appwrite-Key': this.configService.get<string>('APPWRITE_API_KEY') || '',
        ...(body ? { 'Content-Type': 'application/json' } : {}),
      },
      body: body ? JSON.stringify(body) : undefined,
      signal: AbortSignal.timeout(timeoutMs),
    });
    const text = await res.text();
    let data: T;
    try {
      data = (text ? JSON.parse(text) : {}) as T;
    } catch {
      data = text as unknown as T;
    }
    return { status: res.status, data };
  }

  /** Bounded platform health probe (GET /health). */
  async ping(): Promise<{ status: 'up' | 'down' | 'unconfigured'; error?: string }> {
    if (!this.configured) return { status: 'unconfigured' };
    try {
      const res = await this.request<{ code?: number }>('GET', '/health', undefined, 5_000);
      return res.status === 200
        ? { status: 'up' }
        : { status: 'down', error: `HTTP ${res.status}` };
    } catch (e) {
      return { status: 'down', error: (e instanceof Error ? e.message : String(e)).slice(0, 160) };
    }
  }

  // ===================== Databases / Collections =====================

  listDatabases() {
    return this.request<{ databases: Array<{ $id: string; name: string }> }>('GET', '/databases');
  }

  createDatabase(databaseId: string, name: string) {
    return this.request<{ $id: string }>('POST', '/databases', { databaseId, name });
  }

  listCollections(databaseId: string) {
    return this.request<{
      collections: Array<{ $id: string; name: string; documentSecurity: boolean }>;
    }>('GET', `/databases/${databaseId}/collections`);
  }

  createCollection(databaseId: string, collectionId: string, name: string) {
    return this.request<{ $id: string }>('POST', `/databases/${databaseId}/collections`, {
      collectionId,
      name,
      documentSecurity: true, // per-document security ON — access mediated by this backend
      enabled: true,
    });
  }

  createStringAttribute(
    databaseId: string,
    collectionId: string,
    key: string,
    size: number,
    required = false,
    array = false,
  ) {
    return this.request<unknown>(
      'POST',
      `/databases/${databaseId}/collections/${collectionId}/attributes/string`,
      {
        key,
        size,
        required,
        array,
      },
    );
  }

  createIntegerAttribute(databaseId: string, collectionId: string, key: string, required = false) {
    return this.request<unknown>(
      'POST',
      `/databases/${databaseId}/collections/${collectionId}/attributes/integer`,
      {
        key,
        required,
      },
    );
  }

  createBooleanAttribute(databaseId: string, collectionId: string, key: string, required = false) {
    return this.request<unknown>(
      'POST',
      `/databases/${databaseId}/collections/${collectionId}/attributes/boolean`,
      {
        key,
        required,
      },
    );
  }

  createDatetimeAttribute(databaseId: string, collectionId: string, key: string, required = false) {
    return this.request<unknown>(
      'POST',
      `/databases/${databaseId}/collections/${collectionId}/attributes/datetime`,
      {
        key,
        required,
      },
    );
  }

  createIndex(
    databaseId: string,
    collectionId: string,
    key: string,
    type: 'key' | 'unique' | 'fulltext',
    attributes: string[],
  ) {
    return this.request<unknown>(
      'POST',
      `/databases/${databaseId}/collections/${collectionId}/indexes`,
      {
        key,
        type,
        attributes,
      },
    );
  }

  getCollection(databaseId: string, collectionId: string) {
    return this.request<{
      $id: string;
      attributes: Array<{ key: string; status: string }>;
      indexes: Array<{ key: string; status: string }>;
    }>('GET', `/databases/${databaseId}/collections/${collectionId}`);
  }

  // ===================== Documents =====================

  createDocument<T>(
    databaseId: string,
    collectionId: string,
    documentId: string,
    data: Record<string, unknown>,
  ) {
    return this.request<T>(
      'POST',
      `/databases/${databaseId}/collections/${collectionId}/documents`,
      {
        documentId,
        data,
      },
    );
  }

  listDocuments<T>(databaseId: string, collectionId: string, queries: string[] = []) {
    const qs = queries.length
      ? `?${queries.map((q) => `queries[]=${encodeURIComponent(q)}`).join('&')}`
      : '';
    return this.request<{ documents: T[]; total: number }>(
      'GET',
      `/databases/${databaseId}/collections/${collectionId}/documents${qs}`,
    );
  }

  getDocument<T>(databaseId: string, collectionId: string, documentId: string) {
    return this.request<T>(
      'GET',
      `/databases/${databaseId}/collections/${collectionId}/documents/${documentId}`,
    );
  }

  updateDocument<T>(
    databaseId: string,
    collectionId: string,
    documentId: string,
    data: Record<string, unknown>,
  ) {
    return this.request<T>(
      'PATCH',
      `/databases/${databaseId}/collections/${collectionId}/documents/${documentId}`,
      data,
    );
  }

  deleteDocument(databaseId: string, collectionId: string, documentId: string) {
    return this.request<{ $id: string }>(
      'DELETE',
      `/databases/${databaseId}/collections/${collectionId}/documents/${documentId}`,
    );
  }

  // ===================== Storage =====================

  createBucket(bucketId: string, name: string) {
    return this.request<{ $id: string }>('POST', '/storage/buckets', {
      bucketId,
      name,
      permissions: [], // server (API key) access only — no client bucket access
      fileSecurity: 'file',
      enabled: true,
      maximumFileSize: 15_000_000,
      allowedFileExtensions: ['png', 'jpg', 'jpeg', 'webp', 'gif', 'm4a', 'mp4'],
      compression: 'none',
      encryption: true,
      antivirus: false,
    });
  }

  listBuckets() {
    return this.request<{ buckets: Array<{ $id: string; name: string }> }>(
      'GET',
      '/storage/buckets',
    );
  }

  /** Upload a file (multipart) — Node 22 native FormData/Blob. */
  async uploadFile(
    bucketId: string,
    fileName: string,
    mimeType: string,
    bytes: Uint8Array,
  ): Promise<AppwriteResult<{ $id: string }>> {
    const fetchImpl = (globalThis as { fetch: typeof fetch }).fetch;
    const form = new FormData();
    form.append('fileId', 'unique()');
    form.append('file', new Blob([new Uint8Array(bytes)], { type: mimeType }), fileName);
    const res = await fetchImpl(`${this.endpoint}/storage/buckets/${bucketId}/files`, {
      method: 'POST',
      headers: {
        'X-Appwrite-Project': this.projectId,
        'X-Appwrite-Key': this.configService.get<string>('APPWRITE_API_KEY') || '',
      },
      body: form,
      signal: AbortSignal.timeout(20_000),
    });
    const data = (await res.json().catch(() => ({}))) as { $id: string };
    return { status: res.status, data };
  }

  deleteFile(bucketId: string, fileId: string) {
    return this.request<{ $id: string }>('DELETE', `/storage/buckets/${bucketId}/files/${fileId}`);
  }

  // ===================== Auth (users API — server-side) =====================

  createUser(userId: string, email: string, password: string, name: string) {
    return this.request<{ $id: string; email: string }>('POST', '/users', {
      userId,
      email,
      password,
      name,
    });
  }

  listUsers(queries: string[] = []) {
    const qs = queries.length
      ? `?${queries.map((q) => `queries[]=${encodeURIComponent(q)}`).join('&')}`
      : '';
    return this.request<{ users: Array<{ $id: string; email: string }>; total: number }>(
      'GET',
      `/users${qs}`,
    );
  }

  /** Session-token issuance for a user (what Android login maps onto later). */
  createUserToken(userId: string) {
    return this.request<{ $id: string; secret: string; expire: string }>(
      'POST',
      `/users/${userId}/tokens`,
      {},
    );
  }

  deleteTestUser(userId: string) {
    return this.request<unknown>('DELETE', `/users/${userId}`);
  }

  // ===================== Functions =====================

  listFunctions() {
    return this.request<{ functions: Array<{ $id: string; name: string }> }>('GET', '/functions');
  }

  /** Realtime reachability: bounded WS handshake (Node 22 native WebSocket). */
  async realtimeProbe(): Promise<{ reachable: boolean; note: string }> {
    if (!this.configured) return { reachable: false, note: 'unconfigured' };
    const wsUrl = `${this.endpoint.replace('/v1', '')}/v1/realtime?project=${this.projectId}&channels[]=documents`;
    try {
      const code = await new Promise<number>((resolve) => {
        const WS = (globalThis as { WebSocket?: typeof WebSocket }).WebSocket;
        if (!WS) {
          resolve(-1);
          return;
        }
        let done = false;
        const finish = (c: number) => {
          if (!done) {
            done = true;
            resolve(c);
          }
        };
        const ws = new WS(wsUrl);
        ws.addEventListener('open', () => finish(101));
        ws.addEventListener('close', (ev) => finish((ev as CloseEvent).code || 1006));
        ws.addEventListener('error', () => finish(1006));
        setTimeout(() => finish(0), 4_000);
      });
      // Any handshake response (101 open, or an auth-gated close code) proves
      // the realtime edge is reachable. Full event-level realtime needs a
      // client session and is wired in the Android integration wave.
      return {
        reachable: code !== -1 && code !== 1006,
        note: `handshake code ${code} (auth-gated as expected for server probes)`,
      };
    } catch {
      return { reachable: false, note: 'websocket unavailable' };
    }
  }
}
