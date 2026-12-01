package com.holocall.messages.presentation

import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * Typing-indicator bridge for a chat screen. Implemented over the
 * authenticated Socket.IO connection in the app module (events:
 * conversation:join / conversation:typing); the default implementation is a
 * no-op so feature modules stay runnable without a live socket.
 */
interface ChatTypingBridge {
    /** Join the conversation room (idempotent). */
    fun start(conversationId: String)

    /** Leave the conversation room. */
    fun stop()

    /** Throttled ping that this user is typing. */
    fun notifyTyping()

    /** True when the peer is currently typing in the joined conversation. */
    val peerTyping: StateFlow<Boolean>
}

/** No-op fallback (typing simply never shows; chat still works). */
open class NoopChatTypingBridge @Inject constructor() : ChatTypingBridge {
    private val flow = kotlinx.coroutines.flow.MutableStateFlow(false)
    override val peerTyping: StateFlow<Boolean> = flow
    override fun start(conversationId: String) {}
    override fun stop() {}
    override fun notifyTyping() {}
}
