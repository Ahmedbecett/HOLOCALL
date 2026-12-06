'use client';

/** Browser-side API client: token storage, auto-refresh, typed endpoints. */

export type Me = {
  user: {
    id: string;
    username: string;
    display_name: string | null;
    displayName: string;
    email: string;
    bio: string | null;
    language: string | null;
    privacySettings: Record<string, unknown>;
    avatarStatus: string | null;
    created_at: string;
  };
  counts: { friends: number; unread: number; missed: number };
};

export type Contact = {
  id: string;
  username: string;
  displayName: string;
  online: boolean;
  lastSeenAt: string | null;
  avatarStatus: string | null;
  unread: number;
  lastMessage: string | null;
  lastMessageAt: string | null;
};

export type PendingRequest = { friendshipId: string; username: string; displayName: string };

export type Conversation = {
  id: string;
  type: 'DIRECT' | 'GROUP';
  pinned: boolean;
  peer: { id: string; displayName: string; username: string } | null;
  memberCount: number;
  unread: number;
  lastMessage: {
    content: string | null;
    type: string;
    senderId: string;
    mine: boolean;
    at: string;
  } | null;
};

export type ChatMessage = {
  id: string;
  senderId: string;
  senderName: string;
  type: string;
  content: string | null;
  mediaKey: string | null;
  readAt: string | null;
  createdAt: string;
  mine: boolean;
};

export type CallRecord = {
  id: string;
  callType: 'AUDIO' | 'VIDEO' | 'HOLOGRAM';
  status: string;
  direction: 'incoming' | 'outgoing';
  createdAt: string;
  answeredAt: string | null;
  endedAt: string | null;
  peer: { id: string; displayName: string; username: string };
};

export type LiveCall = {
  id: string;
  callType: 'AUDIO' | 'VIDEO' | 'HOLOGRAM';
  status: string;
  isCaller: boolean;
  meId: string;
  peer: { id: string; displayName: string; username: string };
  createdAt: string;
  answeredAt: string | null;
  endedAt: string | null;
  endReason: string | null;
};

const ACCESS = 'hc_access';
const REFRESH = 'hc_refresh';
const USER = 'hc_user';

export const tokens = {
  get access() {
    return typeof window === 'undefined' ? null : localStorage.getItem(ACCESS);
  },
  get refresh() {
    return typeof window === 'undefined' ? null : localStorage.getItem(REFRESH);
  },
  get user(): { id: string; username: string; displayName: string } | null {
    if (typeof window === 'undefined') return null;
    try {
      return JSON.parse(localStorage.getItem(USER) || 'null');
    } catch {
      return null;
    }
  },
  save(data: { accessToken: string; refreshToken: string; user?: unknown }) {
    localStorage.setItem(ACCESS, data.accessToken);
    localStorage.setItem(REFRESH, data.refreshToken);
    if (data.user) localStorage.setItem(USER, JSON.stringify(data.user));
  },
  clear() {
    localStorage.removeItem(ACCESS);
    localStorage.removeItem(REFRESH);
    localStorage.removeItem(USER);
  },
};

export class ApiFailure extends Error {
  code: string;
  status: number;
  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

let refreshing: Promise<boolean> | null = null;

async function refreshTokens(): Promise<boolean> {
  if (refreshing) return refreshing;
  const token = tokens.refresh;
  if (!token) return false;
  refreshing = (async () => {
    try {
      const res = await fetch('/api/auth/refresh', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ refreshToken: token }),
      });
      if (!res.ok) return false;
      const data = await res.json();
      tokens.save(data);
      return true;
    } catch {
      return false;
    } finally {
      refreshing = null;
    }
  })();
  return refreshing;
}

export async function api<T>(
  path: string,
  init: RequestInit & { json?: unknown } = {},
): Promise<T> {
  const { json, ...rest } = init;
  const headers = new Headers(rest.headers);
  const access = tokens.access;
  if (access) headers.set('authorization', `Bearer ${access}`);
  if (json !== undefined) headers.set('content-type', 'application/json');

  const send = () =>
    fetch(path, { ...rest, headers, body: json !== undefined ? JSON.stringify(json) : rest.body });

  let res = await send();
  if (res.status === 401 && tokens.refresh) {
    const ok = await refreshTokens();
    if (ok) {
      headers.set('authorization', `Bearer ${tokens.access}`);
      res = await send();
    }
  }

  if (!res.ok) {
    let code = 'HTTP_' + res.status;
    let message = 'تعذّر إكمال الطلب';
    try {
      const data = await res.json();
      if (data?.error) {
        code = data.error.code || code;
        message = data.error.message || message;
      }
    } catch {
      /* non-JSON error page */
    }
    throw new ApiFailure(res.status, code, message);
  }
  if (res.status === 204) return undefined as T;
  return (await res.json()) as T;
}

/* ---------------------------- typed endpoints ---------------------------- */

