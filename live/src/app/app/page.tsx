'use client';

import { useEffect, useMemo, useState } from 'react';
import {
  Phone,
  Video,
  Sparkles,
  Users,
  MessageSquare,
  Clock,
  Radio,
  ArrowLeft,
  TrendingUp,
  Bell,
  Check,
  X,
} from 'lucide-react';
import { apiClient, timeAgo, type CallRecord } from '@/lib/client';
import { useApp } from '@/components/AppShell';
import { Avatar, Sparkline, Empty, Spinner } from '@/components/ui';
import HolographicPresence from '@/components/Presence';

export default function HomePage() {
  const { me, counts, contacts, startCall, setScreen, openChat, reload } = useApp();
  const [stats, setStats] = useState<{
    totals: { friends: number; messages: number; callMinutes: number; calls: number; missed: number };
    week: { day: string; calls: number; messages: number }[];
  } | null>(null);
  const [recent, setRecent] = useState<CallRecord[]>([]);
  const [pending, setPending] = useState<{ friendshipId: string; displayName: string; username: string }[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let alive = true;
    Promise.all([
      apiClient.stats().catch(() => null),
      apiClient.callHistory().catch(() => ({ calls: [] })),
      apiClient.contacts().catch(() => ({ contacts: [], pending: [] })),
    ]).then(([s, h, c]) => {
      if (!alive) return;
      setStats(s);
      setRecent(h.calls.slice(0, 4));
      setPending(c.pending);
      setLoading(false);
    });
    return () => {
      alive = false;
    };
  }, []);

  const online = contacts.filter((c) => c.online);
  const suggested = useMemo(
    () => contacts.filter((c) => !c.online).slice(0, 3),
    [contacts],
  );

  const respond = async (friendshipId: string, accept: boolean) => {
    try {
      await apiClient.contactAction({ action: accept ? 'accept' : 'reject', friendshipId });
      setPending((p) => p.filter((x) => x.friendshipId !== friendshipId));
      await reload();
    } catch {
      /* notice handled elsewhere */
    }
  };

  return (
    <div className="mx-auto max-w-[1180px] space-y-4">
      {/* hero */}
      <section className="card relative overflow-hidden">
        <div className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_600px_300px_at_15%_0%,rgba(143,118,255,.2),transparent_65%)]" />
        <div className="relative grid gap-4 p-5 sm:grid-cols-[1fr_260px] sm:items-center">
          <div>
            <p className="flex items-center gap-1.5 text-[10px] font-bold uppercase tracking-[.16em] text-violet-400">
              <span className="h-px w-5 bg-gradient-to-l from-violet-500 to-transparent" />
              مساحتك على HOLOCALL
            </p>
            <h1 className="mt-1.5 font-display text-[26px] font-bold leading-tight">
              أهلًا بعودتك، <span className="text-violet-400">{me?.displayName?.split(' ')[0]}</span>
            </h1>
            <p className="mt-1.5 max-w-md text-[12px] leading-6 text-dim-400">
              {online.length > 0
                ? `${online.length} من أصدقائك متصل الآن — يمكنك بدء مكالمة حضور ثلاثي الأبعاد فورًا.`
                : 'كل أصدقائك غير متصلين حاليًا. يمكنك تجربة رفيق ذكاء اصطناعي الآن، أو دعوة صديق.'}
            </p>
            <div className="mt-4 flex flex-wrap gap-2">
              <button
                onClick={() => setScreen('contacts')}
                className="btn btn-primary"
              >
                <Phone size={15} /> ابدأ مكالمة
              </button>
              <button onClick={() => setScreen('companions')} className="btn btn-ghost">
                <Sparkles size={15} /> جرّب حضورًا ذكيًا
              </button>
            </div>
          </div>
          <HolographicPresence
            className="h-[190px] w-full sm:h-[210px]"
            label={me?.displayName}
            sublabel="حضورك الرقمي · معاينة حية"
            level={0.2}
            seed={me?.id || 'me'}
          />
        </div>
      </section>

      {/* metrics */}
      <section className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        {[
          { icon: <Users size={16} />, label: 'جهات الاتصال', value: counts.friends, hint: `${online.length} متصل الآن` },
          { icon: <MessageSquare size={16} />, label: 'رسائل غير مقروءة', value: counts.unread, hint: counts.unread ? 'افتح المحادثات' : 'لا جديد' },
          { icon: <Clock size={16} />, label: 'دقائق المكالمات', value: stats?.totals.callMinutes ?? 0, hint: 'إجمالي فعلي' },
          { icon: <TrendingUp size={16} />, label: 'مكالمات فائتة', value: counts.missed, hint: counts.missed ? 'تحتاج متابعة' : 'كل شيء تمام' },
        ].map((m) => (
          <div key={m.label} className="card flex items-center gap-3 p-3.5">
            <span className="grid h-10 w-10 place-items-center rounded-xl border border-violet-500/15 bg-gradient-to-br from-[#2a2548] to-[#1c1936] text-violet-400">
              {m.icon}
            </span>
            <div className="min-w-0">
              <p className="text-[10px] text-dim-500">{m.label}</p>
              <p className="font-display text-[19px] font-bold leading-tight">{m.value}</p>
              <p className="truncate text-[9.5px] text-dim-600">{m.hint}</p>
            </div>
          </div>
        ))}
      </section>

      <div className="grid gap-4 lg:grid-cols-[1.35fr_1fr]">
        {/* online now */}
        <section className="card p-4">
          <div className="mb-3 flex items-center justify-between">
            <div>
              <p className="text-[10px] font-bold uppercase tracking-[.14em] text-violet-400">متصل الآن</p>
              <h2 className="font-display text-[16px] font-bold">من يمكنك الاتصال به</h2>
            </div>
            <button onClick={() => setScreen('contacts')} className="text-[11px] text-violet-400 hover:underline">
              الكل ←
            </button>
          </div>

          {loading ? (
            <Spinner />
          ) : contacts.length === 0 ? (
            <Empty
              icon={<Users size={26} />}
              title="لا جهات اتصال بعد"
              hint="ابحث عن صديق باسم المستخدم وأرسل طلب صداقة لتبدأ المكالمات."
              action={
                <button onClick={() => setScreen('contacts')} className="btn btn-primary mt-2 text-[12px]">
                  ابحث عن أصدقاء
                </button>
              }
            />
          ) : (
            <div className="grid gap-2">
              {[...online, ...suggested].slice(0, 5).map((c) => (
                <div
                  key={c.id}
                  className="flex items-center gap-3 rounded-xl border border-line-soft bg-ink-850/70 p-2.5 transition hover:border-line"
                >
                  <Avatar name={c.displayName} size={38} online={c.online} />
                  <button onClick={() => openChat(c.id)} className="min-w-0 flex-1 text-right">
                    <p className="truncate text-[12.5px] font-semibold">{c.displayName}</p>
                    <p className="truncate text-[10px] text-dim-500">
                      @{c.username} · {c.online ? 'متصل الآن' : timeAgo(c.lastSeenAt)}
                    </p>
                  </button>
                  <div className="flex gap-1.5">
                    <button
                      onClick={() => startCall(c, 'AUDIO')}
                      className="grid h-8 w-8 place-items-center rounded-lg border border-line bg-ink-800 text-dim-300 hover:border-mint-400/40 hover:text-mint-400"
                      title="مكالمة صوتية"
                    >
                      <Phone size={14} />
                    </button>
                    <button
                      onClick={() => startCall(c, 'VIDEO')}
                      className="grid h-8 w-8 place-items-center rounded-lg border border-line bg-ink-800 text-dim-300 hover:border-ice-400/40 hover:text-ice-400"
                      title="مكالمة فيديو"
                    >
                      <Video size={14} />
                    </button>
                    <button
                      onClick={() => startCall(c, 'HOLOGRAM')}
                      className="grid h-8 w-8 place-items-center rounded-lg border border-violet-500/40 bg-violet-600/20 text-violet-400 hover:bg-violet-600/30"
                      title="حضور ثلاثي الأبعاد"
                    >
                      <Sparkles size={14} />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>

        <div className="space-y-4">
          {/* requests */}
          {pending.length > 0 && (
            <section className="card p-4">
              <h2 className="mb-2.5 flex items-center gap-1.5 text-[13px] font-bold">
                <Bell size={14} className="text-amber-300" /> طلبات صداقة ({pending.length})
              </h2>
              <div className="grid gap-2">
                {pending.map((p) => (
                  <div key={p.friendshipId} className="flex items-center gap-2.5 rounded-lg bg-ink-850 p-2">
                    <Avatar name={p.displayName} size={32} />
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-[12px] font-semibold">{p.displayName}</p>
                      <p className="text-[10px] text-dim-500">@{p.username}</p>
                    </div>
                    <button
                      onClick={() => respond(p.friendshipId, true)}
                      className="grid h-7 w-7 place-items-center rounded-md bg-mint-400/15 text-mint-400"
                      title="قبول"
                    >
                      <Check size={13} />
                    </button>
                    <button
                      onClick={() => respond(p.friendshipId, false)}
                      className="grid h-7 w-7 place-items-center rounded-md bg-rose-500/15 text-rose-400"
                      title="رفض"
                    >
                      <X size={13} />
                    </button>
                  </div>
                ))}
              </div>
            </section>
          )}

          {/* activity */}
          <section className="card p-4">
            <div className="mb-2 flex items-center justify-between">
              <h2 className="text-[13px] font-bold">نشاط آخر 7 أيام</h2>
              <span className="chip">{stats?.totals.calls ?? 0} مكالمة</span>
            </div>
            <Sparkline values={(stats?.week || []).map((w) => w.messages)} color="#8f76ff" />
            <div className="mt-1 flex justify-between text-[9px] text-dim-600">
              {(stats?.week || []).map((w) => (
                <span key={w.day}>{new Date(w.day).toLocaleDateString('ar', { weekday: 'narrow' })}</span>
              ))}
            </div>
            <div className="mt-3 grid gap-1.5 border-t border-line-soft pt-3">
              {recent.length === 0 ? (
                <p className="py-3 text-center text-[11px] text-dim-500">لا مكالمات بعد — ابدأ أول واحدة</p>
              ) : (
                recent.map((c) => (
                  <button
                    key={c.id}
                    onClick={() => setScreen('history')}
                    className="flex items-center gap-2 rounded-lg px-1 py-1.5 text-right hover:bg-white/[.03]"
                  >
                    <span
                      className={`grid h-7 w-7 place-items-center rounded-lg ${
                        c.status === 'MISSED'
                          ? 'bg-rose-500/15 text-rose-400'
                          : c.direction === 'outgoing'
                            ? 'bg-mint-400/15 text-mint-400'
                            : 'bg-ice-500/15 text-ice-400'
                      }`}
                    >
                      {c.callType === 'HOLOGRAM' ? <Sparkles size={12} /> : c.callType === 'VIDEO' ? <Video size={12} /> : <Phone size={12} />}
                    </span>
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-[11.5px] font-semibold">{c.peer.displayName}</span>
                      <span className="block text-[9.5px] text-dim-500">
                        {c.status === 'MISSED' ? 'فائتة' : c.direction === 'outgoing' ? 'صادرة' : 'واردة'} · {timeAgo(c.createdAt)}
                      </span>
                    </span>
                    <ArrowLeft size={12} className="text-dim-600" />
                  </button>
                ))
              )}
            </div>
          </section>
        </div>
      </div>

      {/* companions teaser */}
      <section className="card flex flex-col items-start justify-between gap-3 p-4 sm:flex-row sm:items-center">
        <div className="flex items-center gap-3">
          <span className="grid h-11 w-11 place-items-center rounded-xl bg-gradient-to-br from-violet-600/30 to-ice-500/20 text-violet-400">
            <Radio size={19} />
          </span>
          <div>
            <p className="text-[13px] font-bold">ثلاثة رفاق بحضور ثلاثي الأبعاد</p>
            <p className="text-[11px] text-dim-500">
              NOVA وATLAS وLUMI — محادثة حقيقية مع صوت وحضور متحرك، جاهزة الآن.
            </p>
          </div>
        </div>
        <button onClick={() => setScreen('companions')} className="btn btn-ghost text-[12px]">
          افتح الرفاق <ArrowLeft size={14} />
        </button>
      </section>
    </div>
  );
}
