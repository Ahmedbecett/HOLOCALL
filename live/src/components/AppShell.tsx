'use client';

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { useRouter } from 'next/navigation';
import {
  Home,
  Users,
  MessageSquare,
  History,
  Settings,
  Sparkles,
  LogOut,
  Bell,
  Search,
  PhoneCall,
  X,
  Radio,
  UserCircle2,
  LayoutGrid,
} from 'lucide-react';
import { apiClient, tokens, timeAgo, type Contact, type Me } from '@/lib/client';
import { Avatar, Toast, useNotice } from './ui';
import CallStage, { type CallSession } from './CallStage';

export type Screen = 'home' | 'contacts' | 'chats' | 'history' | 'companions' | 'settings' | 'profile';

type AppCtx = {
  me: Me['user'] | null;
  counts: Me['counts'];
  contacts: Contact[];
  reload: () => Promise<void>;
  startCall: (peer: { id: string; displayName: string }, mode: 'HOLOGRAM' | 'VIDEO' | 'AUDIO') => Promise<void>;
  openChat: (peerId: string) => void;
  screen: Screen;
  setScreen: (s: Screen) => void;
  chatPeer: string | null;
  notice: ReturnType<typeof useNotice>;
};

const Ctx = createContext<AppCtx | null>(null);
export const useApp = () => {
  const ctx = useContext(Ctx);
  if (!ctx) throw new Error('useApp outside AppShell');
  return ctx;
};

const NAV: { id: Screen; label: string; icon: React.ReactNode }[] = [
  { id: 'home', label: 'الرئيسية', icon: <Home size={18} /> },
  { id: 'contacts', label: 'جهات الاتصال', icon: <Users size={18} /> },
  { id: 'chats', label: 'المحادثات', icon: <MessageSquare size={18} /> },
  { id: 'companions', label: 'الرفاق', icon: <Sparkles size={18} /> },
  { id: 'history', label: 'المكالمات', icon: <History size={18} /> },
  { id: 'profile', label: 'ملفي', icon: <UserCircle2 size={18} /> },
  { id: 'settings', label: 'الإعدادات', icon: <Settings size={18} /> },
];

