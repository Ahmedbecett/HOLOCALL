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
)
