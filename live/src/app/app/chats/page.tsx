'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Send, ArrowRight, MessageSquare, Pin, Sparkles, Phone, Video, Loader2 } from 'lucide-react';
import { apiClient, timeAgo, tokens, type ChatMessage, type Conversation } from '@/lib/client';
import { useApp } from '@/components/AppShell';
import { Avatar, Empty, Spinner } from '@/components/ui';

export default function ChatsPage() {
  const { contacts, chatPeer, startCall, reload, notice } = useApp();
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [activeId, setActiveId] = useState<string | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [draft, setDraft] = useState('');
  const [loadingList, setLoadingList] = useState(true);
  const [loadingThread, setLoadingThread] = useState(false);
  const [sending, setSending] = useState(false);
  const bottomRef = useRef<HTMLDivElement | null>(null);
  const sendingRef = useRef(false);

  const loadConversations = useCallback(async () => {
    try {
      const data = await apiClient.conversations();
      setConversations(data.conversations);
    } catch (e) {
      notice.error((e as Error).message);
    } finally {
      setLoadingList(false);
    }
  }, [notice]);

  useEffect(() => {
    loadConversations();
    const id = setInterval(loadConversations, 5000);
    return () => clearInterval(id);
  }, [loadConversations]);

  // Open a conversation when arriving from a contact card.
  useEffect(() => {
    if (!chatPeer) return;
    let cancelled = false;
    (async () => {
      try {
        const { conversationId } = await apiClient.openConversation(chatPeer);
        if (!cancelled) {
          setActiveId(conversationId);
          await loadConversations();
        }
      } catch (e) {
        notice.error((e as Error).message);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [chatPeer, loadConversations, notice]);

  // Thread polling + read receipts.
  useEffect(() => {
    if (!activeId) return;
    let cancelled = false;
    setLoadingThread(true);
    const load = async () => {
      try {
        const data = await apiClient.messages(activeId);
        if (cancelled) return;
        setMessages((prev) => (JSON.stringify(prev) === JSON.stringify(data.messages) ? prev : data.messages));
        setLoadingThread(false);
        apiClient.markRead(activeId).catch(() => undefined);
      } catch {
        setLoadingThread(false);
      }
    };
    load();
    const id = setInterval(load, 2500);
    return () => {
      cancelled = true;
      clearInterval(id);
    };
  }, [activeId]);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' });
  }, [messages.length, activeId]);

  const active = useMemo(
    () => conversations.find((c) => c.id === activeId) || null,
    [conversations, activeId],
  );

  const peerInfo = useMemo(() => {
    if (!active?.peer) return null;
    return contacts.find((c) => c.id === active.peer!.id) || null;
  }, [active, contacts]);

  const send = async () => {
    if (!activeId || !draft.trim() || sendingRef.current) return;
    sendingRef.current = true;
    setSending(true);
    const text = draft.trim();
    setDraft('');
    const optimistic: ChatMessage = {
      id: `tmp-${Date.now()}`,
      senderId: tokens.user?.id || 'me',
      senderName: 'أنت',
      type: 'TEXT',
      content: text,
      mediaKey: null,
      readAt: null,
      createdAt: new Date().toISOString(),
      mine: true,
    };
    setMessages((m) => [...m, optimistic]);
    try {
      const res = await apiClient.send(activeId, { content: text, type: 'TEXT' });
      setMessages((m) => m.map((x) => (x.id === optimistic.id ? res.message : x)));
      loadConversations();
      reload().catch(() => undefined);
    } catch (e) {
      setMessages((m) => m.filter((x) => x.id !== optimistic.id));
      notice.error((e as Error).message);
      setDraft(text);
    } finally {
      sendingRef.current = false;
      setSending(false);
    }
  };

  return (
    <div className="mx-auto max-w-[1180px]">
      <div className="grid gap-3 md:grid-cols-[320px_1fr] md:items-start">
        {/* list */}
        <section className={`card overflow-hidden ${activeId ? 'hidden md:block' : ''}`}>
          <div className="flex items-center justify-between border-b border-line-soft px-4 py-3">
            <div>
              <p className="text-[10px] font-bold uppercase tracking-[.14em] text-violet-400">المحادثات</p>
              <h1 className="font-display text-[16px] font-bold">صندوقك</h1>
            </div>
            <span className="chip">{conversations.reduce((n, c) => n + c.unread, 0)} جديد</span>
          </div>

          {loadingList ? (
            <Spinner />
          ) : conversations.length === 0 ? (
            <div className="p-3">
              <Empty icon={<MessageSquare size={24} />} title="لا محادثات" hint="افتح محادثة من جهات الاتصال لتظهر هنا." />
            </div>
          ) : (
            <div className="max-h-[calc(100vh-220px)] overflow-y-auto">
              {conversations.map((c) => (
                <button
                  key={c.id}
                  onClick={() => setActiveId(c.id)}
                  className={`flex w-full items-center gap-2.5 border-b border-line-soft/60 p-3 text-right transition ${
                    activeId === c.id ? 'bg-violet-600/[.12]' : 'hover:bg-white/[.03]'
                  }`}
                >
                  <Avatar name={c.peer?.displayName || 'غرفة'} size={40} online={peerInfo?.online} />
                  <div className="min-w-0 flex-1">
                    <p className="flex items-center gap-1 truncate text-[12.5px] font-semibold">
                      {c.pinned && <Pin size={10} className="text-violet-400" />}
                      {c.peer?.displayName || `مجموعة (${c.memberCount})`}
                    </p>
                    <p className="truncate text-[10.5px] text-dim-500">
                      {c.lastMessage
                        ? `${c.lastMessage.mine ? 'أنت: ' : ''}${c.lastMessage.content || `[${c.lastMessage.type}]`}`
                        : 'لا رسائل بعد'}
                    </p>
                  </div>
                  <div className="flex flex-col items-end gap-1">
                    <span className="text-[9px] text-dim-600">{c.lastMessage ? timeAgo(c.lastMessage.at) : ''}</span>
                    {c.unread > 0 && (
                      <span className="min-w-4 rounded-full bg-violet-600 px-1 text-center text-[9px] font-bold leading-4 text-white">
                        {c.unread}
                      </span>
                    )}
                  </div>
                </button>
              ))}
            </div>
          )}
        </section>

        {/* thread */}
        {activeId ? (
          <section className="card flex h-[calc(100vh-140px)] flex-col overflow-hidden md:h-[calc(100vh-120px)]">
            <header className="flex items-center gap-2.5 border-b border-line-soft px-3 py-2.5">
              <button onClick={() => setActiveId(null)} className="grid h-8 w-8 place-items-center rounded-lg text-dim-400 md:hidden">
                <ArrowRight size={16} />
              </button>
              <Avatar name={active?.peer?.displayName || 'محادثة'} size={36} online={peerInfo?.online} />
              <div className="min-w-0 flex-1">
                <p className="truncate text-[13px] font-bold">{active?.peer?.displayName || 'محادثة'}</p>
                <p className="truncate text-[10px] text-dim-500">
                  {peerInfo?.online ? 'متصل الآن' : peerInfo ? `آخر ظهور ${timeAgo(peerInfo.lastSeenAt)}` : `@${active?.peer?.username}`}
                </p>
              </div>
              {active?.peer && (
                <div className="flex gap-1.5">
                  <button
                    onClick={() => startCall(active.peer!, 'VIDEO')}
                    className="grid h-8 w-8 place-items-center rounded-lg border border-line bg-ink-800 text-dim-300 hover:text-ice-400"
                    title="فيديو"
                  >
                    <Video size={14} />
                  </button>
                  <button
                    onClick={() => startCall(active.peer!, 'HOLOGRAM')}
                    className="grid h-8 w-8 place-items-center rounded-lg border border-violet-500/40 bg-violet-600/20 text-violet-400"
                    title="حضور ثلاثي"
                  >
                    <Sparkles size={14} />
                  </button>
                  <button
                    onClick={() => startCall(active.peer!, 'AUDIO')}
                    className="grid h-8 w-8 place-items-center rounded-lg border border-line bg-ink-800 text-dim-300 hover:text-mint-400"
                    title="صوت"
                  >
                    <Phone size={14} />
                  </button>
                </div>
              )}
            </header>

            <div className="flex-1 space-y-2 overflow-y-auto bg-[radial-gradient(circle_at_50%_0%,rgba(143,118,255,.07),transparent_55%)] p-3">
              {loadingThread && messages.length === 0 && <Spinner label="جارٍ تحميل الرسائل…" />}
              {!loadingThread && messages.length === 0 && (
                <p className="py-8 text-center text-[11px] text-dim-500">لا رسائل — أرسل أول رسالة 👋</p>
              )}
              {messages.map((m) => (
                <div key={m.id} className={`flex ${m.mine ? 'justify-start' : 'justify-end'}`}>
                  <div
                    className={`max-w-[78%] rounded-2xl px-3.5 py-2 text-[12.5px] leading-6 shadow-sm ${
                      m.mine
                        ? 'rounded-bl-md bg-gradient-to-br from-violet-600/90 to-violet-700/90 text-white'
                        : 'rounded-br-md border border-line-soft bg-ink-800 text-dim-300'
                    }`}
                  >
                    {m.content || `[${m.type}]`}
                    <div className={`mt-1 flex items-center gap-1 text-[9px] ${m.mine ? 'text-white/60' : 'text-dim-600'}`}>
                      {new Date(m.createdAt).toLocaleTimeString('ar', { hour: '2-digit', minute: '2-digit' })}
                      {m.mine && (m.readAt ? <span>✓✓</span> : <span>✓</span>)}
                    </div>
                  </div>
                </div>
              ))}
              <div ref={bottomRef} />
            </div>

            <div className="flex items-center gap-1.5 border-t border-line-soft p-2.5">
              <input
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault();
                    send();
                  }
                }}
                placeholder="اكتب رسالة…"
                className="field"
                maxLength={4000}
              />
              <button onClick={send} disabled={!draft.trim() || sending} className="btn btn-primary !px-3.5" aria-label="إرسال">
                {sending ? <Loader2 size={16} className="animate-spin" /> : <Send size={16} />}
              </button>
            </div>
          </section>
        ) : (
          <section className="card hidden h-[420px] flex-col items-center justify-center gap-3 md:flex">
            <span className="grid h-14 w-14 place-items-center rounded-2xl bg-violet-600/15 text-violet-400">
              <MessageSquare size={24} />
            </span>
            <p className="text-[13px] font-semibold">اختر محادثة من القائمة</p>
            <p className="max-w-[260px] text-center text-[11px] leading-5 text-dim-500">
              الرسائل تُخزَّن في نفس قاعدة بيانات HOLOCALL — تصل بين التطبيق والمتصفح.
            </p>
          </section>
        )}
      </div>
    </div>
  );
}
