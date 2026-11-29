package com.holocall.calls.data

data class ActiveCallData(
    val callId: String,
    val sessionId: String,
    val contactId: String,
    val contactName: String,
    val callType: String,
    val callerAvatarModelKey: String?,
    val callerAvatarPreviewKey: String?,
    val startedAt: Long,
    /**
     * Signed GLB URL of the peer's avatar (from GET /users/{id}/avatar).
     * Fetched asynchronously by CallActivity; null until (or unless) it
     * resolves — the hologram falls back to the procedural humanoid meanwhile.
     */
    val remoteAvatarUrl: String? = null,
    /**
     * The LOCAL camera track — self-view PIP in the Standard Video mode.
     */
    val localVideoTrack: org.webrtc.VideoTrack? = null,
)
