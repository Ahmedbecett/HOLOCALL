'use client';

import { useCallback, useEffect, useMemo, useState } from 'react';
import { Search, UserPlus, Check, X, Phone, Video, Sparkles, MessageSquare, Loader2, Users } from 'lucide-react';
import { apiClient, timeAgo } from '@/lib/client';
import { useApp } from '@/components/AppShell';
import { Avatar, Empty } from '@/components/ui';

type SearchResult = {
  id: string;
  username: string;
  displayName: string;
  online: boolean;
  relation: 'self' | 'friend' | 'request_sent' | 'request_received' | 'none';
  friendshipId: string | null;
};

export default function ContactsPage() {
  const { contacts, startCall, openChat, reload, notice } = useApp();
  const [term, setTerm] = useState('');
  const [results, setResults] = useState<SearchResult[]>([]);
  const [searching, setSearching] = useState(false);
  const [pending, setPending] = useState<{ friendshipId: string; displayName: string; username: string }[]>([]);
  const [busyId, setBusyId] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    try {
      const data = await apiClient.contacts();
      setPending(data.pending);
    } catch {
      /* shell reports session issues */
    }
  }, []);

  useEffect(() => {
    refresh();
  }, [refresh]);

  useEffect(() => {
    if (term.trim().length < 2) {
      setResults([]);
      return;
    }
    const id = setTimeout(async () => {
      setSearching(true);
      try {
        const data = await apiClient.search(term.trim());
        setResults(data.results);
      } catch (e) {
        notice.error((e as Error).message);
      } finally {
        setSearching(false);
      }
    }, 320);
    return () => clearTimeout(id);
  }, [term, notice]);

  const add = async (userId: string) => {
    setBusyId(userId);
    try {
      const res = await apiClient.contactAction({ userId });
      notice.success(res.status === 'ACCEPTED' ? 'أصبحتما صديقين — يمكنك الاتصال الآن' : 'أُرسل الطلب');
      setResults((r) =>
        r.map((x) => (x.id === userId ? { ...x, relation: res.status === 'ACCEPTED' ? 'friend' : 'request_sent' } : x)),
      );
      await reload();
      await refresh();
    } catch (e) {
      notice.error((e as Error).message);
    } finally {
      setBusyId(null);
    }
  };

  const onlineCount = useMemo(() => contacts.filter((c) => c.online).length, [contacts]);

  return (
    <div className="mx-auto max-w-[1100px] space-y-4">
      <header>
        <p className="text-[10px] font-bold uppercase tracking-[.16em] text-violet-400">دائرتك</p>
        <h1 className="font-display text-[24px] font-bold">جهات الاتصال</h1>
        <p className="text-[11.5px] text-dim-500">
          {contacts.length} صديق · {onlineCount} متصل الآن · المكالمات متاحة للأصدقاء فقط
        </p>
      </header>

      <section className="card p-4">
        <label className="label">ابحث لإضافة صديق</label>
        <div className="relative">
          <Search size={15} className="absolute right-3 top-1/2 -translate-y-1/2 text-dim-500" />
          <input
            value={term}
            onChange={(e) => setTerm(e.target.value)}
            placeholder="اسم المستخدم أو الاسم المعروض…"
            className="field pr-9"
          />
          {searching && <Loader2 size={14} className="absolute left-3 top-1/2 -translate-y-1/2 animate-spin text-violet-400" />}
        </div>

        {term.trim().length >= 2 && (
          <div className="mt-3 grid gap-2">
            {results.length === 0 && !searching && (
              <p className="rounded-lg border border-dashed border-line-soft py-4 text-center text-[11px] text-dim-500">
                لا نتائج لـ «{term}» — جرّب اسم المستخدم بالإنجليزية
              </p>
            )}
            {results.map((r) => (
              <div key={r.id} className="flex items-center gap-2.5 rounded-xl bg-ink-850 p-2.5">
                <Avatar name={r.displayName} size={34} online={r.online} />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[12.5px] font-semibold">
                    {r.displayName}
                    {r.relation === 'self' && <span className="mr-1.5 text-[9px] text-violet-400">(أنت)</span>}
                  </p>
                  <p className="truncate text-[10px] text-dim-500">@{r.username}</p>
                </div>
                {r.relation === 'friend' ? (
                  <span className="chip chip-live">صديق</span>
                ) : r.relation === 'request_sent' ? (
                  <span className="chip">أُرسل الطلب</span>
                ) : r.relation === 'request_received' && r.friendshipId ? (
                  <button
                    onClick={async () => {
                      await apiClient.contactAction({ action: 'accept', friendshipId: r.friendshipId! });
                      notice.success('تم القبول');
                      await reload();
                      await refresh();
                      setResults((prev) => prev.map((x) => (x.id === r.id ? { ...x, relation: 'friend' } : x)));
                    }}
                    className="btn btn-mint !px-2.5 !py-1.5 text-[11px]"
                  >
                    <Check size={12} /> قبول
                  </button>
                ) : r.relation === 'self' ? null : (
                  <button onClick={() => add(r.id)} disabled={busyId === r.id} className="btn btn-primary !px-2.5 !py-1.5 text-[11px]">
                    {busyId === r.id ? <Loader2 size={12} className="animate-spin" /> : <UserPlus size={12} />}
                    إضافة
                  </button>
                )}
              </div>
            ))}
          </div>
        )}
      </section>

      {pending.length > 0 && (
        <section className="card p-4">
          <h2 className="mb-2.5 text-[13px] font-bold">طلبات واردة ({pending.length})</h2>
          <div className="grid gap-2">
            {pending.map((p) => (
              <div key={p.friendshipId} className="flex items-center gap-2.5 rounded-xl bg-ink-850 p-2.5">
                <Avatar name={p.displayName} size={34} />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[12.5px] font-semibold">{p.displayName}</p>
                  <p className="truncate text-[10px] text-dim-500">@{p.username}</p>
                </div>
                <button
                  onClick={async () => {
                    await apiClient.contactAction({ action: 'accept', friendshipId: p.friendshipId });
                    await refresh();
                    await reload();
                    notice.success('تم القبول — يمكنك الاتصال الآن');
                  }}
                  className="grid h-7 w-7 place-items-center rounded-md bg-mint-400/15 text-mint-400"
                >
                  <Check size={13} />
                </button>
                <button
                  onClick={async () => {
                    await apiClient.contactAction({ action: 'reject', friendshipId: p.friendshipId });
                    await refresh();
                  }}
                  className="grid h-7 w-7 place-items-center rounded-md bg-rose-500/15 text-rose-400"
                >
                  <X size={13} />
                </button>
              </div>
            ))}
          </div>
        </section>
      )}

      <section className="card divide-y divide-line-soft p-1">
        {contacts.length === 0 ? (
          <div className="p-3">
            <Empty
              icon={<Users size={26} />}
              title="قائمتك فارغة"
              hint="ابحث باسم المستخدم في الأعلى وأرسل طلب صداقة — تُفتح المكالمات بعد القبول."
            />
          </div>
        ) : (
          contacts.map((c) => (
            <div key={c.id} className="flex items-center gap-3 p-3">
              <Avatar name={c.displayName} size={42} online={c.online} />
              <div className="min-w-0 flex-1">
                <p className="flex items-center gap-1.5 truncate text-[13px] font-semibold">
                  {c.displayName}
                  {c.avatarStatus === 'COMPLETED' && <span className="chip chip-violet !px-1.5 !py-0 text-[9px]">مجسم جاهز</span>}
                </p>
                <p className="truncate text-[10.5px] text-dim-500">
                  @{c.username} · {c.online ? 'متصل الآن' : `آخر ظهور ${timeAgo(c.lastSeenAt)}`}
                  {c.unread > 0 && <span className="mr-1.5 text-rose-400"> · {c.unread} غير مقروءة</span>}
                </p>
              </div>
              <div className="flex gap-1.5">
                <button onClick={() => openChat(c.id)} className="grid h-8 w-8 place-items-center rounded-lg border border-line bg-ink-800 text-dim-300 hover:text-white" title="رسالة">
                  <MessageSquare size={14} />
                </button>
                <button onClick={() => startCall(c, 'AUDIO')} className="grid h-8 w-8 place-items-center rounded-lg border border-line bg-ink-800 text-dim-300 hover:border-mint-400/40 hover:text-mint-400" title="صوت">
                  <Phone size={14} />
                </button>
                <button onClick={() => startCall(c, 'VIDEO')} className="grid h-8 w-8 place-items-center rounded-lg border border-line bg-ink-800 text-dim-300 hover:border-ice-400/40 hover:text-ice-400" title="فيديو">
                  <Video size={14} />
                </button>
                <button onClick={() => startCall(c, 'HOLOGRAM')} className="grid h-8 w-8 place-items-center rounded-lg border border-violet-500/40 bg-violet-600/20 text-violet-400" title="حضور ثلاثي">
                  <Sparkles size={14} />
                </button>
              </div>
            </div>
          ))
        )}
      </section>
    </div>
  );
}
