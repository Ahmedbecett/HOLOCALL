'use client';

import { useEffect, useState } from 'react';
import { useRouter } from 'next/navigation';
import {
  ArrowLeft,
  ShieldCheck,
  Sparkles,
  Radio,
  Users,
  MessageSquare,
  Zap,
  Check,
  Eye,
  EyeOff,
  Loader2,
  KeyRound,
} from 'lucide-react';
import { apiClient, tokens } from '@/lib/client';
import HolographicPresence from '@/components/Presence';

type Health = Record<string, unknown> | null;

export default function Landing() {
  const router = useRouter();
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [username, setUsername] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [showPw, setShowPw] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [health, setHealth] = useState<Health>(null);

  useEffect(() => {
    if (tokens.access) router.replace('/app');
  }, [router]);

  useEffect(() => {
    apiClient
      .health()
      .then(setHealth)
      .catch(() => setHealth({ status: 'degraded' }));
  }, []);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    setBusy(true);
    try {
      const data =
        mode === 'login'
          ? await apiClient.login(email, password)
          : await apiClient.register({
              username: username.trim().toLowerCase(),
              email,
              password,
              displayName: displayName.trim() || undefined,
            });
      tokens.save(data);
      router.replace('/app');
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const fillDemo = () => {
    setMode('login');
    setEmail(process.env.NEXT_PUBLIC_DEMO_EMAIL || '');
    setPassword('');
  };

  const dbOk = health?.database === 'connected';
  const aiOk = health?.ai === 'configured';

  return (
    <div className="min-h-screen lg:grid lg:grid-cols-[1.05fr_.95fr]">
      {/* ---------------------------- brand side ---------------------------- */}
      <section className="relative flex min-h-[52vh] flex-col justify-between overflow-hidden px-6 py-8 lg:min-h-screen lg:px-12 lg:py-10">
        <div className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_700px_500px_at_20%_0%,rgba(143,118,255,.22),transparent_60%),radial-gradient(ellipse_600px_400px_at_90%_80%,rgba(79,210,234,.12),transparent_55%)]" />
        <div className="relative flex items-center gap-3">
          <img
            src="/icons/holocall-icon.png"
            alt="HOLOCALL"
            className="h-11 w-11 rounded-xl object-cover shadow-[0_0_0_1px_rgba(143,118,255,.35),0_8px_26px_rgba(107,93,255,.35)]"
          />
          <div>
            <p className="font-display text-[19px] font-bold tracking-wide">
              HOLO<span className="text-violet-400">CALL</span>
            </p>
            <p className="text-[10.5px] text-dim-500">حضور حقيقي، الآن — النسخة 2.0</p>
          </div>
        </div>

        <div className="relative my-6 grid gap-6 lg:grid-cols-[1fr_320px] lg:items-center">
          <div>
            <span className="chip chip-violet">
              <Radio size={11} className="pulse-dot" /> يعمل فعليًا الآن
            </span>
            <h1 className="mt-4 font-display text-[34px] font-bold leading-[1.15] tracking-tight sm:text-[42px]">
              اِجعل من تحب
              <br />
              <span className="bg-gradient-to-l from-violet-400 via-violet-400 to-ice-400 bg-clip-text text-transparent">
                حاضرًا أمامك
              </span>
            </h1>
            <p className="mt-3 max-w-md text-[13px] leading-6 text-dim-300">
              مكالمات هولوغرافية ثلاثية الأبعاد تُدار داخل المتصفح: صوت وفيديو مباشر بين الجهازين بنظام
              WebRTC، حضور مجسّم يتحرك مع صوت الطرف الآخر، ورفاق ذكاء اصطناعي بحضور خاص بهم.
            </p>

            <div className="mt-5 flex flex-wrap gap-2">
              <span className="chip chip-live">
                <Zap size={11} /> WebRTC مباشر
              </span>
              <span className="chip">
                <Users size={11} /> جهات اتصال حقيقية
              </span>
              <span className="chip">
                <MessageSquare size={11} /> محادثات فورية
              </span>
              <span className="chip">
                <Sparkles size={11} /> NOVA · ATLAS · LUMI
              </span>
              <span className="chip">
                <ShieldCheck size={11} /> Argon2id + JWT
              </span>
            </div>
          </div>

          <div className="hidden lg:block">
            <HolographicPresence
              className="h-[330px] w-full"
              label="حضور ثلاثي الأبعاد"
              sublabel="رسم حقيقي بالشيدر — يتفاعل مع الصوت"
              level={0.25}
              color="#8f76ff"
              color2="#4fd2ea"
              seed="landing"
            />
          </div>
        </div>

        <div className="relative flex flex-wrap items-center gap-x-5 gap-y-2 text-[10.5px] text-dim-500">
          <span className="flex items-center gap-1.5">
            <span className={`h-1.5 w-1.5 rounded-full ${dbOk ? 'bg-mint-400' : 'bg-amber-400'}`} />
            قاعدة البيانات: {dbOk ? 'متصلة' : 'غير متاحة'}
          </span>
          <span className="flex items-center gap-1.5">
            <span className={`h-1.5 w-1.5 rounded-full ${aiOk ? 'bg-mint-400' : 'bg-amber-400'}`} />
            الذكاء الاصطناعي: {aiOk ? 'Gemini مهيّأ' : 'وضع محلي'}
          </span>
          <span className="flex items-center gap-1.5">
            <span className="h-1.5 w-1.5 rounded-full bg-mint-400" />
            خادم الإشارات: جاهز
          </span>
        </div>
      </section>

      {/* ---------------------------- auth side ---------------------------- */}
      <section className="relative flex items-center justify-center px-5 pb-10 lg:border-r lg:border-white/[.06] lg:bg-ink-900/40 lg:px-10 lg:py-10">
        <div className="w-full max-w-[400px]">
          <div className="card p-6">
            <div className="mb-5 flex rounded-xl border border-line bg-ink-900/80 p-1">
              {(['login', 'register'] as const).map((m) => (
                <button
                  key={m}
                  onClick={() => {
                    setMode(m);
                    setError('');
                  }}
                  className={`flex-1 rounded-lg py-2 text-[12px] font-bold transition ${
                    mode === m
                      ? 'bg-violet-600/20 text-violet-400 shadow-[inset_0_0_0_1px_rgba(143,118,255,.35)]'
                      : 'text-dim-500 hover:text-dim-300'
                  }`}
                >
                  {m === 'login' ? 'تسجيل الدخول' : 'حساب جديد'}
                </button>
              ))}
            </div>

            <form onSubmit={submit} className="grid gap-3">
              {mode === 'register' && (
                <>
                  <div>
                    <label className="label">الاسم المعروض</label>
                    <input
                      className="field"
                      value={displayName}
                      onChange={(e) => setDisplayName(e.target.value)}
                      placeholder="مثال: أحمد"
                      maxLength={60}
                    />
                  </div>
                  <div>
                    <label className="label">اسم المستخدم *</label>
                    <input
                      className="field"
                      value={username}
                      onChange={(e) => setUsername(e.target.value.toLowerCase())}
                      placeholder="ahmed_95"
                      required
                      minLength={3}
                      maxLength={30}
                      pattern="[a-z0-9_]+"
                      dir="ltr"
                    />
                    <p className="mt-1 text-[10px] text-dim-600">حروف إنجليزية صغيرة وأرقام و _ فقط</p>
                  </div>
                </>
              )}

              <div>
                <label className="label">البريد الإلكتروني *</label>
                <input
                  className="field"
                  type="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="you@example.com"
                  required
                  dir="ltr"
                  autoComplete="email"
                />
              </div>

              <div>
                <label className="label">كلمة المرور *</label>
                <div className="relative">
                  <input
                    className="field pl-10"
                    type={showPw ? 'text' : 'password'}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="8 أحرف على الأقل، حرف كبير ورقم"
                    required
                    minLength={8}
                    dir="ltr"
                    autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
                  />
                  <button
                    type="button"
                    onClick={() => setShowPw((v) => !v)}
                    className="absolute left-2 top-1/2 -translate-y-1/2 p-1.5 text-dim-500 hover:text-white"
                    aria-label="إظهار كلمة المرور"
                  >
                    {showPw ? <EyeOff size={15} /> : <Eye size={15} />}
                  </button>
                </div>
              </div>

              {error && (
                <div className="rounded-lg border border-rose-400/30 bg-rose-500/10 px-3 py-2 text-[11.5px] leading-5 text-rose-200">
                  {error}
                </div>
              )}

              <button type="submit" disabled={busy} className="btn btn-primary mt-1 w-full !py-3">
                {busy ? (
                  <Loader2 size={16} className="animate-spin" />
                ) : (
                  <ArrowLeft size={16} />
                )}
                {mode === 'login' ? 'ادخل إلى HOLOCALL' : 'أنشئ حسابي'}
              </button>
            </form>

            {mode === 'login' && process.env.NEXT_PUBLIC_DEMO_EMAIL && (
              <button
                onClick={fillDemo}
                className="mt-3 flex w-full items-center justify-center gap-1.5 text-[11px] text-dim-500 hover:text-violet-400"
              >
                <KeyRound size={12} /> استخدم حساب العرض
              </button>
            )}

            <div className="mt-5 grid gap-1.5 border-t border-line-soft pt-4 text-[10.5px] text-dim-500">
              <p className="flex items-center gap-1.5">
                <Check size={11} className="text-mint-400" /> كلمة المرور تُخزَّن بـ Argon2id، لا تُرسَل أبدًا كنص.
              </p>
              <p className="flex items-center gap-1.5">
                <Check size={11} className="text-mint-400" /> المكالمات مشفّرة DTLS-SRTP بين الجهازين.
              </p>
              <p className="flex items-center gap-1.5">
                <Check size={11} className="text-mint-400" /> لا مجسّم لأي شخص دون موافقته.
              </p>
            </div>
          </div>

          <p className="mt-4 text-center text-[10px] leading-5 text-dim-600">
            بالمتابعة أنت توافق على سياسة الخصوصية والموافقة.
            <br />
            HOLOCALL v2.0 — {new Date().getFullYear()}
          </p>
        </div>
      </section>
    </div>
  );
}
