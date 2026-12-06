import { NextResponse } from 'next/server';
import { requireSession, fail } from '@/lib/api';

/**
 * ICE servers for WebRTC. STUN always; TURN only when credentials exist in the
 * environment (METERED_TURN_*), reported honestly so the UI can say whether a
 * restrictive network can be traversed.
 */
export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;

    const servers: RTCIceServerLike[] = [
      { urls: ['stun:stun.l.google.com:19302', 'stun:stun1.l.google.com:19302'] },
    ];
    const turnUser = process.env.METERED_TURN_USERNAME;
    const turnPass = process.env.METERED_TURN_PASSWORD;
    const turnHost = process.env.METERED_TURN_HOST || 'global.relay.metered.ca';
    if (turnUser && turnPass) {
      servers.push({
        urls: [
          `turn:${turnHost}:80`,
          `turn:${turnHost}:80?transport=tcp`,
          `turn:${turnHost}:443`,
          `turns:${turnHost}:443?transport=tcp`,
        ],
        username: turnUser,
        credential: turnPass,
      });
    }
    return NextResponse.json({ iceServers: servers, turnAvailable: servers.length > 1 });
  } catch (e) {
    return fail(e);
  }
}

type RTCIceServerLike = {
  urls: string | string[];
  username?: string;
  credential?: string;
};