export default function AppShell({ children }: { children: React.ReactNode }) {
  const router = useRouter();
  const [me, setMe] = useState<Me['user'] | null>(null);
  const [counts, setCounts] = useState<Me['counts']>({ friends: 0, unread: 0, missed: 0 });
  const [contacts, setContacts] = useState<Contact[]>([]);
  const [ready, setReady] = useState(false);
  const [screen, setScreen] = useState<Screen>('home');
  const [chatPeer, setChatPeer] = useState<string | null>(null);
  const [call, setCall] = useState<CallSession | null>(null);
  const [incoming, setIncoming] = useState<CallSession | null>(null);
  const notice = useNotice();
  const busyCall = useRef(false);
  const dismissedRings = useRef<Set<string>>(new Set());

  const reload = useCallback(async () => {
    try {
      const [meData, contactsData] = await Promise.all([apiClient.me(), apiClient.contacts()]);
      setMe(meData.user);
      setCounts(meData.counts);
      setContacts(contactsData.contacts);
    } catch {
      /* surfaced by the screen that asked */
    }
  }, []);

  useEffect(() => {
    if (!tokens.access) {
      router.replace('/');
      return;
    }
    reload()
      .catch(() => router.replace('/'))
      .finally(() => setReady(true));
  }, [reload, router]);

  // Presence heartbeat: keeps "online" honest for the other side.
  useEffect(() => {
    if (!ready) return;
    const beat = () => apiClient.heartbeat().catch(() => undefined);
    beat();
    const id = setInterval(beat, 45_000);
    const onVisible = () => document.visibilityState === 'visible' && beat();
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      clearInterval(id);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [ready]);

  // Ring watcher: the receiver learns about a call within ~2s, no push needed.
  useEffect(() => {
    if (!ready) return;
    let cancelled = false;
    const poll = async () => {
      if (cancelled || call || incoming) return;
      try {
        const data = await apiClient.incoming();
        if (cancelled || !data.call || call || incoming) return;
        if (dismissedRings.current.has(data.call.callId)) return;
        setIncoming({
          callId: data.call.callId,
          mode: data.call.callType,
          peer: { id: data.call.callerId, displayName: data.call.callerName, username: data.call.callerUsername },
          incoming: true,
        });
      } catch {
        /* stay quiet: polling failure is not a UI event */
      }
    };
    poll();
    const id = setInterval(poll, 2500);
    return () => {
      cancelled = true;
      clearInterval(id);
    };
  }, [ready, call, incoming]);

  const startCall = useCallback(
    async (peer: { id: string; displayName: string }, mode: 'HOLOGRAM' | 'VIDEO' | 'AUDIO') => {
      if (busyCall.current || call) return;
      busyCall.current = true;
      try {
        const res = await apiClient.startCall(peer.id, mode);
        setCall({ callId: res.callId, mode, peer });
      } catch (e) {
        notice.error((e as Error).message || 'تعذّر بدء المكالمة');
      } finally {
        busyCall.current = false;
      }
    },
    [call, notice],
  );

  const openChat = useCallback(
    (peerId: string) => {
      setChatPeer(peerId);
      setScreen('chats');
    },
    [],
  );

  const logout = () => {
    tokens.clear();
    router.replace('/');
  };

  const ctxValue: AppCtx = useMemo(
    () => ({ me, counts, contacts, reload, startCall, openChat, screen, setScreen, chatPeer, notice }),
    [me, counts, contacts, reload, startCall, openChat, screen, chatPeer, notice],
  );

  if (!ready) {
    return (
      <div className="flex min-h-screen items-center justify-center">
        <div className="flex flex-col items-center gap-3">
          <div className="relative flex h-16 w-16 items-center justify-center">
            <span className="ring-pulse absolute inset-0 rounded-full" />
            <img src="/icons/holocall-icon.png" alt="" className="h-12 w-12 rounded-2xl" />
          </div>
          <p className="text-[12px] text-dim-400">جارٍ فتح مساحتك…</p>
        </div>
      </div>
    );
  }

  return (
    <Ctx.Provider value={ctxValue}>
      <div className="min-h-screen md:grid md:grid-cols-[264px_1fr]">
        {/* desktop sidebar */}
        <aside className="sticky top-0 hidden h-screen flex-col border-l border-white/[.06] bg-ink-900/70 px-3 py-5 backdrop-blur-xl md:flex">
          <button onClick={() => setScreen('home')} className="flex items-center gap-2.5 px-2 text-right">
            <img
              src="/icons/holocall-icon.png"
              alt="HOLOCALL"
              className="h-10 w-10 rounded-xl object-cover shadow-[0_0_0_1px_rgba(143,118,255,.35),0_6px_20px_rgba(107,93,255,.3)]"
            />
            <span className="font-display text-[18px] font-bold tracking-wide">
              HOLO<span className="text-violet-400">CALL</span>
              <small className="block font-sans text-[9.5px] font-medium tracking-normal text-dim-500">
                حضور حقيقي، الآن
              </small>
            </span>
          </button>

          <div className="mt-6 flex items-center justify-between px-2 text-[9.5px] font-bold uppercase tracking-[.14em] text-dim-600">
            مساحتك
            <span className="flex items-center gap-1 text-mint-400">
              <Radio size={10} className="pulse-dot" /> مباشر
            </span>
          </div>

          <nav className="mt-2 grid gap-1">
            {NAV.map((item) => {
              const badge =
                item.id === 'chats' ? counts.unread : item.id === 'history' ? counts.missed : 0;
              return (
                <button
                  key={item.id}
                  onClick={() => setScreen(item.id)}
                  className={`group relative flex items-center gap-3 rounded-xl px-3 py-2.5 text-[13px] font-medium transition ${
                    screen === item.id
                      ? 'bg-gradient-to-l from-violet-600/25 to-violet-600/[.06] text-violet-400'
                      : 'text-dim-400 hover:bg-white/[.04] hover:text-white'
                  }`}
                >
                  {screen === item.id && (
                    <span className="absolute inset-y-1.5 right-0 w-[3px] rounded-full bg-gradient-to-b from-violet-500 to-ice-400" />
                  )}
                  {item.icon}
                  <span className="flex-1 text-right">{item.label}</span>
                  {badge > 0 && (
                    <span className="min-w-5 rounded-full bg-rose-500 px-1.5 text-center text-[10px] font-bold leading-5 text-white">
                      {badge}
                    </span>
                  )}
                </button>
              );
            })}
          </nav>

          <div className="mt-auto grid gap-2">
            <div className="rounded-xl border border-mint-400/15 bg-mint-400/[.05] p-3">
              <p className="flex items-center gap-1.5 text-[11px] font-bold text-mint-400">
                <Sparkles size={12} /> حضور ثلاثي الأبعاد
              </p>
              <p className="mt-1 text-[10px] leading-4 text-dim-500">
                المكالمات تعمل داخل المتصفح — بدون تطبيق، بدون إعداد.
              </p>
            </div>
            <div className="flex items-center gap-2.5 border-t border-white/[.06] pt-3">
              <Avatar name={me?.displayName || 'me'} size={36} online />
              <div className="min-w-0 flex-1">
                <p className="truncate text-[12px] font-bold">{me?.displayName}</p>
                <p className="truncate text-[10px] text-dim-500">@{me?.username}</p>
              </div>
              <button onClick={logout} className="text-dim-500 hover:text-rose-400" title="خروج">
                <LogOut size={15} />
              </button>
            </div>
          </div>
        </aside>

        {/* main column */}
        <div className="flex min-h-screen flex-col">
          <header className="sticky top-0 z-40 flex items-center justify-between gap-3 border-b border-white/[.06] bg-ink-950/75 px-4 py-3 backdrop-blur-xl md:px-7">
            <div className="flex items-center gap-2 md:hidden">
              <img src="/icons/holocall-icon.png" alt="" className="h-8 w-8 rounded-lg" />
              <span className="font-display text-[15px] font-bold">
                HOLO<span className="text-violet-400">CALL</span>
              </span>
            </div>
            <div className="hidden items-center gap-2 text-[11.5px] text-dim-500 md:flex">
              <LayoutGrid size={13} />
              HOLOCALL
              <span className="text-dim-700">/</span>
              <b className="font-semibold text-white">{NAV.find((n) => n.id === screen)?.label}</b>
            </div>
            <div className="flex items-center gap-2">
              <button
                onClick={() => setScreen('contacts')}
                className="flex h-9 w-9 items-center justify-center rounded-lg border border-line bg-ink-800/70 text-dim-400 hover:text-white"
                title="بحث"
              >
                <Search size={15} />
              </button>
              <button
                onClick={() => setScreen('history')}
                className="relative flex h-9 w-9 items-center justify-center rounded-lg border border-line bg-ink-800/70 text-dim-400 hover:text-white"
                title="الإشعارات"
              >
                <Bell size={15} />
                {counts.missed > 0 && (
                  <span className="absolute -right-1 -top-1 min-w-4 rounded-full bg-rose-500 px-1 text-center text-[9px] font-bold leading-4">
                    {counts.missed}
                  </span>
                )}
              </button>
              <div className="hidden items-center gap-1.5 rounded-full border border-mint-400/25 bg-mint-400/[.07] px-2.5 py-1 text-[10px] font-semibold text-mint-400 sm:flex">
                <span className="h-1.5 w-1.5 rounded-full bg-mint-400 pulse-dot" /> جلسة آمنة
              </div>
              <Avatar name={me?.displayName || 'me'} size={34} online />
            </div>
          </header>

          <main className="flex-1 px-4 pb-24 pt-4 md:px-7 md:pb-10">{children}</main>

          {/* mobile tab bar */}
          <nav className="fixed inset-x-0 bottom-0 z-40 grid grid-cols-5 border-t border-white/[.07] bg-ink-950/92 pb-[env(safe-area-inset-bottom)] backdrop-blur-xl md:hidden">
            {NAV.slice(0, 5).map((item) => {
              const badge = item.id === 'chats' ? counts.unread : item.id === 'history' ? counts.missed : 0;
              return (
                <button
                  key={item.id}
                  onClick={() => setScreen(item.id)}
                  className={`relative flex flex-col items-center gap-1 py-2.5 text-[9.5px] font-semibold transition ${
                    screen === item.id ? 'text-violet-400' : 'text-dim-500'
                  }`}
                >
                  {item.icon}
                  {item.label.split(' ')[0]}
                  {badge > 0 && (
                    <span className="absolute right-4 top-1.5 min-w-4 rounded-full bg-rose-500 px-1 text-center text-[9px] leading-4 text-white">
                      {badge}
                    </span>
                  )}
                </button>
              );
            })}
          </nav>
        </div>

        {/* incoming call sheet */}
        {incoming && !call && (
          <div className="fixed inset-0 z-[85] flex items-end justify-center bg-black/70 p-4 backdrop-blur-md sm:items-center">
            <div className="card w-full max-w-sm overflow-hidden">
              <div className="relative flex flex-col items-center gap-3 bg-[radial-gradient(circle_at_50%_0%,rgba(143,118,255,.28),transparent_70%)] px-6 pb-6 pt-8">
                <div className="relative flex h-28 w-28 items-center justify-center">
                  <span className="ring-pulse absolute inset-0 rounded-full" />
                  <Avatar name={incoming.peer.displayName} size={96} />
                </div>
                <div className="text-center">
                  <p className="text-[10px] font-bold uppercase tracking-[.18em] text-violet-400">
                    مكالمة {incoming.mode === 'HOLOGRAM' ? 'حضور ثلاثي' : incoming.mode === 'VIDEO' ? 'فيديو' : 'صوتية'} واردة
                  </p>
                  <h2 className="mt-1 font-display text-xl font-bold">{incoming.peer.displayName}</h2>
                  <p className="text-[11px] text-dim-500">@{incoming.peer.username}</p>
                </div>
                <div className="mt-2 flex w-full items-center justify-center gap-8">
                  <button
                    onClick={async () => {
                      dismissedRings.current.add(incoming.callId);
                      apiClient.callAction(incoming.callId, 'reject').catch(() => undefined);
                      setIncoming(null);
                    }}
                    className="flex h-14 w-14 items-center justify-center rounded-full bg-rose-500 text-white shadow-lg"
                    aria-label="رفض"
                  >
                    <X size={22} />
                  </button>
                  <button
                    onClick={() => {
                      setCall(incoming);
                      setIncoming(null);
                    }}
                    className="flex h-16 w-16 items-center justify-center rounded-full bg-mint-400 text-ink-950 shadow-[0_8px_28px_rgba(90,223,181,.5)]"
                    aria-label="قبول"
                  >
                    <PhoneCall size={24} />
                  </button>
                </div>
                <p className="mt-1 text-[9.5px] text-dim-600">
                  إن لم تردّ خلال 45 ثانية تُسجَّل كمكالمة فائتة
                </p>
              </div>
            </div>
          </div>
        )}

        {call && (
          <CallStage
            session={call}
            onClose={() => {
              setCall(null);
              reload().catch(() => undefined);
            }}
            onEnded={() => {
              reload().catch(() => undefined);
            }}
          />
        )}

        {notice.notice && (
          <Toast message={notice.notice.message} tone={notice.notice.tone} onClose={notice.clear} />
        )}
      </div>
    </Ctx.Provider>
  );
}
