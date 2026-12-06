'use client';

import { useCallback, useEffect, useState } from 'react';
import { Phone, Video, Sparkles, PhoneIncoming, PhoneOutgoing, PhoneMissed, RefreshCw } from 'lucide-react';
import { apiClient, timeAgo, clock, type CallRecord } from '@/lib/client';
import { useApp } from '@/components/AppShell';
import { Avatar, Empty, Spinner } from '@/components/ui';

export default function HistoryPage() {
  const { contacts, startCall } = useApp();
  const [calls, setCalls] = useState<CallRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);

  const load = useCallback(async () => {
    try {
      const data = await apiClient.callHistory();
      setCalls(data.calls);
    } catch {
      /* silent: empty state is honest enough */
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const duration = (c: CallRecord) => {
    if (!c.answeredAt) return null;
    const end = c.endedAt ? new Date(c.endedAt).getTime() : Date.now();
    return Math.max(0, Math.round((end - new Date(c.answeredAt).getTime()) / 1000));
  };

  const peerContact = (id: string) => contacts.find((c) => c.id === id);

  return (
    <div className="mx-auto max-w-[900px] space-y-3">
      <header className="flex items-end justify-between">
        <div>
          <p className="text-[10px] font-bold uppercase tracking-[.16em] text-violet-400">السجل</p>
          <h1 className="font-display text-[24px] font-bold">المكالمات</h1>
          <p className="text-[11.5px] text-dim-500">كل مكالمة حقيقية مسجّلة بحالتها الفعلية — لا بيانات وهمية.</p>
        </div>
        <button
          onClick={() => {
            setRefreshing(true);
            load();
          }}
          className="btn btn-ghost !px-2.5"
          title="تحديث"
        >
          <RefreshCw size={14} className={refreshing ? 'animate-spin' : ''} />
        </button>
      </header>

      {loading ? (
        <Spinner />
      ) : calls.length === 0 ? (
        <Empty
          icon={<Phone size={26} />}
          title="لا مكالمات بعد"
          hint="ابحث عن صديق وابدأ مكالمة — ستظهر هنا بحالتها ومدتها الحقيقية."
        />
      ) : (
        <section className="card divide-y divide-line-soft p-1">
          {calls.map((c) => {
            const secs = duration(c);
            const missed = c.status === 'MISSED' || c.status === 'REJECTED';
            const Icon = missed ? PhoneMissed : c.direction === 'outgoing' ? PhoneOutgoing : PhoneIncoming;
            return (
              <div key={c.id} className="flex items-center gap-3 p-3">
                <div className="relative">
                  <Avatar name={c.peer.displayName} size={40} />
                  <span
                    className={`absolute -bottom-1 -left-1 grid h-5 w-5 place-items-center rounded-full border border-ink-900 p-0.5 ${
                      missed ? 'bg-rose-500/25 text-rose-400' : 'bg-mint-400/20 text-mint-400'
                    }`}
                  >
                    <Icon size={10} />
                  </span>
                </div>
                <div className="min-w-0 flex-1">
                  <p className={`truncate text-[12.5px] font-semibold ${missed ? 'text-rose-300' : ''}`}>
                    {c.peer.displayName}
                  </p>
                  <p className="truncate text-[10px] text-dim-500">
                    {c.callType === 'HOLOGRAM' ? 'حضور ثلاثي' : c.callType === 'VIDEO' ? 'فيديو' : 'صوت'} ·{' '}
                    {missed ? 'لم تُرد' : c.status === 'CONNECTED' ? `متصل${secs !== null ? ` · ${clock(secs)}` : ''}` : c.status} ·{' '}
                    {timeAgo(c.createdAt)}
                  </p>
                </div>
                <div className="flex gap-1.5">
                  <button
                    onClick={() =>
                      startCall(
                        { id: c.peer.id, displayName: c.peer.displayName },
                        c.callType,
                      )
                    }
                    className="grid h-8 w-8 place-items-center rounded-lg border border-line bg-ink-800 text-dim-300 hover:border-violet-500/40 hover:text-violet-400"
                    title="أعد الاتصال"
                  >
                    {c.callType === 'HOLOGRAM' ? <Sparkles size={14} /> : c.callType === 'VIDEO' ? <Video size={14} /> : <Phone size={14} />}
                  </button>
                </div>
              </div>
            );
          })}
        </section>
      )}
    </div>
  );
}
