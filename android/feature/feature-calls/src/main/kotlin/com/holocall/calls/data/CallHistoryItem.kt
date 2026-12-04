package com.holocall.calls.data

data class CallHistoryItem(
    val id: String,
    val contactId: String,
    val contactName: String,
    val callType: String, // AUDIO, VIDEO, HOLOGRAM
    val direction: String, // incoming, outgoing, missed, unknown
    val status: String,
    val timestamp: String,
    val duration: String? = null,
)
