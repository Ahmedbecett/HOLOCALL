import {
  WebSocketGateway,
  WebSocketServer,
  SubscribeMessage,
  OnGatewayInit,
  OnGatewayConnection,
  OnGatewayDisconnect,
  ConnectedSocket,
  MessageBody,
} from '@nestjs/websockets';
import { Logger } from '@nestjs/common';
import { JwtService } from '@nestjs/jwt';
import { ConfigService } from '@nestjs/config';
import { Server, Socket } from 'socket.io';
import { CallsService } from '../calls/calls.service';
import { PrismaService } from '../common/prisma/prisma.service';

interface AuthenticatedSocket extends Socket {
  data: { userId?: string };
}

/**
 * WebRTC signaling relay for HOLOCALL calls.
 *
 * Security model:
 *  - Handshake requires a valid access token (client passes it in
 *    socket.io auth: { auth: { token: '<accessToken>' } }).
 *  - Rooms are call IDs. A user may only join a room for a call where they
 *    are the caller or the receiver; signaling events are relayed to the
 *    room only (never to arbitrary socket IDs).
 */
@WebSocketGateway({
  cors: {
    origin: process.env.CORS_ORIGINS ? process.env.CORS_ORIGINS.split(',') : '*',
  },
  namespace: '/signaling',
})
export class SignalingGateway implements OnGatewayInit, OnGatewayConnection, OnGatewayDisconnect {
  @WebSocketServer()
  server: Server;

  private readonly logger = new Logger(SignalingGateway.name);

  constructor(
    private readonly jwtService: JwtService,
    private readonly configService: ConfigService,
    private readonly prisma: PrismaService,
    private readonly callsService: CallsService,
  ) {}

  afterInit() {
    this.logger.log('WebSocket Signaling Gateway initialized');
  }

  async handleConnection(client: AuthenticatedSocket) {
    try {
      const token =
        client.handshake?.auth?.token ||
        client.handshake?.headers?.authorization?.replace(/^Bearer\s+/i, '');

      if (!token) {
        this.logger.warn(`Signaling rejected (no token): ${client.id}`);
        client.emit('auth-error', { message: 'Authentication token required' });
        client.disconnect(true);
        return;
      }

      const payload = await this.jwtService.verifyAsync(token, {
        secret: this.configService.get<string>('JWT_SECRET'),
      });

      client.data.userId = payload.id;
      this.logger.log(`Signaling client connected: user=${payload.id} socket=${client.id}`);
    } catch {
      this.logger.warn(`Signaling rejected (bad token): ${client.id}`);
      client.emit('auth-error', { message: 'Invalid authentication token' });
      client.disconnect(true);
    }
  }

  handleDisconnect(client: AuthenticatedSocket) {
    this.logger.log(
      `Signaling client disconnected: user=${client.data?.userId || 'unknown'} socket=${client.id}`,
    );
  }

  /** Only sockets admitted by join-room or holo-join may relay into a room. */
  private isJoinedRoom(client: AuthenticatedSocket, roomId: unknown): roomId is string {
    return typeof roomId === 'string' && roomId.length > 0 && client.rooms.has(roomId);
  }

