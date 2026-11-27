package com.holocall.calls.data

data class IncomingCallData(
    val callId: String,
    val callerId: String,
    val callerName: String,
    val callerUsername: String,
    val callType: String, // AUDIO, VIDEO, HOLOGRAM
    val callerAvatarPreviewKey: String?,
    val callerAvatarModelKey: String?,
)
