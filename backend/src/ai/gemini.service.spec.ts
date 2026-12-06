import { ConfigService } from '@nestjs/config';
import { GeminiService } from './gemini.service';

function makeGemini(env: Record<string, string | undefined>) {
  const config = {
    get: (key: string, fallback?: string) => (key in env ? env[key] : fallback),
  } as unknown as ConfigService;
  return new GeminiService(config);
}

function mockGeminiResponse(text: string) {
  return {
    ok: true,
    status: 200,
    json: async () => ({
      candidates: [{ content: { parts: [{ text }] } }],
    }),
  };
}

describe('GeminiService', () => {
  const originalFetch = global.fetch;

  afterEach(() => {
    global.fetch = originalFetch;
    jest.restoreAllMocks();
  });

  it('degrades cleanly to null when GEMINI_API_KEY is missing', async () => {
    const service = makeGemini({});
    expect(service.isConfigured).toBe(false);

    await expect(
      service.analyzeAppearancePhotos([{ mimeType: 'image/jpeg', base64: 'AAAA' }]),
    ).resolves.toBeNull();
    await expect(service.customizationFromDescription('casual blue jacket')).resolves.toBeNull();
    await expect(service.generateText('hello')).resolves.toBeNull();
  });

  it('whitelists valid photo-analysis attributes and drops disallowed model values', async () => {
    const modelOutput = JSON.stringify({
      outfit: {
        style: 'TECHWEAR',
        primaryColor: '#1E293B',
        secondaryColor: 'not-a-hex-color',
        shoes: 'JETPACK_BOOTS', // disallowed enum -> dropped
        accessory: 'GLASSES',
      },
      appearance: {
        hairStyle: 'SHORT',
        hairColor: '#2B1B12',
        eyeColor: 'javascript:alert(1)', // disallowed -> dropped
        skinTone: 'TONE_03',
        bodyBuild: 'BUILD_SUPERHERO', // disallowed -> dropped
      },
      pose: { style: 'CONFIDENT' },
      background: { scene: 'NEBULA' },
    });

    global.fetch = jest.fn().mockResolvedValueOnce(mockGeminiResponse(modelOutput)) as any;

    const service = makeGemini({ GEMINI_API_KEY: 'test-key' });
    const res = await service.analyzeAppearancePhotos([
      { mimeType: 'image/jpeg', base64: 'ZmFrZQ==' },
    ]);

    expect(res).toEqual({
      ok: true,
      profile: {
        outfit: {
          style: 'TECHWEAR',
          primaryColor: '#1E293B',
          accessory: 'GLASSES',
        },
        appearance: {
          hairStyle: 'SHORT',
          hairColor: '#2B1B12',
          skinTone: 'TONE_03',
        },
        pose: { style: 'CONFIDENT' },
        background: { scene: 'NEBULA' },
      },
    });
  });

  it('returns { ok: false, reason } when photo analysis flags an unusable image', async () => {
    global.fetch = jest
      .fn()
      .mockResolvedValueOnce(
        mockGeminiResponse('{"error": "No clear human face detected"}'),
      ) as any;

    const service = makeGemini({ GEMINI_API_KEY: 'test-key' });
    const res = await service.analyzeAppearancePhotos([
      { mimeType: 'image/jpeg', base64: 'ZmFrZQ==' },
    ]);

    expect(res).toEqual({ ok: false, reason: 'No clear human face detected' });
  });

  it('parses customizationFromDescription even when wrapped in markdown fences', async () => {
    const wrapped =
      '```json\n{"outfit":{"style":"FORMAL","primaryColor":"#0F172A","accessory":"NONE"},"pose":{"style":"FRIENDLY"},"background":{"scene":"OFFICE"}}\n```';
    global.fetch = jest.fn().mockResolvedValueOnce(mockGeminiResponse(wrapped)) as any;

    const service = makeGemini({ GEMINI_API_KEY: 'test-key' });
    const profile = await service.customizationFromDescription(
      'بدلة رسمية سوداء في مكتب مع ابتسامة ودودة',
    );

    expect(profile).toEqual({
      outfit: { style: 'FORMAL', primaryColor: '#0F172A', accessory: 'NONE' },
      pose: { style: 'FRIENDLY' },
      background: { scene: 'OFFICE' },
    });
  });

  it('falls back to secondary Flash models when primary model returns 404', async () => {
    const fetchMock = jest
      .fn()
      .mockResolvedValueOnce({
        ok: false,
        status: 404,
        text: async () => 'model not found',
      })
      .mockResolvedValueOnce(mockGeminiResponse('Hello from fallback'));
    global.fetch = fetchMock as any;

    const service = makeGemini({
      GEMINI_API_KEY: 'test-key',
      GEMINI_MODEL: 'gemini-flash-latest',
      GEMINI_MODEL_FALLBACKS: 'gemini-2.5-flash,gemini-2.0-flash',
    });

    const reply = await service.generateText('Say hello');
    expect(reply).toBe('Hello from fallback');
    expect(service.modelName).toBe('gemini-2.5-flash');
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('tries a fallback model when the provider returns HTTP 200 with no candidate text', async () => {
    const fetchMock = jest
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({ candidates: [{ finishReason: 'SAFETY' }] }),
      })
      .mockResolvedValueOnce(mockGeminiResponse('Fallback produced a reply'));
    global.fetch = fetchMock as any;

    const service = makeGemini({
      GEMINI_API_KEY: 'test-key',
      GEMINI_MODEL: 'gemini-flash-latest',
      GEMINI_MODEL_FALLBACKS: 'gemini-2.5-flash',
    });

    await expect(service.generateText('Say hello')).resolves.toBe('Fallback produced a reply');
    expect(service.modelName).toBe('gemini-2.5-flash');
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('tries a fallback model after a transient provider 503', async () => {
    const fetchMock = jest
      .fn()
      .mockResolvedValueOnce({
        ok: false,
        status: 503,
        text: async () => 'temporarily unavailable',
      })
      .mockResolvedValueOnce(mockGeminiResponse('Recovered on fallback'));
    global.fetch = fetchMock as any;

    const service = makeGemini({
      GEMINI_API_KEY: 'test-key',
      GEMINI_MODEL: 'gemini-flash-latest',
      GEMINI_MODEL_FALLBACKS: 'gemini-2.5-flash',
    });

    await expect(service.generateText('Say hello')).resolves.toBe('Recovered on fallback');
    expect(service.modelName).toBe('gemini-2.5-flash');
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('stops immediately without retrying fallbacks on HTTP 403 key rejection', async () => {
    const fetchMock = jest.fn().mockResolvedValue({
      ok: false,
      status: 403,
      text: async () => 'API key not valid',
    });
    global.fetch = fetchMock as any;

    const service = makeGemini({
      GEMINI_API_KEY: 'bad-key',
      GEMINI_MODEL: 'gemini-flash-latest',
      GEMINI_MODEL_FALLBACKS: 'gemini-2.5-flash,gemini-2.0-flash',
    });

    const reply = await service.generateText('Say hello');
    expect(reply).toBeNull();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(service.lastFailureReason?.status).toBe(403);
  });
});
