'use client';

/**
 * Signaling + WebRTC for HOLOCALL Live.
 *
 * - `Signal` is a tiny reconnecting WebSocket client (JSON frames over /ws).
 * - `CallEngine` owns one RTCPeerConnection per call: it joins the call room,
 *   exchanges offer/answer/ICE through our own server, and exposes remote
 *   media + connection state to React. No third-party signaling service.
 */

import { apiClient, tokens } from './client';

type Handler = (msg: any) => void;

export class Signaling {
  private ws: WebSocket | null = null;
  private handlers = new Map<string, Set<Handler>>();
  private room: string | null = null;
  private closed = false;
  private retry = 0;

  connect(): Promise<void> {
    return new Promise((resolve, reject) => {
      if (typeof window === 'undefined') return reject(new Error('no window'));
      const token = tokens.access;
      if (!token) return reject(new Error('NO_TOKEN'));
      const proto = location.protocol === 'https:' ? 'wss' : 'ws';
      const ws = new WebSocket(`${proto}://${location.host}/ws?token=${encodeURIComponent(token)}`);
      this.ws = ws;

      const failTimer = setTimeout(() => {
        if (ws.readyState !== WebSocket.OPEN) {
          ws.close();
          reject(new Error('WS_TIMEOUT'));
        }
      }, 8000);

      ws.onopen = () => {
        clearTimeout(failTimer);
        this.retry = 0;
        if (this.room) this.send({ t: 'join', room: this.room });
        resolve();
      };
      ws.onmessage = (ev) => {
        let msg: any;
        try {
          msg = JSON.parse(ev.data);
        } catch {
          return;
        }
        if (msg.t === 'peer-joined' || msg.t === 'joined') this.flush();
        for (const h of this.handlers.get(msg.t) || []) h(msg);
        for (const h of this.handlers.get('*') || []) h(msg);
      };
      ws.onerror = () => {
        clearTimeout(failTimer);
        reject(new Error('WS_ERROR'));
      };
      ws.onclose = () => {
        if (this.closed) return;
        // Reconnect with capped backoff; the call UI shows "reconnecting".
        const delay = Math.min(8000, 500 * 2 ** this.retry++);
        setTimeout(() => this.connect().catch(() => undefined), delay);
      };
    });
  }

  private flush() {}

  on(type: string, handler: Handler): () => void {
    if (!this.handlers.has(type)) this.handlers.set(type, new Set());
    this.handlers.get(type)!.add(handler);
    return () => this.handlers.get(type)?.delete(handler);
  }

  send(payload: Record<string, unknown>) {
    if (this.ws?.readyState === WebSocket.OPEN) {
      this.ws.send(JSON.stringify(payload));
    }
  }

  join(room: string) {
    this.room = room;
    this.send({ t: 'join', room });
  }

  close() {
    this.closed = true;
    this.room = null;
    try {
      this.ws?.close();
    } catch {
      /* already gone */
    }
  }
}

export type CallEngineState = {
  connection: RTCPeerConnectionState | 'idle';
  remoteStream: MediaStream | null;
  localStream: MediaStream | null;
  peerPresent: boolean;
  iceState: RTCIceState;
  error: string | null;
};

type RTCIceState = RTCIceConnectionState | 'idle';

export class CallEngine {
  private pc: RTCPeerConnection | null = null;
  private signal: Signaling;
  private room: string;
  private iceServers: RTCIceServer[];
  private polite: boolean; // the receiver answers; the caller offers
  private makingOffer = false;
  private pendingIce: RTCIceCandidateInit[] = [];
  private remoteSet = false;
  localStream: MediaStream | null = null;
  remoteStream: MediaStream;
  onChange: (state: CallEngineState) => void = () => {};
  private state: CallEngineState = {
    connection: 'idle',
    remoteStream: null,
    localStream: null,
    peerPresent: false,
    iceState: 'idle',
    error: null,
  };

  constructor(room: string, signal: Signaling, iceServers: RTCIceServer[], polite: boolean) {
    this.room = room;
    this.signal = signal;
    this.iceServers = iceServers;
    this.polite = polite;
    this.remoteStream = new MediaStream();
  }

  private emit(patch: Partial<CallEngineState>) {
    this.state = { ...this.state, ...patch };
    this.onChange(this.state);
  }

