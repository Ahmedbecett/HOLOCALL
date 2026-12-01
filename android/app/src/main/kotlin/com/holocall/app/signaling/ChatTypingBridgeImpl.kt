package com.holocall.app.signaling

import com.holocall.app.BuildConfig
import com.holocall.messages.presentation.ChatTypingBridge
import com.holocall.network.data.local.TokenManager
import io.socket.client.IO
import io.socket.client.Socket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real typing indicator over the /signaling Socket.IO namespace (JWT-authed):
 * join conversation rooms, emit throttled typing pings, surface the peer's
 * typing state to the chat screen.
 */
@Singleton
class ChatTypingBridgeImpl @Inject constructor(
    private val tokenManager: TokenManager,
) : ChatTypingBridge {

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob(),
    )

    private var socket: Socket? = null
    private var joinedConversationId: String? = null
    private var lastPingAt = 0L
    private var typingSent = false
    private var stopTimer: android.os.Handler? = null
    private var stopRunnable: Runnable? = null

    private val _peerTyping = MutableStateFlow(false)
    override val peerTyping: StateFlow<Boolean> = _peerTyping

    private suspend fun ensureSocket(): Socket? {
        socket?.let { return it }
        return runCatching {
            val token = tokenManager.getAccessToken() ?: return null
            val base = BuildConfig.WS_SIGNALING_URL.trimEnd('/')
            val url = if (base.endsWith("/signaling")) base else "$base/signaling"
            val s = IO.socket(url, IO.Options().apply {
                auth = mapOf("token" to token)
            })
            s.on(Socket.EVENT_CONNECT) { Timber.d("Typing bridge connected") }
            s.on(Socket.EVENT_CONNECT_ERROR) { args ->
                Timber.w("Typing bridge connect error: ${args?.firstOrNull()}")
            }
            s.on("conversation:typing") { args ->
                val data = args?.firstOrNull() as? org.json.JSONObject ?: return@on
                val typing = data.optBoolean("typing", false)
                val conversationId = data.optString("conversationId")
                if (conversationId == joinedConversationId) {
                    _peerTyping.value = typing
                    if (typing) {
                        // Auto-clear after 4s without a new ping.
                        stopRunnable?.let { stopTimer?.removeCallbacks(it) }
                        val r = Runnable { _peerTyping.value = false }
                        stopRunnable = r
                        android.os.Handler(android.os.Looper.getMainLooper()).also { h ->
                            stopTimer = h
                            h.postDelayed(r, 4000)
                        }
                    }
                }
            }
            s.connect()
            socket = s
            s
        }.getOrElse {
            Timber.w("Typing bridge unavailable: ${it.message}")
            null
        }
    }

    override fun start(conversationId: String) {
        joinedConversationId = conversationId
        _peerTyping.value = false
        scope.launch {
            val s = ensureSocket() ?: return@launch
            s.emit("conversation:join", org.json.JSONObject().put("conversationId", conversationId))
        }
    }

    override fun stop() {
        joinedConversationId?.let { id ->
            socket?.emit("conversation:leave", org.json.JSONObject().put("conversationId", id))
        }
        joinedConversationId = null
        _peerTyping.value = false
    }

    override fun notifyTyping() {
        val id = joinedConversationId ?: return
        val now = System.currentTimeMillis()
        if (now - lastPingAt < 1500) return
        lastPingAt = now
        socket?.emit("conversation:typing", org.json.JSONObject()
            .put("conversationId", id)
            .put("typing", true))
        typingSent = true
    }
}
