package com.holocall.app.signaling

import io.socket.client.Ack
import io.socket.client.IO
import io.socket.client.Socket
import org.json.JSONObject
import timber.log.Timber

/**
 * Socket.IO signaling client for HOLOCALL calls.
 *
 * Mirrors backend/src/signaling/signaling.gateway.ts exactly:
 *  - Namespace: /signaling
 *  - Handshake auth: { token: <accessToken> } — the gateway verifies the JWT
 *    on connection and rejects/disconnects without it (event: "auth-error").
 *  - Rooms are call IDs; only the caller/receiver of that call may join.
 *
 * client -> server: join-room {roomId}, leave-room {roomId},
 *                   offer {roomId, offer:{type,sdp}},
 *                   answer {roomId, answer:{type,sdp}},
 *                   ice-candidate {roomId, candidate},
 *                   call-ended {roomId}
 * server -> client: peer-ready {from}, peer-left {from},
 *                   offer {offer, from}, answer {answer, from},
 *                   ice-candidate {candidate, from}, call-ended {from}
 */
class SignalingClient(
    serverUrl: String,
    private val accessToken: String,
) {

    interface Listener {
        /** The other participant joined the room (peer-ready {from}). */
        fun onPeerReady(from: String)

        /** Callee receives the caller's SDP offer. */
        fun onOffer(type: String, sdp: String, from: String)

        /** Caller receives the callee's SDP answer. */
        fun onAnswer(type: String, sdp: String, from: String)

        /** Trickle ICE candidate from the peer (raw JSON, gateway-relayed). */
        fun onIceCandidate(candidate: JSONObject, from: String)

        /** The peer hung up (call-ended {from}). */
        fun onCallEnded(from: String)

        /** Peer's live microphone level 0..1 (drives the hologram lip-sync). */
        fun onSpeakingLevel(level: Float) {}

        /** Peer's facial presence: head yaw/roll in degrees (-35..35) + smile 0..1. */
        fun onPresence(yaw: Float, roll: Float, smile: Float) {}

        /** Peer motion frame (Base64 of a binary MotionPacket); null = invalid. */
        fun onMotion(encoded: String) {}

        /** SYSTEM B consent: the peer asks to project MY likeness in 3D. */
        fun onPresenceRequest(from: String) {}

        /** SYSTEM B consent answer from the peer (allowed = I may show them in 3D). */
        fun onPresenceConsent(from: String, allowed: Boolean) {}

        /**
         * Peer's device mirror (battery/manufacturer/model) — delivered
         * only when the PEER enabled the share consent in their Settings.
         */
        fun onDeviceInfo(device: JSONObject) {}

        /** JWT invalid/missing — the server will disconnect us. */
        fun onAuthError(message: String)

        /** Transport disconnected. */
        fun onDisconnected(reason: String)

        /** Successfully joined the call room — safe to send room-scoped events. */
        fun onRoomJoined(roomId: String) {}

        /** Joining the room failed (e.g. not authorized, stale call). */
        fun onRoomJoinError(message: String) {}
    }

    private val socket: Socket
    private var listener: Listener? = null
    private val handlers = mutableMapOf<String, io.socket.emitter.Emitter.Listener>()
    private val roomLock = Any()
    private var desiredRoomId: String? = null
    private var connected = false
    private var connectionGeneration = 0L
    private var joinedGeneration = -1L

    init {
        // The gateway is mounted on the /signaling namespace.
        val namespaceUrl = if (serverUrl.endsWith("/signaling")) {
            serverUrl.trimEnd('/')
        } else {
            serverUrl.trimEnd('/') + "/signaling"
        }

        socket = IO.socket(namespaceUrl, IO.Options().apply {
            // Backend reads client.handshake.auth.token to authenticate.
            auth = mapOf("token" to accessToken)
        })
    }

    fun connect(listener: Listener) {
        this.listener = listener

        on(Socket.EVENT_CONNECT) {
            synchronized(roomLock) {
                connected = true
                connectionGeneration += 1
                joinedGeneration = -1L
                joinDesiredRoomIfNeeded()
            }
            Timber.d("Signaling connected")
        }
        on(Socket.EVENT_DISCONNECT) { args ->
            synchronized(roomLock) {
                connected = false
                joinedGeneration = -1L
            }
            val reason = args?.firstOrNull()?.toString() ?: "unknown"
            Timber.w("Signaling disconnected: $reason")
            listener.onDisconnected(reason)
        }
        on(Socket.EVENT_CONNECT_ERROR) { args ->
            Timber.w("Signaling connect error: ${args?.firstOrNull()}")
        }
        on("auth-error") { args ->
            val data = args?.firstOrNull() as? JSONObject
            listener.onAuthError(data?.optString("message") ?: "Authentication error")
        }
        on("error") { args ->
            val data = args?.firstOrNull() as? JSONObject
            val msg = data?.optString("message") ?: args?.firstOrNull()?.toString() ?: "Unknown signaling error"
            Timber.w("Signaling error event: $msg")
            listener.onRoomJoinError(msg)
        }
        on("peer-ready") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            listener.onPeerReady(data.optString("from"))
        }
        on("peer-left") { _ ->
            // Informational only; call-ended drives teardown.
        }
        on("offer") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            val offer = data.optJSONObject("offer") ?: return@on
            listener.onOffer(offer.optString("type"), offer.optString("sdp"), data.optString("from"))
        }
        on("answer") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            val answer = data.optJSONObject("answer") ?: return@on
            listener.onAnswer(answer.optString("type"), answer.optString("sdp"), data.optString("from"))
        }
        on("ice-candidate") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            val candidate = data.optJSONObject("candidate") ?: return@on
            listener.onIceCandidate(candidate, data.optString("from"))
        }
        on("call-ended") { args ->
            val data = args?.firstOrNull() as? JSONObject
            listener.onCallEnded(data?.optString("from") ?: "")
        }
        on("speaking-level") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            listener.onSpeakingLevel(data.optDouble("level", 0.0).toFloat())
        }
        on("motion") { args ->
            val payload = args?.firstOrNull() as? JSONObject
            val encoded = payload?.optString("frame")
            if (!encoded.isNullOrBlank()) listener.onMotion(encoded)
        }
        on("presence") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            listener.onPresence(
                data.optDouble("y", 0.0).toFloat(),
                data.optDouble("r", 0.0).toFloat(),
                data.optDouble("s", 0.0).toFloat(),
            )
        }
        on("presence-request") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            listener.onPresenceRequest(data.optString("from", ""))
        }
        on("presence-consent") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            listener.onPresenceConsent(
                data.optString("from", ""),
                data.optBoolean("allowed", false),
            )
        }
        on("device-info") { args ->
            val data = args?.firstOrNull() as? JSONObject ?: return@on
            val device = data.optJSONObject("device") ?: return@on
            listener.onDeviceInfo(device)
        }

        socket.connect()
    }

    fun joinRoom(roomId: String) {
        synchronized(roomLock) {
            desiredRoomId = roomId
            joinDesiredRoomIfNeeded()
        }
    }

    fun leaveRoom(roomId: String) {
        synchronized(roomLock) {
            if (desiredRoomId == roomId) {
                desiredRoomId = null
                joinedGeneration = -1L
                if (connected) emit("leave-room", roomId)
            }
        }
    }

    /** Rejoin once per Socket.IO connection; a transient reconnect keeps the call room. */
    private fun joinDesiredRoomIfNeeded() {
        val roomId = desiredRoomId ?: return
        if (!connected || joinedGeneration == connectionGeneration) return
        // Mark before emitting so a concurrent joinRoom() cannot duplicate this join.
        joinedGeneration = connectionGeneration
        emit("join-room", roomId, ack = { args ->
            Timber.d("join-room ack: ${args?.firstOrNull()}")
            val first = args?.firstOrNull()
            if (first is org.json.JSONObject) {
                when (first.optString("event")) {
                    "room-joined" -> {
                        val rid = first.optJSONObject("data")?.optString("roomId") ?: roomId
                        listener?.onRoomJoined(rid)
                    }
                    "error" -> {
                        val msg = first.optJSONObject("data")?.optString("message") ?: first.optString("message", "Join failed")
                        Timber.w("join-room denied: $msg")
                        listener?.onRoomJoinError(msg)
                        // Allow retry: reset generation so next connect or explicit join can retry
                        synchronized(roomLock) { joinedGeneration = -1L }
                    }
                }
            }
        })
    }

    fun sendOffer(roomId: String, type: String, sdp: String) {
        emit("offer", roomId, "offer" to JSONObject().apply {
            put("type", type)
            put("sdp", sdp)
        })
    }

    fun sendAnswer(roomId: String, type: String, sdp: String) {
        emit("answer", roomId, "answer" to JSONObject().apply {
            put("type", type)
            put("sdp", sdp)
        })
    }

    fun sendIceCandidate(roomId: String, candidate: JSONObject) {
        emit("ice-candidate", roomId, "candidate" to candidate)
    }

    fun sendCallEnded(roomId: String) {
        emit("call-ended", roomId)
    }

    /** Live mouth amplitude 0..1 — powers the remote hologram's lip-sync. */
    fun sendSpeakingLevel(roomId: String, level: Float) {
        emit("speaking-level", roomId, "level" to level.toDouble())
    }

    /** Facial presence (head yaw/roll degrees, smile 0..1) for the peer hologram. */
    fun sendPresence(roomId: String, yaw: Float, roll: Float, smile: Float) {
        emit(
            "presence",
            roomId,
            "y" to yaw.toDouble(),
            "r" to roll.toDouble(),
            "s" to smile.toDouble(),
        )
    }

    /** SYSTEM B: ask the peer to allow their real likeness as a 3D hologram. */
    /**
     * Motion frame for the peer. Rate-limited by the caller; the server relays
     * it inside the call room only and never stores it.
     */
    fun sendMotion(roomId: String, encodedFrame: String) {
        emit("motion", roomId, "frame" to encodedFrame)
    }

    fun sendPresenceRequest(roomId: String) {
        emit("presence-request", roomId)
    }

    /** SYSTEM B: answer a peer's 3D presence request (allow / refuse). */
    fun sendPresenceConsent(roomId: String, allowed: Boolean) {
        emit("presence-consent", roomId, "allowed" to allowed)
    }

    /** Device mirror payload (consent-gated on the SENDER side in Settings). */
    fun sendDeviceInfo(roomId: String, device: JSONObject) {
        emit("device-info", roomId, "device" to device)
    }

    fun disconnect() {
        synchronized(roomLock) {
            connected = false
            desiredRoomId = null
            joinedGeneration = -1L
        }
        try {
            handlers.forEach { (event, listener) -> socket.off(event, listener) }
            handlers.clear()
            socket.disconnect()
        } catch (t: Throwable) {
            Timber.w(t, "Signaling disconnect failed")
        }
    }

    private fun on(event: String, handler: (args: Array<Any>?) -> Unit) {
        val emitterListener = io.socket.emitter.Emitter.Listener { args -> handler(args) }
        handlers[event] = emitterListener
        socket.on(event, emitterListener)
    }

    private fun emit(event: String, roomId: String, vararg payload: Pair<String, Any>, ack: Ack? = null) {
        val json = JSONObject().apply {
            put("roomId", roomId)
            payload.forEach { (key, value) -> put(key, value) }
        }
        if (ack != null) {
            socket.emit(event, json, ack)
        } else {
            socket.emit(event, json)
        }
    }
}