  /**
   * Join the signaling room of a call the user participates in.
   */
  @SubscribeMessage('join-room')
  async handleJoinRoom(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string },
  ) {
    const userId = client.data.userId;
    if (!userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (typeof data?.roomId !== 'string' || data.roomId.length === 0) {
      return { event: 'error', data: { message: 'A call room ID is required' } };
    }

    const call = await this.prisma.call.findUnique({
      where: { id: data.roomId },
      select: { callerId: true, receiverId: true, status: true },
    });

    if (
      !call ||
      (call.callerId !== userId && call.receiverId !== userId) ||
      !['INITIATED', 'RINGING', 'CONNECTED'].includes(call.status)
    ) {
      this.logger.warn(`join-room denied: user=${userId} room=${data.roomId}`);
      return { event: 'error', data: { message: 'Not authorized to join this call room' } };
    }

    const roomSockets = await this.server.in(data.roomId).fetchSockets();
    if (roomSockets.some((socket) => socket.data?.userId === userId && socket.id !== client.id)) {
      return {
        event: 'error',
        data: { message: 'This account is already connected to this call' },
      };
    }

    await client.join(data.roomId);
    // Notify the participant who was already waiting in the room.
    client.to(data.roomId).emit('peer-ready', { from: userId });

    // Also notify this socket when the peer joined first. The previous
    // one-way-only handshake deadlocked whenever the caller's signaling socket
    // arrived second: the caller never received peer-ready and therefore never
    // created an SDP offer. API call acceptance and socket startup are
    // asynchronous, so either participant may legitimately join first.
    const otherUserId = call.callerId === userId ? call.receiverId : call.callerId;
    const joinedPeers = await this.server.in(data.roomId).fetchSockets();
    if (
      joinedPeers.some((socket) => socket.id !== client.id && socket.data?.userId === otherUserId)
    ) {
      client.emit('peer-ready', { from: otherUserId });
    }

    this.logger.log(`user=${userId} joined call room ${data.roomId}`);
    return { event: 'room-joined', data: { roomId: data.roomId } };
  }

  /**
   * Messenger-style typing indicators share the authenticated socket:
   * the chat screen joins its conversation room, then emits typing pings
   * (throttled client-side) which are relayed to everyone else in the room.
   */
  @SubscribeMessage('conversation:join')
  async handleConversationJoin(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { conversationId: string },
  ) {
    const userId = client.data.userId;
    if (!userId) return { event: 'error', data: { message: 'Not authenticated' } };

    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId: data.conversationId, userId },
    });
    if (!membership) {
      this.logger.warn(`conversation:join denied: user=${userId} conv=${data.conversationId}`);
      return { event: 'error', data: { message: 'Not a member of this conversation' } };
    }
    const room = `conversation:${data.conversationId}`;
    client.join(room);
    return { event: 'conversation:joined', data: { conversationId: data.conversationId } };
  }

  @SubscribeMessage('conversation:leave')
  handleConversationLeave(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { conversationId: string },
  ) {
    client.leave(`conversation:${data.conversationId}`);
    return { event: 'conversation:left', data: { conversationId: data.conversationId } };
  }

  @SubscribeMessage('conversation:typing')
  async handleConversationTyping(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { conversationId: string; typing: boolean },
  ) {
    const userId = client.data.userId;
    if (!userId) return { event: 'error', data: { message: 'Not authenticated' } };

    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId: data.conversationId, userId },
    });
    if (!membership) return { event: 'error', data: { message: 'Not a member' } };

    client.to(`conversation:${data.conversationId}`).emit('conversation:typing', {
      conversationId: data.conversationId,
      userId,
      typing: data.typing !== false,
    });
    return { ok: true };
  }

  @SubscribeMessage('leave-room')
  handleLeaveRoom(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return { event: 'error', data: { message: 'Join the signaling room before leaving it' } };
    }
    client.leave(data.roomId);
    client.to(data.roomId).emit('peer-left', { from: client.data.userId });
    this.logger.log(`user=${client.data.userId} left room ${data.roomId}`);
    return { event: 'room-left', data: { roomId: data.roomId } };
  }

  @SubscribeMessage('offer')
  handleOffer(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string; offer: { type: string; sdp: string } },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return {
        event: 'error',
        data: { message: 'Join the signaling room before sending an offer' },
      };
    }
    client.to(data.roomId).emit('offer', {
      offer: data.offer,
      from: client.data.userId,
    });
    return { ok: true };
  }

  @SubscribeMessage('answer')
  handleAnswer(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string; answer: { type: string; sdp: string } },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return {
        event: 'error',
        data: { message: 'Join the signaling room before sending an answer' },
      };
    }
    client.to(data.roomId).emit('answer', {
      answer: data.answer,
      from: client.data.userId,
    });
    return { ok: true };
  }

  @SubscribeMessage('ice-candidate')
  handleIceCandidate(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string; candidate: unknown },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return { event: 'error', data: { message: 'Join the signaling room before sending ICE' } };
    }
    client.to(data.roomId).emit('ice-candidate', {
      candidate: data.candidate,
      from: client.data.userId,
    });
    return { ok: true };
  }

  @SubscribeMessage('call-ended')
  async handleCallEnded(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string },
  ) {
    const userId = client.data.userId;
    if (!userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return { event: 'error', data: { message: 'Join the call room before ending it' } };
    }

    try {
      // Persist the terminal state and close sessions even if the HTTP request
      // from a closing Android Activity is cancelled or the network drops.
      await this.callsService.endCall(userId, data.roomId);
    } catch (error) {
      this.logger.warn(`call-ended persistence failed for ${data.roomId}: ${String(error)}`);
      return { event: 'error', data: { message: 'Call end could not be saved' } };
    }

    client.to(data.roomId).emit('call-ended', { from: userId });
    return { event: 'call-ended', data: { roomId: data.roomId } };
  }

  /**
   * Holographic Presence device mirror (Phase C): the sender's own device
   * info — shared ONLY when the user enabled consent in Settings. Strictly
   * whitelisted fields with hard length caps (no tokens, no identifiers,
   * no free-form payloads), relayed inside the call room only. Delivered
   * over the signaling channel deliberately: zero DB writes, zero schema
   * changes, nothing persisted anywhere.
   */
  /**
   * Real-time motion frames for 3D video calls.
   *
   * The sender's phone runs MediaPipe Face/Pose/Hand landmarkers on its own
   * camera frames and packs the result into a compact Base64 packet (~250 B).
   * The server only relays it inside the call room: no DB write, no schema, no
   * storage, and hard caps so a peer cannot flood the room or inject payloads.
   */
  @SubscribeMessage('motion')
  handleMotion(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string; frame?: unknown },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return { event: 'error', data: { message: 'Join the call room before sending motion' } };
    }
    const frame = typeof data?.frame === 'string' ? data.frame : '';
    // 1400 chars ≈ 900 packed bytes: exactly one MotionPacket (Android refuses
    // anything larger too, so both ends agree on the bound).
    if (frame.length === 0 || frame.length > 1400) {
      return { event: 'error', data: { message: 'Invalid motion frame' } };
    }
    if (!/^[A-Za-z0-9+/=]+$/.test(frame)) {
      return { event: 'error', data: { message: 'Invalid motion frame' } };
    }
    client.to(data.roomId).emit('motion', { frame, from: client.data.userId });
    return { event: 'motion', data: { roomId: data.roomId } };
  }

  @SubscribeMessage('device-info')
  handleDeviceInfo(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string; device?: unknown },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return {
        event: 'error',
        data: { message: 'Join the signaling room before sharing device info' },
      };
    }
    const raw = (data?.device ?? {}) as Record<string, unknown>;
    const str = (v: unknown, max: number) =>
      typeof v === 'string' && v.trim().length > 0 ? v.trim().slice(0, max) : null;
    const device = {
      manufacturer: str(raw.manufacturer, 40),
      model: str(raw.model, 60),
      battery:
        typeof raw.battery === 'number'
          ? Math.round(Math.max(0, Math.min(100, raw.battery)))
          : null,
      charging: typeof raw.charging === 'boolean' ? raw.charging : null,
    };
    client.to(data.roomId).emit('device-info', {
      device,
      from: client.data.userId,
    });
  }

  /**
   * Live microphone amplitude (0..1) from the speaker — drives the remote
   * hologram's lip-sync (Phase B1). Tiny payload, ~15 msgs/sec; relayed
   * inside the call room only, level clamped for safety.
   */

  /**
   * HOLO Rooms (stage E): voice presence inside a persistent room. Same
   * WebRTC primitives as calls (peer-ready / offer / answer / ice /
   * speaking-level / presence) but the channel is a rooms-table id and the
   * gate is room membership instead of a 1:1 call pair.
   */
  @SubscribeMessage('holo-join')
  async handleHoloJoin(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string },
  ) {
    const userId = client.data.userId;
    if (!userId) return { event: 'error', data: { message: 'Not authenticated' } };
    const room = await this.prisma.room.findUnique({ where: { id: data?.roomId } });
    if (!room || !room.isActive) {
      return { event: 'error', data: { message: 'Room not found or ended' } };
    }
    const participant = await this.prisma.roomParticipant.findUnique({
      where: { roomId_userId: { roomId: room.id, userId } },
    });
    if (!participant || participant.leftAt) {
      this.logger.warn(`holo-join denied: user=${userId} room=${room.id}`);
      return { event: 'error', data: { message: 'Join the room via REST first' } };
    }
    client.join(room.id);
    client.to(room.id).emit('peer-ready', { from: userId, room: room.id, role: participant.role });
    return { event: 'holo-joined', data: { roomId: room.id, role: participant.role } };
  }

  @SubscribeMessage('holo-leave')
  async handleHoloLeave(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string },
  ) {
    const userId = client.data.userId;
    if (!userId) return { event: 'error', data: { message: 'Not authenticated' } };
    client.leave(data?.roomId);
    client.to(data?.roomId).emit('peer-left', { from: userId, room: data?.roomId });
    return { event: 'holo-left', data: { roomId: data?.roomId } };
  }

  @SubscribeMessage('speaking-level')
  handleSpeakingLevel(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string; level: number },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return {
        event: 'error',
        data: { message: 'Join the signaling room before sending presence' },
      };
    }
    const level = typeof data?.level === 'number' ? Math.max(0, Math.min(1, data.level)) : 0;
    client.to(data.roomId).emit('speaking-level', {
      level,
      from: client.data.userId,
    });
  }

  /**
   * Facial presence (Phase B2): head yaw/roll in degrees and smile 0..1 —
   * makes the remote hologram mirror the real person's head. ~8 msgs/sec,
   * relayed inside the call room only, all values clamped.
   */
  @SubscribeMessage('presence')
  handlePresence(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody()
    data: {
      roomId: string;
      y: number;
      r: number;
      s: number;
      p?: number;
      le?: number;
      re?: number;
    },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return {
        event: 'error',
        data: { message: 'Join the signaling room before sending presence' },
      };
    }
    const clamp = (v: unknown, min: number, max: number) =>
      typeof v === 'number' ? Math.max(min, Math.min(max, v)) : 0;
    client.to(data.roomId).emit('presence', {
      y: clamp(data?.y, -45, 45),
      r: clamp(data?.r, -45, 45),
      s: clamp(data?.s, 0, 1),
      p: clamp(data?.p, -25, 25),
      le: typeof data?.le === 'number' ? clamp(data.le, 0, 1) : 1,
      re: typeof data?.re === 'number' ? clamp(data.re, 0, 1) : 1,
      from: client.data.userId,
    });
  }
  /**
   * REAL HUMAN 3D PRESENCE — consent handshake (SYSTEM B).
   *
   * The viewer asks the peer before the peer's real likeness is projected as a
   * 3D hologram. Nothing is rendered until the peer explicitly answers, and a
   * refusal falls back to the normal video call. Relayed inside the call room
   * only; never stored.
   */
  @SubscribeMessage('presence-request')
  handlePresenceRequest(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return {
        event: 'error',
        data: { message: 'Join the signaling room before requesting 3D presence' },
      };
    }
    client.to(data.roomId).emit('presence-request', { from: client.data.userId });
  }

  @SubscribeMessage('presence-consent')
  handlePresenceConsent(
    @ConnectedSocket() client: AuthenticatedSocket,
    @MessageBody() data: { roomId: string; allowed: boolean },
  ) {
    if (!client.data.userId) return { event: 'error', data: { message: 'Not authenticated' } };
    if (!this.isJoinedRoom(client, data?.roomId)) {
      return {
        event: 'error',
        data: { message: 'Join the signaling room before answering 3D presence' },
      };
    }
    client.to(data.roomId).emit('presence-consent', {
      from: client.data.userId,
      allowed: data?.allowed === true,
    });
  }
}