  async start(withVideo: boolean) {
    try {
      this.localStream = await navigator.mediaDevices.getUserMedia({
        audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
        video: withVideo ? { width: { ideal: 640 }, facingMode: 'user' } : false,
      });
      this.emit({ localStream: this.localStream });
    } catch (e) {
      // Audio-only fallback keeps the call possible when the camera is busy.
      try {
        this.localStream = await navigator.mediaDevices.getUserMedia({ audio: true });
        this.emit({ localStream: this.localStream, error: 'الكاميرا غير متاحة — وضع الصوت فقط' });
      } catch {
        this.emit({
          error: 'لا يمكن الوصول للميكروفون — اسمح بالإذن من إعدادات المتصفح',
          connection: 'failed',
        });
        return;
      }
    }

    const pc = new RTCPeerConnection({ iceServers: this.iceServers, bundlePolicy: 'max-bundle' });
    this.pc = pc;
    for (const track of this.localStream.getTracks()) pc.addTrack(track, this.localStream);
    pc.ontrack = (event) => {
      for (const track of event.streams[0]?.getTracks() || []) {
        if (!this.remoteStream.getTracks().find((t) => t.id === track.id)) {
          this.remoteStream.addTrack(track);
        }
      }
      this.emit({ remoteStream: this.remoteStream });
    };
    pc.onicecandidate = (event) => {
      if (event.candidate) this.signal.send({ t: 'ice', room: this.room, candidate: event.candidate });
    };
    pc.onconnectionstatechange = () => {
      this.emit({ connection: pc.connectionState });
    };
    pc.oniceconnectionstatechange = () => {
      this.emit({ iceState: pc.iceConnectionState });
    };
    pc.onnegotiationneeded = async () => {
      try {
        this.makingOffer = true;
        await pc.setLocalDescription();
        this.signal.send({ t: 'offer', room: this.room, sdp: pc.localDescription });
      } catch (e) {
        this.emit({ error: 'تعذّر بدء الاتصال: ' + (e as Error).message });
      } finally {
        this.makingOffer = false;
      }
    };

    this.signal.join(this.room);
    this.wire();

    // The receiver also offers after a short delay if the caller never does,
    // so a missed "peer-ready" can never leave both sides waiting.
    if (!this.polite) return;
    setTimeout(() => {
      if (this.pc && this.pc.signalingState === 'stable' && pc.getTransceivers().length) {
        // no-op unless nobody offered yet
        if (!this.remoteSet) this.negotiate();
      }
    }, 2500);
  }

  private wire() {
    this.signal.on('offer', async ({ sdp, from }) => {
      if (from === (tokens.user?.id ?? '')) return;
      const pc = this.pc;
      if (!pc) return;
      const offerCollision = this.makingOffer || pc.signalingState !== 'stable';
      if (offerCollision && !this.polite) return;
      this.emit({ peerPresent: true });
      if (offerCollision) {
        await pc.setLocalDescription({ type: 'rollback' }).catch(() => undefined);
      }
      await pc.setRemoteDescription(sdp);
      this.remoteSet = true;
      await this.drainIce();
      await pc.setLocalDescription();
      this.signal.send({ t: 'answer', room: this.room, sdp: pc.localDescription });
    });

    this.signal.on('answer', async ({ sdp }) => {
      const pc = this.pc;
      if (!pc || pc.signalingState !== 'have-local-offer') return;
      this.emit({ peerPresent: true });
      await pc.setRemoteDescription(sdp);
      this.remoteSet = true;
      await this.drainIce();
    });

    this.signal.on('ice', async ({ candidate }) => {
      const pc = this.pc;
      if (!pc || !candidate) return;
      if (!this.remoteSet) {
        this.pendingIce.push(candidate);
        return;
      }
      await pc.addIceCandidate(candidate).catch(() => undefined);
    });

    this.signal.on('peer-joined', () => {
      this.emit({ peerPresent: true });
      if (!this.polite) this.negotiate();
    });

    this.signal.on('peer-left', () => this.emit({ peerPresent: false }));

    this.signal.on('hangup', () => this.emit({ error: 'أنهى الطرف الآخر المكالمة' }));
  }

  private async drainIce() {
    const queued = this.pendingIce;
    this.pendingIce = [];
    for (const candidate of queued) {
      await this.pc?.addIceCandidate(candidate).catch(() => undefined);
    }
  }

  async negotiate() {
    const pc = this.pc;
    if (!pc) return;
    try {
      this.makingOffer = true;
      await pc.setLocalDescription();
      this.signal.send({ t: 'offer', room: this.room, sdp: pc.localDescription });
    } catch {
      /* negotiation retried on next peer-ready */
    } finally {
      this.makingOffer = false;
    }
  }

  setMuted(muted: boolean) {
    this.localStream?.getAudioTracks().forEach((t) => (t.enabled = !muted));
  }

  setVideoEnabled(enabled: boolean) {
    this.localStream?.getVideoTracks().forEach((t) => (t.enabled = enabled));
  }

  /** Live mic level (0..1) for the presence avatar's mouth animation. */
  micLevel(cb: (level: number) => void): () => void {
    const stream = this.localStream;
    if (!stream || !stream.getAudioTracks().length) return () => {};
    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    const ctx = new AudioCtx();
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
      cb(Math.min(1, sum / data.length / 90));
      raf = requestAnimationFrame(tick);
    };
    tick();
    return () => {
      cancelAnimationFrame(raf);
      ctx.close().catch(() => undefined);
    };
  }

  stop() {
    this.signal.send({ t: 'leave', room: this.room });
    this.localStream?.getTracks().forEach((t) => t.stop());
    this.remoteStream.getTracks().forEach((t) => t.stop());
    try {
      this.pc?.close();
    } catch {
      /* already closed */
    }
    this.pc = null;
    this.emit({ connection: 'closed', remoteStream: null, localStream: null, peerPresent: false });
  }
}

export async function loadIceServers(): Promise<{ iceServers: RTCIceServer[]; turnAvailable: boolean }> {
  try {
    const data = await apiClient.ice();
    return { iceServers: data.iceServers as RTCIceServer[], turnAvailable: data.turnAvailable };
  } catch {
    return {
      iceServers: [{ urls: ['stun:stun.l.google.com:19302'] }],
      turnAvailable: false,
    };
  }
}
