import { NextResponse } from 'next/server';
import { fail, requireSession, body, ApiError } from '@/lib/api';
import { findPersona, localReply, type PersonaId } from '@/lib/personas';

type Turn = { role: 'user' | 'assistant'; text: string };

/**
 * One reply from an AI companion.
 *
 * Gemini is used when GEMINI_API_KEY is present and reachable; otherwise the
 * local persona engine answers. The response always states which engine spoke,
 * so the UI never pretends a canned line came from a cloud model.
 */
export async function POST(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;

    const input = await body<{ personaId?: string; messages?: Turn[]; language?: string }>(req);
    const persona = findPersona(input.personaId);
    if (!persona) throw new ApiError(400, 'BAD_PERSONA', 'الشخصية غير معروفة');

    const turns = (input.messages || [])
      .filter((t) => t && (t.role === 'user' || t.role === 'assistant') && typeof t.text === 'string')
      .slice(-12)
      .map((t) => ({ role: t.role, text: t.text.slice(0, 2000) }));
    const lastUser = [...turns].reverse().find((t) => t.role === 'user')?.text || '';
    if (!lastUser.trim()) throw new ApiError(400, 'EMPTY', 'اكتب رسالة أولًا');

    const language: 'ar' | 'en' = input.language === 'en' ? 'en' : 'ar';
    const started = Date.now();

    const key = process.env.GEMINI_API_KEY;
    if (key) {
      const remote = await askGemini(key, persona.systemPrompt, turns, language);
      if (remote) {
        return NextResponse.json({
          reply: remote,
          provider: 'gemini',
          personaId: persona.id,
          personaName: persona.name,
          latencyMs: Date.now() - started,
        });
      }
    }

    return NextResponse.json({
      reply: localReply(persona.id as PersonaId, turns, language),
      provider: key ? 'local-fallback' : 'local-demo',
      personaId: persona.id,
      personaName: persona.name,
      note: key
        ? 'تعذّر الوصول إلى مزوّد الذكاء — أجبنا محليًا'
        : 'GEMINI_API_KEY غير مهيّأ على الخادم — وضع محلي',
      latencyMs: Date.now() - started,
    });
  } catch (e) {
    return fail(e);
  }
}

async function askGemini(
  key: string,
  systemPrompt: string,
  turns: Turn[],
  language: 'ar' | 'en',
): Promise<string | null> {
  const models = ['gemini-2.0-flash', 'gemini-1.5-flash'];
  const contents = turns.map((t) => ({
    role: t.role === 'assistant' ? 'model' : 'user',
    parts: [{ text: t.text }],
  }));
  const payload = {
    systemInstruction: {
      parts: [
        {
          text: `${systemPrompt}\nReply in ${language === 'ar' ? 'Arabic' : 'English'}. Plain text only.`,
        },
      ],
    },
    contents,
    generationConfig: { temperature: 0.8, maxOutputTokens: 300 },
  };

  for (const model of models) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 9000);
    try {
      const res = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${key}`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(payload),
          signal: controller.signal,
        },
      );
      if (!res.ok) continue;
      const data = (await res.json()) as {
        candidates?: { content?: { parts?: { text?: string }[] } }[];
      };
      const text = (data.candidates?.[0]?.content?.parts || [])
        .map((p) => p.text || '')
        .join(' ')
        .replace(/[*_`#>]/g, '')
        .trim();
      if (text) return text.slice(0, 1200);
    } catch {
      /* try the next model */
    } finally {
      clearTimeout(timer);
    }
  }
  return null;
}
