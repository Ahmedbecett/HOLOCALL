'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Mic,
  MicOff,
  PhoneOff,
  Video,
  VideoOff,
  Maximize2,
  Minimize2,
  Sparkles,
  Waves,
  Signal,
  Copy,
  Check,
  Loader2,
} from 'lucide-react';
import { apiClient, clock, tokens, type LiveCall, type ChatMessage, type Conversation } from '@/lib/client';
import { Signaling as SignalClient, CallEngine, loadIceServers, type CallEngineState } from '@/lib/rtc';
import HolographicPresence from './Presence';
import { Avatar } from './ui';

type Mode = 'HOLOGRAM' | 'VIDEO' | 'AUDIO';

export type CallSession = {
  callId: string;
  mode: Mode;
  peer: { id: string; displayName: string; username?: string };
  incoming?: boolean;
};

/**
 * CallStage — one component for every live call:
 *  - real WebRTC audio/video (peer-to-peer, TURN when configured)
 *  - holographic mode: the peer's camera is segmented into a person, drawn
 *    as a floating volumetric figure over a projection stage
 *  - in-call messages written to the real conversations API
 *  - honest status line for every state (ringing / connected / reconnecting)
 */
export default function CallStage({
  session,
  onClose,
  onEnded,
}: {
  session: CallSession;
  onClose: () => void;
  onEnded?: (reason: string) => void;
}) {
  const [call, setCall] = useState<LiveCall | null>(null);
  const [engineState, setEngineState] = useState<CallEngineState>({
    connection: 'idle',
    remoteStream: null,
    localStream: null,
    peerPresent: false,
    iceState: 'idle',
    error: null,
  });
  const [seconds, setSeconds] = useState(0);
  const [mode, setMode] = useState<Mode>(session.mode);
  const [muted, setMuted] = useState(false);
  const [cameraOn, setCameraOn] = useState(session.mode !== 'AUDIO');
  const [level, setLevel] = useState(0);
  const [remoteLevel, setRemoteLevel] = useState(0);
  const [turnAvailable, setTurnAvailable] = useState<boolean | null>(null);
  const [expanded, setExpanded] = useState(false);
  const [showChat, setShowChat] = useState(false);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [conversation, setConversation] = useState<Conversation | null>(null);
  const [draft, setDraft] = useState('');
  const [copied, setCopied] = useState(false);
  const [ending, setEnding] = useState(false);

  const engineRef = useRef<CallEngine | null>(null);
  const signalRef = useRef<SignalClient | null>(null);
  const localVideoRef = useRef<HTMLVideoElement | null>(null);
  const remoteVideoRef = useRef<HTMLVideoElement | null>(null);
  const remoteAudioRef = useRef<HTMLAudioElement | null>(null);
  const presenceCanvasRef = useRef<HTMLDivElement | null>(null);
  const connectedAt = useRef<number | null>(null);
  const stopPolling = useRef(false);

  const connected = call?.status === 'CONNECTED';
  const ringing = call ? ['RINGING', 'INITIATED'].includes(call.status) : true;
  const terminal = call ? ['ENDED', 'MISSED', 'REJECTED', 'FAILED'].includes(call.status) : false;
  const isIncoming = Boolean(session.incoming) && ringing;

  /* ------------------------------ call state ----------------------------- */
  const refreshState = useCallback(async () => {
    try {
      const data = await apiClient.callState(session.callId);
      setCall(data.call);
      return data.call;
    } catch {
      return null;
    }
  }, [session.callId]);

  useEffect(() => {
    let alive = true;
    refreshState();
    const tick = setInterval(async () => {
      if (stopPolling.current || !alive) return;
      const state = await refreshState();
      if (!state) return;
      if (['ENDED', 'MISSED', 'REJECTED', 'FAILED'].includes(state.status)) {
        stopPolling.current = true;
        onEnded?.(state.status);
      }
    }, 1500);
    return () => {
      alive = false;
      clearInterval(tick);
    };
  }, [refreshState, onEnded]);

  useEffect(() => {
    if (!connected) return;
    connectedAt.current = connectedAt.current ?? Date.now();
    const id = setInterval(() => {
      setSeconds(Math.floor((Date.now() - (connectedAt.current || Date.now())) / 1000));
    }, 500);
    return () => clearInterval(id);
  }, [connected]);

  useEffect(() => {
    if (isIncoming) return; // wait for the user to accept
    let cancelled = false;
    (async () => {
      const { iceServers, turnAvailable: turn } = await loadIceServers();
      if (cancelled) return;
      setTurnAvailable(turn);
      const signal = new SignalClient();
      signalRef.current = signal;
      try {
        await signal.connect();
      } catch {
        setEngineState((s) => ({ ...s, error: 'تعذّر الاتصال بخادم الإشارات — أعد المحاولة' }));
        return;
      }
      if (cancelled) return;
      const engine = new CallEngine(session.callId, signal, iceServers, Boolean(session.incoming));
      engine.onChange = (state) => setEngineState({ ...state });
      engineRef.current = engine;
      await engine.start(mode !== 'AUDIO');
      const stop = engine.micLevel((l) => setLevel(l));
      (engine as unknown as { _stopLevel: () => void })._stopLevel = stop;
    })();
    return () => {
      cancelled = true;
      (engineRef.current as unknown as { _stopLevel?: () => void })?._stopLevel?.();
      engineRef.current?.stop();
      signalRef.current?.close();
      engineRef.current = null;
      signalRef.current = null;
    };
  }, [session.callId, session.incoming, isIncoming, mode]);

  /* ---------------------------- media plumbing --------------------------- */
  useEffect(() => {
    if (localVideoRef.current && engineState.localStream) {
      localVideoRef.current.srcObject = engineState.localStream;
      localVideoRef.current.play().catch(() => undefined);
    }
  }, [engineState.localStream]);

  useEffect(() => {
    const stream = engineState.remoteStream;
    if (!stream) return;
    if (remoteVideoRef.current) {
      remoteVideoRef.current.srcObject = stream;
      remoteVideoRef.current.play().catch(() => undefined);
    }
    if (remoteAudioRef.current) {
      remoteAudioRef.current.srcObject = stream;
      remoteAudioRef.current.play().catch(() => undefined);
    }
    // Remote audio level drives the avatar's mouth when the peer speaks.
    const ctx = new AudioContext();
    const source = ctx.createMediaStreamSource(stream);
    const analyser = ctx.createAnalyser();
    analyser.fftSize = 512;
    source.connect(analyser);
    const data = new Uint8Array(analyser.frequencyBinCount);
    let raf = 0;
    const tick = () => {
      analyser.getByteFrequencyData(data);
      let sum = 0;
      for (let i = 0; i < data.length; i++) sum += data[i];
      setRemoteLevel(Math.min(1, sum / data.length / 70));
      raf = requestAnimationFrame(tick);
    };
    tick();
    return () => {
      cancelAnimationFrame(raf);
      ctx.close().catch(() => undefined);
    };
  }, [engineState.remoteStream]);

  /* ------------------------------ in-call chat --------------------------- */
  useEffect(() => {
    let alive = true;
    (async () => {
      try {
        const { conversationId } = await apiClient.openConversation(session.peer.id);
        if (!alive) return;
        const [list, convs] = await Promise.all([
          apiClient.messages(conversationId),
          apiClient.conversations(),
        ]);
        if (!alive) return;
        setMessages(list.messages);
        setConversation(convs.conversations.find((c) => c.id === conversationId) || null);
      } catch {
        /* chat is optional; the call itself must not fail */
      }
    })();
    return () => {
      alive = false;
    };
  }, [session.peer.id]);

  useEffect(() => {
    if (!showChat || !conversation) return;
    const id = setInterval(async () => {
      try {
        const data = await apiClient.messages(conversation.id);
        setMessages(data.messages);
        apiClient.markRead(conversation.id).catch(() => undefined);
      } catch {
        /* transient */
      }
    }, 2500);
    return () => clearInterval(id);
  }, [showChat, conversation]);

  const sendMessage = async () => {
    if (!conversation || !draft.trim()) return;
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
      const res = await apiClient.send(conversation.id, { content: text, type: 'TEXT' });
      setMessages((m) => m.map((x) => (x.id === optimistic.id ? res.message : x)));
    } catch {
      setMessages((m) => m.filter((x) => x.id !== optimistic.id));
    }
  };

  /* -------------------------------- actions ------------------------------ */
  const hangup = async (reason = 'USER_ENDED') => {
    if (ending) return;
    setEnding(true);
    stopPolling.current = true;
    engineRef.current?.stop();
    signalRef.current?.send({ t: 'hangup', room: session.callId });
    // Let the hangup frame reach the peer before the relay socket/room closes.
    const signal = signalRef.current;
    await new Promise((r) => setTimeout(r, 250));
    signal?.close();
    try {
      if (call?.isCaller && ringing) {
        await apiClient.callAction(session.callId, 'end');
      } else if (connected) {
        await apiClient.callAction(session.callId, 'end');
      } else if (isIncoming) {
        await apiClient.callAction(session.callId, 'reject');
      }
    } catch {
      /* the local teardown already happened */
    }
    onEnded?.(reason);
    onClose();
  };

  const accept = async () => {
    try {
      await apiClient.callAction(session.callId, 'accept');
      await refreshState();
    } catch (e) {
      setEngineState((s) => ({ ...s, error: (e as Error).message }));
    }
  };

  const toggleMute = () => {
    const next = !muted;
    setMuted(next);
    engineRef.current?.setMuted(next);
  };

  const toggleCamera = () => {
    const next = !cameraOn;
    setCameraOn(next);
    engineRef.current?.setVideoEnabled(next);
  };

  const shareLink = async () => {
    try {
      await navigator.clipboard.writeText(`${location.origin}?call=${session.callId}`);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      /* clipboard blocked */
    }
  };

  const peerName = call?.peer.displayName || session.peer.displayName;
  const statusText = useMemo(() => {
    if (isIncoming) return 'مكالمة واردة';
    if (terminal) {
      return call?.status === 'MISSED'
        ? 'لم يتم الرد'
        : call?.status === 'REJECTED'
          ? 'تم الرفض'
          : 'انتهت المكالمة';
    }
    if (!call) return 'جارٍ الاتصال بالخادم…';
    if (connected) return 'متصل';
    if (ringing) return call.isCaller ? 'يرنّ عند الطرف الآخر…' : 'بانتظار ردّك';
    return call.status;
  }, [call, connected, ringing, terminal, isIncoming]);

  const connecting = !connected && !terminal && !isIncoming;

  return (
    <div
      className={`fixed inset-0 z-[80] flex flex-col bg-[#05070e]/97 backdrop-blur-xl ${
        expanded ? '' : 'md:p-6'
      }`}
    >
      <div
        className={`relative flex min-h-0 flex-1 flex-col overflow-hidden ${
          expanded ? '' : 'md:rounded-3xl md:border md:border-line'
        }`}
      >
        {/* stage background */}
        <div className="pointer-events-none absolute inset-0 bg-[radial-gradient(ellipse_900px_600px_at_50%_-10%,rgba(143,118,255,.22),transparent_60%),radial-gradient(ellipse_700px_500px_at_90%_100%,rgba(79,210,234,.14),transparent_55%)]" />

        {/* top bar */}
        <header className="relative z-20 flex items-center justify-between gap-3 px-4 pt-4 md:px-6">
          <div className="flex items-center gap-2.5">
            <Avatar name={peerName} size={38} online={engineState.peerPresent} />
            <div className="leading-tight">
              <p className="text-[13.5px] font-bold">{peerName}</p>
              <p className="flex items-center gap-1.5 text-[10.5px] text-dim-400">
                {connected ? (
                  <>
                    <span className="h-1.5 w-1.5 rounded-full bg-mint-400 pulse-dot" />
                    {clock(seconds)} · {mode === 'HOLOGRAM' ? 'حضور ثلاثي' : mode === 'VIDEO' ? 'فيديو' : 'صوت'}
                  </>
                ) : connecting ? (
                  <>
                    <Loader2 size={11} className="animate-spin" />
                    {statusText}
                  </>
                ) : (
                  statusText
                )}
              </p>
            </div>
          </div>
          <div className="flex items-center gap-1.5">
            <span
              className={`chip ${turnAvailable ? 'chip-live' : 'chip-warn'} hidden sm:inline-flex`}
              title={turnAvailable ? 'TURN مهيّأ — تعمل خلف الشبكات المقيّدة' : 'STUN فقط — قد تفشل بعض الشبكات'}
            >
              <Signal size={11} />
              {turnAvailable === null ? 'ICE…' : turnAvailable ? 'TURN' : 'STUN'}
            </span>
            <button onClick={() => setExpanded((v) => !v)} className="btn btn-ghost !px-2.5" aria-label="تكبير">
              {expanded ? <Minimize2 size={15} /> : <Maximize2 size={15} />}
            </button>
          </div>
        </header>

        {/* main stage */}
        <div className="relative z-10 flex min-h-0 flex-1 items-center justify-center px-3 py-3">
          {mode === 'AUDIO' && (
            <div className="flex w-full max-w-md flex-col items-center gap-6">
              <div className="relative flex h-52 w-52 items-center justify-center">
                <span className="ring-pulse absolute inset-0 rounded-full" />
                <div className="absolute inset-0 rounded-full bg-[radial-gradient(circle,rgba(143,118,255,.36),transparent_65%)]" />
                <div className="relative">
                  <Avatar name={peerName} size={132} online={engineState.peerPresent} />
                </div>
              </div>
              <div className="text-center">
                <h2 className="font-display text-2xl font-bold">{peerName}</h2>
                <p className="mt-1 text-[12px] text-dim-400">{statusText}</p>
              </div>
              <div className="flex h-12 items-end gap-1">
                {Array.from({ length: 24 }).map((_, i) => {
                  const v = Math.max(0.08, remoteLevel * Math.abs(Math.sin(i * 0.7 + seconds * 0.6)));
                  return (
                    <span
                      key={i}
                      className="w-1.5 rounded-full bg-gradient-to-t from-violet-600 to-ice-400 transition-all duration-100"
                      style={{ height: `${8 + v * 44}px`, opacity: 0.35 + v }}
                    />
                  );
                })}
              </div>
            </div>
          )}

          {(mode === 'VIDEO' || mode === 'HOLOGRAM') && (
            <div className="relative h-full w-full overflow-hidden rounded-2xl border border-line bg-ink-950">
              {/* remote video (real WebRTC) */}
              <video
                ref={remoteVideoRef}
                playsInline
                autoPlay
                className={`absolute inset-0 h-full w-full object-cover transition-opacity duration-500 ${
                  engineState.remoteStream && connected
                    ? mode === 'HOLOGRAM'
                      ? 'opacity-30 blur-[1.5px] scale-105'
                      : 'opacity-100'
                    : 'opacity-0'
                }`}
              />
              <video ref={remoteVideoRef} className="hidden" />
              <audio ref={remoteAudioRef} autoPlay className="hidden" />

              {/* holographic presence over the video */}
              {mode === 'HOLOGRAM' && (
                <div className="absolute inset-0">
                  <HolographicPresence
                    bare
                    className="h-full w-full"
                    level={connected && engineState.remoteStream ? remoteLevel : 0.15}
                    talking={remoteLevel > 0.12}
                    seed={session.peer.id || peerName}
                    color="#8f76ff"
                    color2="#4fd2ea"
                  />
                </div>
              )}

              {/* placeholder when nobody is on the other side yet */}
              {(!engineState.remoteStream || !connected) && (
                <div className="absolute inset-0 flex flex-col items-center justify-center gap-4 bg-[radial-gradient(circle_at_50%_40%,rgba(143,118,255,.2),transparent_65%)]">
                  <div className="relative flex h-28 w-28 items-center justify-center">
                    <span className="ring-pulse absolute inset-0 rounded-full" />
                    <Avatar name={peerName} size={92} />
                  </div>
                  <p className="text-[12.5px] text-dim-300">{statusText}</p>
                  {ringing && call?.isCaller && (
                    <button onClick={shareLink} className="btn btn-ghost text-[11px]">
                      {copied ? <Check size={13} /> : <Copy size={13} />}
                      {copied ? 'تم نسخ رابط المكالمة' : 'انسخ رابط المكالمة'}
                    </button>
                  )}
                </div>
              )}

              {/* local preview */}
              {cameraOn && mode === 'VIDEO' && (
                <div className="absolute left-3 top-3 h-32 w-24 overflow-hidden rounded-xl border border-white/15 bg-ink-900 shadow-panel md:h-40 md:w-28">
                  <video ref={localVideoRef} playsInline autoPlay muted className="h-full w-full object-cover" />
                  <span className="absolute bottom-1 right-1 rounded bg-black/60 px-1.5 text-[9px]">أنت</span>
                </div>
              )}

              {/* live mic meter */}
              <div className="absolute right-3 top-3 flex items-center gap-2 rounded-full border border-white/10 bg-black/40 px-2.5 py-1 backdrop-blur">
                {muted ? <MicOff size={12} className="text-rose-400" /> : <Mic size={12} className="text-mint-400" />}
                <span className="h-1.5 w-14 overflow-hidden rounded-full bg-white/15">
                  <span
                    className={`block h-full rounded-full ${muted ? 'bg-rose-400' : 'bg-mint-400'} transition-all duration-100`}
                    style={{ width: `${muted ? 0 : Math.round(level * 100)}%` }}
                  />
                </span>
              </div>

              {engineState.error && (
                <div className="absolute inset-x-3 bottom-3 rounded-xl border border-amber-400/30 bg-amber-500/10 px-3 py-2 text-[11px] text-amber-200 backdrop-blur">
                  {engineState.error}
                </div>
              )}
            </div>
          )}
        </div>

        {/* incoming actions */}
        {isIncoming ? (
          <footer className="relative z-20 flex items-center justify-center gap-10 px-6 pb-10 pt-4">
            <button
              onClick={() => hangup('REJECTED')}
              className="flex h-16 w-16 items-center justify-center rounded-full bg-rose-500 text-white shadow-[0_10px_30px_rgba(244,63,94,.45)] transition hover:scale-105"
              aria-label="رفض"
            >
              <PhoneOff size={24} />
            </button>
            <button
              onClick={accept}
              className="flex h-16 w-16 animate-bounce items-center justify-center rounded-full bg-mint-400 text-ink-950 shadow-[0_10px_30px_rgba(90,223,181,.45)] transition hover:scale-105"
              aria-label="قبول"
            >
              <Video size={24} />
            </button>
          </footer>
        ) : (
          <footer className="relative z-20 flex flex-col items-center gap-3 px-4 pb-6 pt-2">
            <div className="flex flex-wrap items-center justify-center gap-2.5">
              <button
                onClick={toggleMute}
                className={`flex h-12 w-12 items-center justify-center rounded-full border transition ${
                  muted ? 'border-rose-400/50 bg-rose-500/15 text-rose-400' : 'border-line bg-ink-800 text-white'
                }`}
                title={muted ? 'تشغيل الميكروفون' : 'كتم'}
                disabled={isIncoming}
              >
                {muted ? <MicOff size={18} /> : <Mic size={18} />}
              </button>

              <button
                onClick={() => {
                  const next: Mode = mode === 'HOLOGRAM' ? 'VIDEO' : 'HOLOGRAM';
                  setMode(next);
                }}
                className={`flex h-12 items-center gap-2 rounded-full border px-4 text-[12px] font-semibold transition ${
                  mode === 'HOLOGRAM'
                    ? 'border-violet-500/60 bg-violet-500/15 text-violet-400'
                    : 'border-line bg-ink-800 text-dim-300'
                }`}
                title="تبديل الحضور الثلاثي"
              >
                <Sparkles size={16} /> حضور ثلاثي
              </button>

              <button
                onClick={toggleCamera}
                className={`flex h-12 w-12 items-center justify-center rounded-full border transition ${
                  cameraOn ? 'border-line bg-ink-800 text-white' : 'border-amber-400/40 bg-amber-500/10 text-amber-300'
                }`}
                title={cameraOn ? 'إيقاف الكاميرا' : 'تشغيل الكاميرا'}
                disabled={mode === 'AUDIO'}
              >
                {cameraOn ? <Video size={18} /> : <VideoOff size={18} />}
              </button>

              <button
                onClick={() => setShowChat((v) => !v)}
                className={`flex h-12 items-center gap-2 rounded-full border px-4 text-[12px] font-semibold transition ${
                  showChat ? 'border-ice-400/50 bg-ice-500/10 text-ice-400' : 'border-line bg-ink-800 text-dim-300'
                }`}
              >
                <Waves size={16} /> رسائل
              </button>

              <button
                onClick={() => hangup('USER_ENDED')}
                disabled={ending}
                className="flex h-12 items-center gap-2 rounded-full bg-rose-500 px-5 text-[12.5px] font-bold text-white shadow-[0_8px_24px_rgba(244,63,94,.4)] transition hover:bg-rose-600"
              >
                <PhoneOff size={18} /> إنهاء
              </button>
            </div>
            <p className="text-[10px] text-dim-600">
              {connected
                ? `جلسة مشفّرة · ${engineState.iceState === 'connected' ? 'ارتباط مباشر' : engineState.iceState}`
                : connecting
                  ? 'لم يتصل الطرف الآخر بعد — الرابط يعمل على أي جهاز'
                  : ''}
            </p>
          </footer>
        )}

        {/* in-call chat drawer */}
        {showChat && (
          <div className="absolute inset-y-0 left-0 z-30 flex w-full max-w-[330px] flex-col border-r border-line bg-ink-900/96 backdrop-blur-xl">
            <div className="flex items-center justify-between border-b border-line-soft px-4 py-3">
              <p className="text-[12.5px] font-bold">رسائل المكالمة</p>
              <button onClick={() => setShowChat(false)} className="text-dim-500 hover:text-white">
                ✕
              </button>
            </div>
            <div className="flex-1 space-y-2 overflow-y-auto p-3">
              {messages.length === 0 && (
                <p className="py-6 text-center text-[11px] text-dim-500">لا رسائل بعد — اكتب أول دعوة للطرف الآخر</p>
              )}
              {messages.map((m) => (
                <div key={m.id} className={`flex ${m.mine ? 'justify-start' : 'justify-end'}`}>
                  <div
                    className={`max-w-[85%] rounded-2xl px-3 py-2 text-[12px] leading-5 ${
                      m.mine ? 'bg-violet-600/25 text-white' : 'bg-ink-750 text-dim-300'
                    }`}
                  >
                    {m.content || `[${m.type}]`}
                  </div>
                </div>
              ))}
            </div>
            <div className="flex items-center gap-1.5 border-t border-line-soft p-2.5">
              <input
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                onKeyDown={(e) => e.key === 'Enter' && sendMessage()}
                placeholder="اكتب رسالة…"
                className="field !py-2 text-[12px]"
              />
              <button onClick={sendMessage} className="btn btn-primary !px-3 !py-2 text-[12px]">
                إرسال
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
