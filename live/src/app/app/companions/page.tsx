'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Send, Volume2, VolumeX, Sparkles, Loader2, RotateCcw, Cpu, Info } from 'lucide-react';
import { apiClient } from '@/lib/client';
import { PERSONAS, type Persona } from '@/lib/personas';
import HolographicPresence from '@/components/Presence';
import { useApp } from '@/components/AppShell';

type Turn = { role: 'user' | 'assistant'; text: string; provider?: string };

export default function CompanionsPage() {
  const { notice } = useApp();
  const [personaId, setPersonaId] = useState<string>('nova');
  const persona = useMemo(() => PERSONAS.find((p) => p.id === personaId)!, [personaId]);
  const [turns, setTurns] = useState<Turn[]>([]);
  const [draft, setDraft] = useState('');
  const [thinking, setThinking] = useState(false);
  const [speak, setSpeak] = useState(true);
  const [speaking, setSpeaking] = useState(false);
  const [provider, setProvider] = useState<string | null>(null);
  const bottomRef = useRef<HTMLDivElement | null>(null);
  const busy = useRef(false);

  const reset = useCallback(
    (p: Persona) => {
      setTurns([{ role: 'assistant', text: p.greeting.ar }]);
      setProvider(null);
    },
    [],
  );

  useEffect(() => {
    const p = PERSONAS.find((x) => x.id === personaId)!;
    reset(p);
    window.speechSynthesis?.cancel();
  }, [personaId, reset]);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [turns.length, thinking]);

  const say = (text: string) => {
    if (!('speechSynthesis' in window)) return;
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text.replace(/[*_`#>]/g, ''));
    utter.lang = persona.language === 'ar' ? 'ar-SA' : 'en-US';
    utter.rate = 0.98;
    utter.pitch = persona.id === 'atlas' ? 0.9 : 1.08;
    const voices = window.speechSynthesis.getVoices();
    const match = voices.find((v) => v.lang.startsWith(persona.language === 'ar' ? 'ar' : 'en'));
    if (match) utter.voice = match;
    utter.onstart = () => setSpeaking(true);
    utter.onend = () => setSpeaking(false);
    utter.onerror = () => setSpeaking(false);
    window.speechSynthesis.speak(utter);
  };

  const send = async () => {
    const text = draft.trim();
    if (!text || busy.current) return;
    busy.current = true;
    const history: Turn[] = [...turns, { role: 'user', text }];
    setTurns(history);
    setDraft('');
    setThinking(true);
    try {
      const res = await apiClient.aiChat(
        persona.id,
        history.map((t) => ({ role: t.role, text: t.text })),
        'ar',
      );
      setTurns((t) => [...t, { role: 'assistant', text: res.reply, provider: res.provider }]);
      setProvider(res.provider);
      if (speak) say(res.reply);
    } catch (e) {
      notice.error((e as Error).message);
      setTurns((t) => [
        ...t,
        { role: 'assistant', text: 'تعذّر الوصول للرد الآن — أعد المحاولة.', provider: 'error' },
      ]);
    } finally {
      setThinking(false);
      busy.current = false;
    }
  };

  const providerLabel = useMemo(() => {
    if (!provider) return null;
    if (provider === 'gemini') return { text: 'Gemini مباشر', tone: 'chip-live' };
    if (provider === 'local-fallback') return { text: 'وضع محلي — المزوّد غير متاح', tone: 'chip-warn' };
    return { text: 'وضع محلي (بدون مفتاح AI)', tone: 'chip-warn' };
  }, [provider]);

  return (
    <div className="mx-auto max-w-[1180px] space-y-3">
      <header className="flex flex-wrap items-end justify-between gap-2">
        <div>
          <p className="text-[10px] font-bold uppercase tracking-[.16em] text-violet-400">حضور ذكي</p>
          <h1 className="font-display text-[24px] font-bold">الرفاق الرقميون</h1>
          <p className="text-[11.5px] text-dim-500">
            ثلاث شخصيات بحضور ثلاثي الأبعاد يتفاعل مع صوتها — محادثة حقيقية، بلا تمثيل لإنسان.
          </p>
        </div>
        <div className="flex gap-1.5">
          {PERSONAS.map((p) => (
            <button
              key={p.id}
              onClick={() => setPersonaId(p.id)}
              className={`rounded-xl border px-3 py-1.5 text-[11.5px] font-bold transition ${
                personaId === p.id ? 'border-violet-500/50 bg-violet-600/20 text-violet-400' : 'border-line bg-ink-800 text-dim-400'
              }`}
              style={personaId === p.id ? { boxShadow: `0 0 20px ${p.accent}33` } : undefined}
            >
              {p.name}
            </button>
          ))}
        </div>
      </header>

      <div className="grid gap-3 lg:grid-cols-[1fr_400px]">
        {/* presence + provider */}
        <section className="card overflow-hidden">
          <HolographicPresence
            className="h-[300px] w-full sm:h-[380px]"
            level={speaking ? 0.62 : thinking ? 0.18 : 0.12}
            talking={speaking}
            color={persona.accent}
            color2={persona.accent2}
            seed={persona.id}
            label={`${persona.name} · ${persona.tagline.ar}`}
            sublabel={`شخصية ذكاء اصطناعي — ${speaking ? 'تتحدث الآن' : 'بانتظار رسالتك'}`}
          />
          <div className="flex flex-wrap items-center justify-between gap-2 border-t border-line-soft p-3">
            <div className="flex items-center gap-1.5">
              {providerLabel && <span className={`chip ${providerLabel.tone}`}>{providerLabel.text}</span>}
              <span className="chip">
                <Cpu size={10} /> {persona.language === 'ar' ? 'يتحدث العربية' : 'English'}
              </span>
            </div>
            <div className="flex items-center gap-1.5">
              <button
                onClick={() => setSpeak((s) => !s)}
                className={`btn !px-2.5 !py-1.5 text-[11px] ${speak ? 'btn-mint' : 'btn-ghost'}`}
                title="تشغيل الصوت"
              >
                {speak ? <Volume2 size={13} /> : <VolumeX size={13} />} {speak ? 'الصوت مفعّل' : 'صامت'}
              </button>
              <button onClick={() => reset(persona)} className="btn btn-ghost !px-2.5 !py-1.5 text-[11px]">
                <RotateCcw size={13} /> إعادة
              </button>
            </div>
          </div>
        </section>

        {/* chat */}
        <section className="card flex h-[520px] flex-col overflow-hidden">
          <div className="flex items-center gap-2 border-b border-line-soft p-3">
            <span className="grid h-8 w-8 place-items-center rounded-lg" style={{ background: `${persona.accent}22`, color: persona.accent }}>
              <Sparkles size={15} />
            </span>
            <div>
              <p className="text-[12.5px] font-bold">{persona.name}</p>
              <p className="text-[10px] text-dim-500">{persona.tagline.ar}</p>
            </div>
          </div>

          <div className="flex-1 space-y-2 overflow-y-auto p-3">
            {turns.map((t, i) => (
              <div key={i} className={`flex ${t.role === 'user' ? 'justify-start' : 'justify-end'}`}>
                <div
                  className={`max-w-[85%] rounded-2xl px-3.5 py-2 text-[12.5px] leading-6 ${
                    t.role === 'user'
                      ? 'rounded-bl-md bg-violet-600/85 text-white'
                      : 'rounded-br-md border border-line-soft bg-ink-800 text-dim-300'
                  }`}
                >
                  {t.text}
                  {t.role === 'assistant' && i > 0 && (
                    <button
                      onClick={() => say(t.text)}
                      className="mt-1 flex items-center gap-1 text-[9.5px] text-dim-500 hover:text-violet-400"
                    >
                      <Volume2 size={10} /> استمع
                    </button>
                  )}
                </div>
              </div>
            ))}
            {thinking && (
              <div className="flex justify-end">
                <div className="flex items-center gap-1.5 rounded-2xl rounded-br-md border border-line-soft bg-ink-800 px-3 py-2 text-[11px] text-dim-400">
                  <Loader2 size={12} className="animate-spin" /> {persona.name} يفكّر…
                </div>
              </div>
            )}
            <div ref={bottomRef} />
          </div>

          <div className="border-t border-line-soft p-2.5">
            <div className="flex items-center gap-1.5">
              <input
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                onKeyDown={(e) => e.key === 'Enter' && send()}
                placeholder={`اكتب لـ ${persona.name}…`}
                className="field"
                maxLength={1000}
              />
              <button onClick={send} disabled={thinking || !draft.trim()} className="btn btn-primary !px-3.5">
                <Send size={16} />
              </button>
            </div>
            <p className="mt-1.5 flex items-center gap-1 text-[9px] text-dim-600">
              <Info size={9} /> شخصية اصطناعية — لا تمثل إنسانًا حقيقيًا، ولا تحتفظ بمحادثاتك.
            </p>
          </div>
        </section>
      </div>
    </div>
  );
}