export const apiClient = {
  login: (email: string, password: string) =>
    api<{ user: { id: string; username: string; displayName: string }; accessToken: string; refreshToken: string }>(
      '/api/auth/login',
      { method: 'POST', json: { email, password } },
    ),
  register: (input: { username: string; email: string; password: string; displayName?: string }) =>
    api<{ user: { id: string; username: string; displayName: string }; accessToken: string; refreshToken: string }>(
      '/api/auth/register',
      { method: 'POST', json: { ...input, language: 'ar' } },
    ),
  me: () => api<Me>('/api/me'),
  updateMe: (input: Record<string, unknown>) => api<{ ok: true }>('/api/me', { method: 'PATCH', json: input }),
  contacts: () => api<{ contacts: Contact[]; pending: PendingRequest[] }>('/api/contacts'),
  contactAction: (input: Record<string, unknown>) =>
    api<{ ok: true; status: string }>('/api/contacts', { method: 'POST', json: input }),
  search: (term: string) =>
    api<{
      results: {
        id: string;
        username: string;
        displayName: string;
        online: boolean;
        relation: 'self' | 'friend' | 'request_sent' | 'request_received' | 'none';
        friendshipId: string | null;
      }[];
    }>(`/api/contacts/search?q=${encodeURIComponent(term)}`),
  conversations: () => api<{ conversations: Conversation[] }>('/api/conversations'),
  openConversation: (userId: string) =>
    api<{ conversationId: string; created: boolean }>('/api/conversations', {
      method: 'POST',
      json: { userId },
    }),
  messages: (id: string) => api<{ messages: ChatMessage[] }>(`/api/conversations/${id}`),
  send: (id: string, input: { content?: string; type?: string }) =>
    api<{ message: ChatMessage }>(`/api/conversations/${id}`, { method: 'POST', json: input }),
  markRead: (id: string) =>
    api<{ ok: true; marked: number }>(`/api/conversations/${id}`, {
      method: 'PATCH',
      json: { action: 'read' },
    }),
  pin: (id: string) =>
    api<{ ok: true; pinned: boolean }>(`/api/conversations/${id}`, {
      method: 'PATCH',
      json: { action: 'pin' },
    }),
  startCall: (receiverId: string, callType: string) =>
    api<{ callId: string; status: string; peer: { id: string; displayName: string } }>('/api/calls', {
      method: 'POST',
      json: { receiverId, callType },
    }),
  callState: (id: string) => api<{ call: LiveCall }>(`/api/calls/${id}`),
  callAction: (id: string, action: 'accept' | 'reject' | 'end') =>
    api<{ ok: true; status: string }>(`/api/calls/${id}`, { method: 'POST', json: { action } }),
  incoming: () =>
    api<{
      call: {
        callId: string;
        callType: 'AUDIO' | 'VIDEO' | 'HOLOGRAM';
        status: string;
        callerId: string;
        callerName: string;
        callerUsername: string;
      } | null;
    }>('/api/calls/incoming'),
  callHistory: () => api<{ calls: CallRecord[] }>('/api/calls'),
  ice: () =>
    api<{ iceServers: { urls: string | string[]; username?: string; credential?: string }[]; turnAvailable: boolean }>(
      '/api/ice',
    ),
  stats: () =>
    api<{
      totals: { friends: number; messages: number; callMinutes: number; calls: number; missed: number };
      week: { day: string; calls: number; messages: number }[];
    }>('/api/stats'),
  aiChat: (personaId: string, messages: { role: 'user' | 'assistant'; text: string }[], language: string) =>
    api<{
      reply: string;
      provider: string;
      personaId: string;
      personaName: string;
      note?: string;
      latencyMs: number;
    }>('/api/ai/chat', { method: 'POST', json: { personaId, messages, language } }),
  heartbeat: () => api<{ ok: true; online: boolean }>('/api/presence', { method: 'POST', json: { online: true } }),
  presence: () =>
    api<{ presence: { userId: string; online: boolean; lastSeenAt: string | null }[] }>('/api/presence'),
  shareDevice: (input: Record<string, unknown>) =>
    api<{ ok: true; consent: boolean }>('/api/presence', { method: 'PUT', json: input }),
  health: () => api<Record<string, unknown>>('/api/health'),
};

/* ------------------------------ tiny helpers ----------------------------- */

export function timeAgo(iso: string | null | undefined, lang: 'ar' | 'en' = 'ar'): string {
  if (!iso) return '—';
  const diff = Date.now() - new Date(iso).getTime();
  const mins = Math.floor(diff / 60000);
  if (mins < 1) return lang === 'ar' ? 'الآن' : 'now';
  if (mins < 60) return lang === 'ar' ? `قبل ${mins} د` : `${mins}m ago`;
  const hours = Math.floor(mins / 60);
  if (hours < 24) return lang === 'ar' ? `قبل ${hours} س` : `${hours}h ago`;
  const days = Math.floor(hours / 24);
  if (days < 7) return lang === 'ar' ? `قبل ${days} ي` : `${days}d ago`;
  return new Date(iso).toLocaleDateString(lang === 'ar' ? 'ar' : 'en-GB', {
    day: 'numeric',
    month: 'short',
  });
}

export function clock(seconds: number): string {
  const m = Math.floor(seconds / 60)
    .toString()
    .padStart(2, '0');
  const s = Math.floor(seconds % 60)
    .toString()
    .padStart(2, '0');
  return `${m}:${s}`;
}

export function initials(name: string): string {
  const parts = name.trim().split(/\s+/);
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

export function hue(input: string): number {
  let h = 0;
  for (let i = 0; i < input.length; i++) h = (h * 31 + input.charCodeAt(i)) % 360;
  return h;
}
