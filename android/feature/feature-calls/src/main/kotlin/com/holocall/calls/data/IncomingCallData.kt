package com.holocall.calls.data

data class IncomingCallData(
    val callId: String,
    val callerId: String,
    val callerName: String,
    val callerUsername: String,
    val callType: String, // AUDIO, VIDEO, HOLOGRAM
    val callerAvatarPreviewKey: String?,
    val callerAvatarModelKey: String?,
    /**
     * Signed GLB URL of the caller's avatar — fetched by IncomingCallActivity
     * so the incoming-call screen shows the CALLER's hologram, concept-style.
     */
    val remoteAvatarUrl: String? = null,
)
