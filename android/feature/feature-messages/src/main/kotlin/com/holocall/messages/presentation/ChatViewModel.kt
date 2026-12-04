package com.holocall.messages.presentation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.local.AudioCaptureCoordinator
import com.holocall.network.data.model.MessageResponse
import com.holocall.network.data.model.AiSummarizeRequest
import com.holocall.network.data.model.AiTranslateRequest
import com.holocall.network.data.model.ReactMessageRequest
import com.holocall.network.data.model.SendMessageRequest
import com.holocall.network.data.model.MediaUploadResponse
import com.holocall.network.data.model.CreateReportRequest
import com.holocall.network.data.model.RephraseRequest
import com.holocall.network.data.model.SuggestRepliesRequest
import com.holocall.network.data.model.TranscribeRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import timber.log.Timber
import java.io.File
import javax.inject.Inject

/** One renderable chat row. */
data class ChatMessage(
    val id: String,
    val senderId: String,
    val mine: Boolean,
    val type: String, // TEXT | AUDIO | LOCATION | IMAGE | FILE | SYSTEM
    val text: String?,
    val mediaStorageKey: String?, // "db:<uuid>" for private uploaded media
    val mediaMimeType: String? = null,
    val mediaFileName: String? = null,
    val mediaSizeBytes: Int? = null,
    val latitude: Double?,
    val longitude: Double?,
    val durationSec: Int?,
    val createdAt: String,
    val readAt: String? = null,
    /** Sender display name (groups); null in 1:1 chats. */
    val senderName: String? = null,
    /** Quoted-message block (reply feature). */
    val replyToId: String? = null,
    val replyToPreview: String? = null,
    val replyToSender: String? = null,
    /** userId -> emoji, stored inside the message payload by the backend. */
    val reactions: Map<String, String> = emptyMap(),
)

data class ChatState(
    val loading: Boolean = true,
    val messages: List<ChatMessage> = emptyList(),
    val error: String? = null,
    val sending: Boolean = false,
    // A WebRTC call and a voice-note MediaRecorder must never own the mic together.
    val callActive: Boolean = false,
    // Voice notes: capture, pause/resume, preview and waveform before upload.
    val recording: Boolean = false,
    val recordingPaused: Boolean = false,
    val recordingMs: Long = 0,
    val voiceLevels: List<Float> = emptyList(),
    val voicePreviewAvailable: Boolean = false,
    val voicePreviewDurationMs: Long = 0,
    val voicePreviewPlaying: Boolean = false,
    val uploadingVoice: Boolean = false,
    // Playback
    val playingMessageId: String? = null,
    // Other participant
    val peerName: String = "",
    // Location permission granted?
    val hasLocationPermission: Boolean = false,
    // ===== Messenger-grade chat features =====
    val isGroup: Boolean = false,
    /** Display title: group members' names or the peer name. */
    val conversationTitle: String? = null,
    /** Message currently being replied to (bar above the composer). */
    val replyTo: ChatMessage? = null,
    /** Typing indicator from the peer (WebSocket bridge). */
    val peerTyping: Boolean = false,
    /** Peer presence dot in the header (from real contacts list). */
    val peerOnline: Boolean = false,
    val peerProfileImage: String? = null,
    /** Nickname this user gave the peer (Messenger "nicknames"). */
    val peerNickname: String? = null,
    /** HOLOCALL AI: result dialog text / loading. */
    val aiLoading: Boolean = false,
    val aiResult: String? = null,
    /** Forward dialog: real conversations to forward into. */
    val forwardTargets: List<Pair<String, String>> = emptyList(),
    val showForwardDialog: Boolean = false,
    /** Long-press action sheet target. */
    val actionTarget: ChatMessage? = null,
    // ===== Stage B: AI reply suggestions / rephrase =====
    val suggestions: List<String> = emptyList(),
    val suggestionsLoading: Boolean = false,
    val rephrasedPreview: String? = null,
    // ===== Stage B: voice-note tools (STT + summary) =====
    val voiceToolLoadingFor: String? = null,
    val voiceToolResult: VoiceToolResult? = null,
    // ===== Stage A: scheduled send confirmation =====
    val scheduledNotice: String? = null,
)

/** Result of transcribe / summarize-voice on a voice note (honest ok/reason). */
data class VoiceToolResult(
    val messageId: String,
    val transcript: String?,
    val summary: String?,
    val ok: Boolean,
    val reason: String? = null,
)

/**
 * Chat detail ViewModel: text + voice notes + location sharing.
 * Polls GET conversations/:id/messages every 5s only while the chat is visible;
 * returning from another screen refreshes immediately.
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val apiClient: HolocallApiClient,
    tokenManager: com.holocall.network.data.local.TokenManager,
    private val typingBridge: ChatTypingBridge,
    private val audioCaptureCoordinator: AudioCaptureCoordinator,
) : ViewModel() {

    private companion object {
        const val MAX_VOICE_NOTE_MS = 120_000L
        const val VOICE_PREVIEW_ID = "__voice_preview__"
    }

    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()

    /** Bearer header for rendering shared images from /media (JWT-guarded). */
    private val _authHeader = MutableStateFlow("")
    val authHeader: StateFlow<String> = _authHeader.asStateFlow()

    var peerId: String = ""
        private set

    init {
        viewModelScope.launch {
            _authHeader.value = "Bearer " + (tokenManager.getAccessToken() ?: "")
        }
        viewModelScope.launch {
            audioCaptureCoordinator.callActive.collect { active ->
                _state.value = _state.value.copy(callActive = active)
                if (active && _state.value.recording) {
                    cancelRecording()
                    _state.value = _state.value.copy(
                        error = "Voice-note recording was canceled because a call started and took the microphone.",
                    )
                }
                if (active && (_state.value.voicePreviewPlaying || _state.value.playingMessageId != null)) {
                    stopPlayback()
                }
            }
        }
        viewModelScope.launch {
            typingBridge.peerTyping.collect { typing ->
                _state.value = _state.value.copy(peerTyping = typing)
            }
        }
    }

    var conversationId: String = ""
        private set
    var myUserId: String = ""
        private set

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var previewFile: File? = null
    private var recordingStartMs: Long = 0
    private var accumulatedRecordingMs: Long = 0
    private var amplitudePollJob: Job? = null
    private var previewDurationMs: Long = 0
    private var player: MediaPlayer? = null
    private var playingId: String? = null
    private var chatVisible = false
    private var messagePollJob: Job? = null
    private var messageLoadJob: Job? = null
    private var messageLoadConversationId: String? = null
    private var messageLoadActive = false


    /** Real presence dot: peer's isOnline from the contacts list (<120s). */
    private fun fetchPeerPresence(peerId: String) {
        if (peerId.isBlank()) return
        viewModelScope.launch {
            when (val r = safeApiCall {
                apiClient.getContacts(page = 1, limit = 100)
            }) {
                is Result.Success -> {
                    if (this@ChatViewModel.peerId != peerId) return@launch
                    val body = r.data.body()?.items.orEmpty().filterNotNull()
                    val peer = body.firstOrNull { it.id == peerId }
                    _state.value = _state.value.copy(
                        peerOnline = peer?.isOnline ?: false,
                        peerProfileImage = peer?.profile?.profileImageKey,
                    )
                }
                else -> {}
            }
        }
    }

    fun start(conversationId: String, peerId: String) {
        if (this.conversationId == conversationId && this.peerId == peerId) return
        if (_state.value.recording) cancelRecording()
        if (_state.value.voicePreviewAvailable) cancelVoicePreview()
        messagePollJob?.cancel()
        messagePollJob = null
        messageLoadJob?.cancel()
        messageLoadJob = null
        messageLoadConversationId = null
        messageLoadActive = false
        typingBridge.stop()

        this.conversationId = conversationId
        this.peerId = peerId
        _state.value = ChatState(
            hasLocationPermission = hasLocationPermission(),
            callActive = audioCaptureCoordinator.callActive.value,
        )
        fetchPeerPresence(peerId)
        loadConversationMeta(conversationId)
        refreshMe()
        if (chatVisible) startMessagePolling()
    }

    /** Poll only while the chat is visible; hidden chats do no background network work. */
    fun setChatVisible(visible: Boolean) {
        chatVisible = visible
        if (!visible) {
            messagePollJob?.cancel()
            messagePollJob = null
            typingBridge.stop()
            if (_state.value.recording) cancelRecording()
            if (_state.value.voicePreviewPlaying) stopPlayback()
            return
        }
        startMessagePolling()
    }

    private fun startMessagePolling() {
        if (!chatVisible || conversationId.isBlank() || messagePollJob?.isActive == true) return
        typingBridge.start(conversationId)
        val pollingConversationId = conversationId
        messagePollJob = viewModelScope.launch {
            while (isActive && chatVisible && conversationId == pollingConversationId) {
                delay(2_000)
                if (chatVisible && conversationId == pollingConversationId) {
                    loadMessages(showSpinner = false)
                }
            }
        }
    }

    private fun refreshMe() {
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.getMe() }) {
                is Result.Success -> {
                    myUserId = r.data.body()?.id ?: ""
                    loadMessages(showSpinner = true)
                }
                is Result.Error -> loadMessages(showSpinner = true)
                else -> {}
            }
        }
    }

    fun loadMessages(showSpinner: Boolean) {
        val requestedConversationId = conversationId
        if (requestedConversationId.isBlank()) return
        if (messageLoadActive) {
            if (messageLoadConversationId == requestedConversationId) return
            messageLoadJob?.cancel()
        }
        messageLoadActive = true
        messageLoadConversationId = requestedConversationId
        messageLoadJob = viewModelScope.launch {
            if (showSpinner && conversationId == requestedConversationId) {
                _state.value = _state.value.copy(loading = true)
            }
            try {
                when (val result = safeApiCall { apiClient.getMessages(requestedConversationId) }) {
                    is Result.Success -> {
                        if (conversationId != requestedConversationId) return@launch
                        val body = result.data.body()
                        val items = body?.items.orEmpty().filterNotNull()
                        _state.value = _state.value.copy(
                            loading = false,
                            error = null,
                            messages = items.map { it.toChatMessage() },
                        )
                        // Messenger behavior: opening/refreshing the chat reads it.
                        if (items.any { it.senderId != myUserId && it.readAt == null }) {
                            safeApiCall { apiClient.markAllMessagesRead(requestedConversationId) }
                        }
                    }
                    is Result.Error -> {
                        if (conversationId == requestedConversationId) {
                            _state.value = _state.value.copy(
                                loading = false,
                                error = result.message ?: "Network error",
                            )
                        }
                    }
                    else -> Unit
                }
            } finally {
                if (messageLoadConversationId == requestedConversationId) {
                    messageLoadActive = false
                    messageLoadConversationId = null
                    messageLoadJob = null
                }
            }
        }
    }

    private fun MessageResponse.toChatMessage(): ChatMessage {
        val payload = encryptedPayload ?: emptyMap()
        val lat = (payload["latitude"] as? Number)?.toDouble()
            ?: (payload["lat"] as? Number)?.toDouble()
        val lng = (payload["longitude"] as? Number)?.toDouble()
            ?: (payload["lng"] as? Number)?.toDouble()
        val duration = (payload["durationSec"] as? Number)?.toInt()
            ?: (payload["duration"] as? Number)?.toInt()
        val reply = payload["replyTo"] as? Map<*, *>
        val reactions = (payload["reactions"] as? Map<*, *>)
            ?.mapNotNull { (k, v) -> (k as? String)?.let { key -> (v as? String)?.let { key to it } } }
            ?.toMap() ?: emptyMap()
        return ChatMessage(
            id = id,
            senderId = senderId,
            mine = senderId == myUserId,
            type = messageType,
            text = payload["content"] as? String ?: (contentOrNull()),
            mediaStorageKey = mediaStorageKey,
            mediaMimeType = payload["mediaMimeType"] as? String,
            mediaFileName = payload["mediaFileName"] as? String,
            mediaSizeBytes = (payload["mediaSizeBytes"] as? Number)?.toInt(),
            latitude = lat,
            longitude = lng,
            durationSec = duration,
            createdAt = createdAt,
            readAt = readAt,
            senderName = sender?.displayName ?: sender?.username,
            replyToId = reply?.get("id") as? String,
            replyToPreview = reply?.get("preview") as? String,
            replyToSender = reply?.get("sender") as? String,
            reactions = reactions,
        )
    }

    private fun MessageResponse.contentOrNull(): String? = null

    /** Throttled "I'm typing" ping for the typing indicator. */
    fun notifyTyping() {
        typingBridge.notifyTyping()
    }

    fun setReplyTo(message: ChatMessage?) {
        _state.value = _state.value.copy(replyTo = message)
    }

    fun setActionTarget(message: ChatMessage?) {
        _state.value = _state.value.copy(actionTarget = message)
    }

    fun showForwardDialog(show: Boolean) {
        if (show) loadForwardTargets()
        _state.value = _state.value.copy(showForwardDialog = show)
    }

    private fun loadForwardTargets() {
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.getConversations() }) {
                is Result.Success -> {
                    val body = r.data.body() ?: emptyList()
                    _state.value = _state.value.copy(
                        forwardTargets = body.mapNotNull { c ->
                            val name = c.otherUser?.displayName ?: c.otherUser?.username ?: "Chat"
                            if (c.id != conversationId) c.id to name else null
                        },
                    )
                }
                else -> {}
            }
        }
    }

    /** Messenger forward: resend this message's content/media to another chat. */
    fun forwardTo(message: ChatMessage, targetConversationId: String) {
        viewModelScope.launch {
            val req = when (message.type) {
                "TEXT" -> SendMessageRequest(
                    messageType = "TEXT",
                    content = message.text,
                    mediaStorageKey = null,
                    metadata = if (message.text != null) mapOf("forwarded" to true) else null,
                )
                "LOCATION" -> SendMessageRequest(
                    messageType = "LOCATION",
                    content = null,
                    mediaStorageKey = null,
                    metadata = buildMap<String, Any?> {
                        message.latitude?.let { put("latitude", it) }
                        message.longitude?.let { put("longitude", it) }
                        put("forwarded", true)
                    },
                )
                else -> SendMessageRequest(
                    messageType = message.type,
                    content = null,
                    mediaStorageKey = message.mediaStorageKey,
                    metadata = mapOf("forwarded" to true),
                )
            }
            safeApiCall { apiClient.sendMessage(targetConversationId, req) }
            _state.value = _state.value.copy(showForwardDialog = false)
        }
    }

    /** Messenger-style emoji reaction (toggle). */
    fun react(message: ChatMessage, emoji: String) {
        val myEmoji = message.reactions[myUserId]
        val reactions = message.reactions.toMutableMap()
        if (myEmoji == emoji) reactions.remove(myUserId) else reactions[myUserId] = emoji
        _state.value = _state.value.copy(
            messages = _state.value.messages.map {
                if (it.id == message.id) it.copy(reactions = reactions) else it
            },
            actionTarget = null,
        )
        viewModelScope.launch {
            safeApiCall { apiClient.reactToMessage(conversationId, message.id, ReactMessageRequest(emoji)) }
        }
    }

    /** HOLOCALL AI: translate any message text. */
    fun translate(message: ChatMessage) {
        val text = message.text ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(aiLoading = true, aiResult = null, actionTarget = null)
            when (val r = safeApiCall { apiClient.aiTranslate(AiTranslateRequest(text, "Arabic")) }) {
                is Result.Success -> {
                    val body = r.data.body()
                    _state.value = _state.value.copy(
                        aiLoading = false,
                        aiResult = if (body?.ok == true) body.translated else (body?.reason ?: "Translation unavailable"),
                    )
                }
                is Result.Error -> _state.value = _state.value.copy(aiLoading = false, aiResult = r.message)
                is Result.Loading -> {}
            }
        }
    }

    /** HOLOCALL AI: summarize this conversation (last 50 messages). */
    fun summarize() {
        viewModelScope.launch {
            _state.value = _state.value.copy(aiLoading = true, aiResult = null)
            when (val r = safeApiCall { apiClient.aiSummarize(AiSummarizeRequest(conversationId = conversationId)) }) {
                is Result.Success -> {
                    val body = r.data.body()
                    _state.value = _state.value.copy(
                        aiLoading = false,
                        aiResult = if (body?.ok == true) body.summary else (body?.reason ?: "AI unavailable"),
                    )
                }
                is Result.Error -> _state.value = _state.value.copy(aiLoading = false, aiResult = r.message)
                is Result.Loading -> {}
            }
        }
    }

    fun clearAiResult() {
        _state.value = _state.value.copy(aiResult = null)
    }

    /** Pulls the nickname this user set for the peer, if any. */
    fun loadNicknames(forConversation: String = conversationId) {
        if (forConversation.isBlank()) return
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.getNicknames(forConversation) }) {
                is Result.Success -> {
                    val map = r.data.body()?.nicknames.orEmpty()
                    val mine = map[peerId]
                    if (conversationId == forConversation) {
                        _state.value = _state.value.copy(peerNickname = mine?.takeIf { it.isNotBlank() })
                    }
                }
                else -> Unit
            }
        }
    }

    /**
     * Sets (or clears, with a blank name) the nickname for the peer.
     * The server enforces membership, 60-char limit and that you cannot rename
     * yourself; failures surface in the existing error channel.
     */
    fun setPeerNickname(name: String) {
        val target = peerId
        if (target.isBlank() || conversationId.isBlank()) return
        viewModelScope.launch {
            val trimmed = name.trim()
            when (
                val r = safeApiCall {
                    apiClient.setNickname(
                        conversationId,
                        com.holocall.network.data.model.SetNicknameRequest(
                            targetUserId = target,
                            nickname = trimmed,
                        ),
                    )
                }
            ) {
                is Result.Success -> {
                    val saved = r.data.body()?.nickname?.takeIf { it.isNotBlank() }
                    _state.value = _state.value.copy(peerNickname = saved)
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(error = r.message ?: "Could not save the nickname")
                }
                else -> Unit
            }
        }
    }

    /** Group metadata: title + isGroup from the real conversations list. */
    private fun loadConversationMeta(requestedConversationId: String) {
        if (requestedConversationId.isBlank()) return
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.getConversations() }) {
                is Result.Success -> {
                    // Gson can deserialize explicit null collections/items despite non-null Kotlin types.
                    val conv = r.data.body()
                        .orEmpty()
                        .filterNotNull()
                        .firstOrNull { it.id == requestedConversationId }
                        ?: return@launch
                    if (conversationId != requestedConversationId) return@launch

                    val isGroup = conv.conversationType.equals("GROUP", ignoreCase = true)
                    val others = conv.groupMembers.orEmpty()
                        .filterNotNull()
                        .filter { it.id != myUserId }
                    val title = if (isGroup) {
                        others.take(2).joinToString(", ") { it.displayName ?: it.username }
                            .ifBlank { "Group chat" }
                    } else {
                        conv.otherUser?.displayName?.takeIf { it.isNotBlank() }
                            ?: conv.otherUser?.username?.takeIf { it.isNotBlank() }
                    }
                    val canonicalPeerId = if (isGroup) {
                        peerId
                    } else {
                        conv.otherUser?.id?.takeIf { it.isNotBlank() } ?: peerId
                    }
                    val peerIdChanged = !isGroup && this@ChatViewModel.peerId != canonicalPeerId
                    if (peerIdChanged) this@ChatViewModel.peerId = canonicalPeerId
                    if (!isGroup) loadNicknames(requestedConversationId)
                    if (conversationId == requestedConversationId) {
                        _state.value = _state.value.copy(
                            isGroup = isGroup,
                            conversationTitle = title,
                            peerProfileImage = if (isGroup) null else conv.otherUser?.profile?.profileImageKey,
                            peerOnline = if (isGroup) false else (conv.otherUser?.isOnline ?: _state.value.peerOnline),
                        )
                        if (peerIdChanged && canonicalPeerId.isNotBlank()) {
                            fetchPeerPresence(canonicalPeerId)
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    /**
     * Guards one-tap-one-message. A double tap used to fire two POSTs because
     * the `sending` flag is only set inside the coroutine, so the second tap
     * saw the old state and sent the same text again.
     */
    private val sendInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private var lastSentText: String? = null
    private var lastSentAtMs: Long = 0L

    fun sendText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || conversationId.isEmpty()) return
        if (!sendInFlight.compareAndSet(false, true)) return
        val now = System.currentTimeMillis()
        if (trimmed == lastSentText && now - lastSentAtMs < 2_000L) {
            // Same text twice within 2s = double tap, not a real repeat.
            sendInFlight.set(false)
            return
        }
        lastSentText = trimmed
        lastSentAtMs = now
        val replyTo = _state.value.replyTo
        viewModelScope.launch {
            try {
                sendTextInternal(trimmed, replyTo)
            } finally {
                sendInFlight.set(false)
            }
        }
    }

    private suspend fun sendTextInternal(trimmed: String, replyTo: ChatMessage?) {
        run {
            _state.value = _state.value.copy(sending = true)
            val result = safeApiCall {
                apiClient.sendMessage(
                    conversationId,
                    SendMessageRequest(
                        messageType = "TEXT",
                        content = trimmed,
                        mediaStorageKey = null,
                        metadata = replyTo?.let {
                            mapOf(
                                "replyTo" to mapOf(
                                    "id" to it.id,
                                    "preview" to (it.text ?: when (it.type) {
                                        "AUDIO" -> "🎤 Voice message"
                                        "IMAGE" -> "📷 Photo"
                                        "LOCATION" -> "📍 Location"
                                        else -> "Message"
                                    }),
                                    "sender" to (it.senderName ?: ""),
                                ),
                            )
                        },
                    ),
                )
            }
            when (result) {
                is Result.Success -> {
                    _state.value = _state.value.copy(sending = false, replyTo = null)
                    loadMessages(showSpinner = false)
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(sending = false, error = result.message ?: "Send failed")
                }
                else -> {}
            }
        }
    }

    // ========================= IMAGES =========================

    /** Photo picker result → authenticated media storage → IMAGE message. */
    fun sendImage(uri: android.net.Uri, onComplete: () -> Unit = {}) =
        sendAttachment(uri, "IMAGE", "IMAGE", onComplete)

    /** Short video clips use the existing FILE message type plus explicit MIME metadata. */
    fun sendVideo(uri: android.net.Uri) = sendAttachment(uri, "FILE", "VIDEO")

    fun sendFile(uri: android.net.Uri) = sendAttachment(uri, "FILE", "FILE")

    private data class PreparedAttachment(
        val file: File,
        val mime: String,
        val displayName: String,
    )

    private fun sendAttachment(
        uri: android.net.Uri,
        messageType: String,
        mediaKind: String,
        onComplete: () -> Unit = {},
    ) {
        val targetConversationId = conversationId
        if (targetConversationId.isBlank() || _state.value.sending) {
            onComplete()
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(sending = true, error = null)
            var prepared: PreparedAttachment? = null
            try {
                val attachment = withContext(Dispatchers.IO) { prepareAttachment(uri, mediaKind) }
                prepared = attachment
                val file = attachment.file
                val uploadResponse = withContext(Dispatchers.IO) {
                    val body = file.asRequestBody(prepared.mime.toMediaType())
                    val part = MultipartBody.Part.createFormData("file", file.name, body)
                    apiClient.uploadMedia(part)
                }
                if (!uploadResponse.isSuccessful) {
                    val detail = uploadResponse.errorBody()?.string()?.take(160)
                    throw java.io.IOException(detail?.takeIf { it.isNotBlank() }
                        ?: "Upload failed (HTTP ${uploadResponse.code()})")
                }
                val media = uploadResponse.body() ?: throw java.io.IOException("Upload returned no media record")
                val sent = safeApiCall {
                    apiClient.sendMessage(
                        targetConversationId,
                        SendMessageRequest(
                            messageType = messageType,
                            content = null,
                            mediaStorageKey = "db:${media.mediaId}",
                            metadata = mapOf(
                                "mediaKind" to mediaKind,
                                "mediaMimeType" to attachment.mime,
                                "mediaFileName" to attachment.displayName,
                                "mediaSizeBytes" to media.size,
                            ),
                        ),
                    )
                }
                when (sent) {
                    is Result.Success -> {
                        if (!sent.data.isSuccessful) {
                            val detail = sent.data.errorBody()?.string()?.take(160)
                            throw java.io.IOException(detail?.takeIf { it.isNotBlank() }
                                ?: "Message failed to send (HTTP ${sent.data.code()})")
                        }
                        _state.value = _state.value.copy(sending = false, error = null)
                        loadMessages(showSpinner = false)
                    }
                    is Result.Error -> throw sent.exception
                    is Result.Loading -> Unit
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.e(error, "Attachment upload/send failed: kind=$mediaKind")
                _state.value = _state.value.copy(
                    sending = false,
                    error = error.message?.takeIf { it.isNotBlank() }
                        ?: "Couldn't send this attachment. Check your connection and try again.",
                )
            } finally {
                prepared?.file?.delete()
                runCatching { onComplete() }
                    .onFailure { Timber.w(it, "Attachment cleanup callback failed") }
            }
        }
    }

    private fun prepareAttachment(uri: android.net.Uri, mediaKind: String): PreparedAttachment {
        val resolver = appContext.contentResolver
        val incomingMime = resolver.getType(uri)?.substringBefore(';')?.lowercase()
            ?: throw java.io.IOException("The selected file type could not be identified")
        val allowedMime = setOf(
            "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/avif",
            "video/mp4", "video/webm", "video/3gpp", "video/quicktime",
            "application/pdf", "text/plain", "text/csv", "application/zip", "application/x-zip-compressed",
            "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint", "application/rtf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        )
        if (incomingMime !in allowedMime) {
            throw java.io.IOException("This file type isn't supported yet ($incomingMime)")
        }
        if (mediaKind == "IMAGE" && !incomingMime.startsWith("image/")) {
            throw java.io.IOException("Choose an image to send")
        }
        if (mediaKind == "VIDEO" && !incomingMime.startsWith("video/")) {
            throw java.io.IOException("Choose a video to send")
        }
        if ((incomingMime == "image/heic" || incomingMime == "image/heif") &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.P
        ) {
            throw java.io.IOException("HEIC photos need Android 9 or newer to prepare for sending")
        }
        if (incomingMime == "image/avif" && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            throw java.io.IOException("AVIF photos need Android 12 or newer to prepare for sending")
        }

        val rawName = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
            ?.substringAfterLast('/')
            ?.take(120)
            ?.takeIf { it.isNotBlank() }
            ?: "attachment_${System.currentTimeMillis()}"

        val directory = File(appContext.cacheDir, "chat_media")
        if (!directory.exists() && !directory.mkdirs()) {
            throw java.io.IOException("Couldn't prepare private attachment storage")
        }
        if (incomingMime.startsWith("image/")) {
            if (incomingMime in setOf("image/jpeg", "image/png", "image/webp")) {
                copyOriginalImageIfFits(uri, rawName, incomingMime, directory)?.let { return it }
            }
            return compressImage(uri, rawName, directory)
        }

        val output = File(directory, "upload_${System.currentTimeMillis()}_${rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
        try {
            resolver.openInputStream(uri)?.use { input ->
                output.outputStream().use { sink ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 3_500_000L) {
                            throw java.io.IOException("Attachments are limited to 3.5 MB on this server")
                        }
                        sink.write(buffer, 0, count)
                    }
                    if (total == 0L) throw java.io.IOException("The selected attachment is empty")
                }
            } ?: throw java.io.IOException("Couldn't read the selected file")
            return PreparedAttachment(output, incomingMime, rawName)
        } catch (error: Exception) {
            output.delete()
            throw error
        }
    }

    /** Preserve original bytes and full resolution whenever the server's size limit allows it. */
    private fun copyOriginalImageIfFits(
        uri: android.net.Uri,
        displayName: String,
        mime: String,
        directory: File,
    ): PreparedAttachment? {
        val extension = when (mime) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            else -> "webp"
        }
        val output = File(directory, "image_${System.currentTimeMillis()}.$extension")
        var totalBytes = 0L
        var exceedsLimit = false
        try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw java.io.IOException("Couldn't read the selected image")
            input.use { source ->
                output.outputStream().use { sink ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        if (totalBytes + count > 3_500_000L) {
                            exceedsLimit = true
                            break
                        }
                        totalBytes += count
                        sink.write(buffer, 0, count)
                    }
                }
            }
            if (exceedsLimit) {
                output.delete()
                return null
            }
            if (totalBytes == 0L) throw java.io.IOException("The selected image is empty")
            return PreparedAttachment(output, mime, displayName)
        } catch (error: Exception) {
            output.delete()
            throw error
        }
    }

    private fun compressImage(uri: android.net.Uri, displayName: String, directory: File): PreparedAttachment {
        val resolver = appContext.contentResolver
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = android.graphics.ImageDecoder.createSource(resolver, uri)
            android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE)
                val width = info.size.width
                val height = info.size.height
                val longestSide = maxOf(width, height)
                if (longestSide > 4096) {
                    val scale = 4096f / longestSide
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        } else {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw java.io.IOException("The selected image couldn't be decoded")
            }
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 4096) sampleSize *= 2
            resolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(
                    it,
                    null,
                    android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize },
                )
            } ?: throw java.io.IOException("The selected image couldn't be decoded")
        }

        val output = File(directory, "image_${System.currentTimeMillis()}.jpg")
        var workingBitmap = bitmap
        var quality = 90
        var preparedSuccessfully = false
        try {
            repeat(7) {
                output.outputStream().use { stream ->
                    if (!workingBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, stream)) {
                        throw java.io.IOException("Image compression failed")
                    }
                }
                if (output.length() in 1..3_500_000L) {
                    preparedSuccessfully = true
                    return PreparedAttachment(
                        output,
                        "image/jpeg",
                        displayName.substringBeforeLast('.', displayName).take(100) + ".jpg",
                    )
                }
                if (quality > 60) {
                    quality -= 10
                } else if (maxOf(workingBitmap.width, workingBitmap.height) > 500) {
                    val smaller = android.graphics.Bitmap.createScaledBitmap(
                        workingBitmap,
                        (workingBitmap.width * 0.9f).toInt().coerceAtLeast(1),
                        (workingBitmap.height * 0.9f).toInt().coerceAtLeast(1),
                        true,
                    )
                    if (smaller !== workingBitmap) workingBitmap.recycle()
                    workingBitmap = smaller
                }
            }
            throw java.io.IOException("Image is too large to upload after compression")
        } finally {
            if (!workingBitmap.isRecycled) workingBitmap.recycle()
            if (!preparedSuccessfully) output.delete()
        }
    }

    // ========================= STAGE G: BLOCK / REPORT =========================

    /** Who is the other party in a 1:1 chat (for block/report). */
    fun peerUserId(): String? {
        val msgs = _state.value.messages
        return msgs.firstOrNull { !it.mine }?.senderId
    }

    fun blockPeer(onDone: (Boolean) -> Unit) {
        val peer = peerUserId() ?: return onDone(false)
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.blockContact(peer) }) {
                is Result.Success -> onDone(true)
                else -> onDone(false)
            }
        }
    }

    fun reportPeer(reportType: String, description: String?, onDone: (Boolean) -> Unit) {
        val peer = peerUserId() ?: return onDone(false)
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.createReport(CreateReportRequest(peer, reportType, description)) }) {
                is Result.Success -> onDone(true)
                else -> onDone(false)
            }
        }
    }

    // ========================= STAGE B: AI SUGGESTIONS / REPHRASE =========================

    /** Fetch 3 smart reply suggestions from the server (Gemini, chat context). */
    fun loadSuggestions() {
        val convId = conversationId
        viewModelScope.launch {
            _state.value = _state.value.copy(suggestionsLoading = true)
            when (val r = safeApiCall { apiClient.aiSuggestReplies(SuggestRepliesRequest(convId)) }) {
                is Result.Success -> {
                    val body = r.data.body()
                    _state.value = _state.value.copy(
                        suggestionsLoading = false,
                        suggestions = if (body?.ok == true) body.suggestions else emptyList(),
                    )
                }
                else -> _state.value = _state.value.copy(suggestionsLoading = false, suggestions = emptyList())
            }
        }
    }

    /** Rephrase the draft text in a chosen tone; result goes to rephrasedPreview. */
    fun rephraseDraft(text: String, tone: String = "friendly") {
        if (text.isBlank()) return
        viewModelScope.launch {
            when (val r = safeApiCall { apiClient.aiRephrase(RephraseRequest(text, tone)) }) {
                is Result.Success -> {
                    val body = r.data.body()
                    _state.value = _state.value.copy(
                        rephrasedPreview = if (body?.ok == true) body.rephrased else null,
                    )
                }
                else -> _state.value = _state.value.copy(rephrasedPreview = null)
            }
        }
    }

    // ========================= STAGE B: VOICE-NOTE STT + SUMMARY =========================

    private fun mediaIdOf(msg: ChatMessage): String? = msg.mediaStorageKey?.removePrefix("db:")

    fun transcribeVoice(msg: ChatMessage) {
        val mediaId = mediaIdOf(msg) ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(voiceToolLoadingFor = msg.id)
            when (val r = safeApiCall { apiClient.aiTranscribe(TranscribeRequest(mediaId)) }) {
                is Result.Success -> {
                    val body = r.data.body()
                    _state.value = _state.value.copy(
                        voiceToolLoadingFor = null,
                        voiceToolResult = VoiceToolResult(msg.id, body?.text, null, body?.ok == true, body?.reason),
                    )
                }
                is Result.Error -> _state.value = _state.value.copy(
                    voiceToolLoadingFor = null,
                    voiceToolResult = VoiceToolResult(msg.id, null, null, false, r.message),
                )
                is Result.Loading -> {}
            }
        }
    }

    fun summarizeVoice(msg: ChatMessage) {
        val mediaId = mediaIdOf(msg) ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(voiceToolLoadingFor = msg.id)
            when (val r = safeApiCall { apiClient.aiSummarizeVoice(TranscribeRequest(mediaId)) }) {
                is Result.Success -> {
                    val body = r.data.body()
                    _state.value = _state.value.copy(
                        voiceToolLoadingFor = null,
                        voiceToolResult = VoiceToolResult(msg.id, body?.transcript, body?.summary, body?.ok == true, body?.reason),
                    )
                }
                is Result.Error -> _state.value = _state.value.copy(
                    voiceToolLoadingFor = null,
                    voiceToolResult = VoiceToolResult(msg.id, null, null, false, r.message),
                )
                is Result.Loading -> {}
            }
        }
    }

    fun dismissVoiceTool() {
        _state.value = _state.value.copy(voiceToolResult = null)
    }

    // ========================= STAGE A: SCHEDULED SEND =========================

    /** Schedule this text for delivery at [delayMinutes] from now (server-side). */
    fun sendScheduled(text: String, delayMinutes: Int) {
        val convId = conversationId
        val whenIso = java.time.Instant.now().plusSeconds(delayMinutes * 60L).toString()
        viewModelScope.launch {
            when (val r = safeApiCall {
                apiClient.sendMessage(
                    convId,
                    SendMessageRequest(messageType = "TEXT", content = text, mediaStorageKey = null, scheduledAt = whenIso),
                )
            }) {
                is Result.Success -> _state.value = _state.value.copy(
                    scheduledNotice = "Scheduled ✓ — delivered in ${delayMinutes}m",
                )
                else -> _state.value = _state.value.copy(scheduledNotice = null)
            }
        }
    }

    // ========================= VOICE NOTES =========================

    fun onRecordingPermissionDenied() {
        _state.value = _state.value.copy(error = "Microphone permission is required to record a voice message.")
    }

    fun startRecording() {
        val current = _state.value
        if (current.recording || current.voicePreviewAvailable || current.uploadingVoice) return
        if (audioCaptureCoordinator.callActive.value) {
            _state.value = _state.value.copy(
                error = "Voice-note recording is unavailable while a call is using the microphone.",
            )
            return
        }
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            onRecordingPermissionDenied()
            return
        }
        if (!audioCaptureCoordinator.tryBeginVoiceNote(this)) {
            _state.value = _state.value.copy(
                error = if (audioCaptureCoordinator.callActive.value) {
                    "Voice-note recording is unavailable while a call is using the microphone."
                } else {
                    "Another voice-note recording is already using the microphone."
                },
            )
            return
        }

        var createdRecorder: MediaRecorder? = null
        var outputFile: File? = null
        try {
            val directory = File(appContext.cacheDir, "voice")
            if (!directory.exists() && !directory.mkdirs()) {
                throw java.io.IOException("Could not create the private voice-note cache directory")
            }
            outputFile = File(directory, "vn_${System.currentTimeMillis()}.m4a")
            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            createdRecorder = mediaRecorder
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mediaRecorder.setAudioEncodingBitRate(32_000)
            mediaRecorder.setAudioSamplingRate(16_000)
            mediaRecorder.setAudioChannels(1)
            mediaRecorder.setMaxDuration(MAX_VOICE_NOTE_MS.toInt())
            mediaRecorder.setOutputFile(outputFile.absolutePath)
            mediaRecorder.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    finishRecording()
                    _state.value = _state.value.copy(error = "Voice messages are limited to two minutes.")
                }
            }
            mediaRecorder.setOnErrorListener { _, what, extra ->
                Timber.e("MediaRecorder reported an error: what=$what extra=$extra")
                viewModelScope.launch {
                    discardActiveRecording()
                    _state.value = _state.value.copy(
                        recording = false,
                        recordingPaused = false,
                        error = "Recording stopped unexpectedly. Please try again.",
                    )
                }
                true
            }

            mediaRecorder.prepare()
            mediaRecorder.start()
            recorder = mediaRecorder
            recordingFile = outputFile
            recordingStartMs = SystemClock.elapsedRealtime()
            accumulatedRecordingMs = 0
            _state.value = _state.value.copy(
                error = null,
                recording = true,
                recordingPaused = false,
                recordingMs = 0,
                voiceLevels = emptyList(),
                voicePreviewAvailable = false,
                voicePreviewDurationMs = 0,
                voicePreviewPlaying = false,
            )

            amplitudePollJob?.cancel()
            amplitudePollJob = viewModelScope.launch {
                while (isActive && recorder === mediaRecorder) {
                    val paused = _state.value.recordingPaused
                    val elapsed = if (paused) {
                        accumulatedRecordingMs
                    } else {
                        accumulatedRecordingMs + (SystemClock.elapsedRealtime() - recordingStartMs)
                    }
                    val rawAmplitude = if (paused) 0 else {
                        runCatching { mediaRecorder.maxAmplitude }.getOrDefault(0)
                    }
                    val normalized = if (rawAmplitude <= 300) 0.04f else {
                        (rawAmplitude / 32_767f).coerceIn(0.04f, 1f)
                    }
                    val currentState = _state.value
                    _state.value = currentState.copy(
                        recordingMs = elapsed.coerceAtMost(MAX_VOICE_NOTE_MS),
                        voiceLevels = (currentState.voiceLevels + normalized).takeLast(40),
                    )
                    delay(100)
                }
            }
        } catch (error: Exception) {
            Timber.e(error, "Voice-note recording could not start (permission, microphone, or codec failure)")
            runCatching { createdRecorder?.release() }
            audioCaptureCoordinator.endVoiceNote(this)
            outputFile?.delete()
            recorder = null
            recordingFile = null
            amplitudePollJob?.cancel()
            amplitudePollJob = null
            _state.value = _state.value.copy(
                recording = false,
                recordingPaused = false,
                error = "Couldn't start recording. Check microphone access and try again.",
            )
        }
    }

    fun pauseRecording() {
        val activeRecorder = recorder ?: return
        if (!_state.value.recording || _state.value.recordingPaused) return
        try {
            val accumulated = accumulatedRecordingMs + (SystemClock.elapsedRealtime() - recordingStartMs)
            activeRecorder.pause()
            accumulatedRecordingMs = accumulated
            _state.value = _state.value.copy(recordingPaused = true, recordingMs = accumulatedRecordingMs)
        } catch (error: Exception) {
            Timber.e(error, "Pausing voice-note recording failed")
            _state.value = _state.value.copy(error = "Couldn't pause recording. You can still stop or cancel it.")
        }
    }

    fun resumeRecording() {
        val activeRecorder = recorder ?: return
        if (!_state.value.recording || !_state.value.recordingPaused) return
        try {
            activeRecorder.resume()
            recordingStartMs = SystemClock.elapsedRealtime()
            _state.value = _state.value.copy(recordingPaused = false, error = null)
        } catch (error: Exception) {
            Timber.e(error, "Resuming voice-note recording failed")
            _state.value = _state.value.copy(error = "Couldn't resume recording. Stop and preview the saved audio.")
        }
    }

    private fun currentRecordingDurationMs(): Long = (
        if (_state.value.recordingPaused) {
            accumulatedRecordingMs
        } else {
            accumulatedRecordingMs + (SystemClock.elapsedRealtime() - recordingStartMs)
        }
    ).coerceAtMost(MAX_VOICE_NOTE_MS)

    fun finishRecording() {
        val activeRecorder = recorder ?: return
        val durationMs = currentRecordingDurationMs()
        recorder = null
        amplitudePollJob?.cancel()
        amplitudePollJob = null
        _state.value = _state.value.copy(
            recording = false,
            recordingPaused = false,
            recordingMs = durationMs,
            voicePreviewPlaying = false,
        )

        val stopError = runCatching { activeRecorder.stop() }.exceptionOrNull()
        runCatching { activeRecorder.release() }
        audioCaptureCoordinator.endVoiceNote(this)
        val file = recordingFile
        recordingFile = null
        if (stopError != null) {
            Timber.e(stopError, "MediaRecorder failed to finalize the voice-note file")
            file?.delete()
            _state.value = _state.value.copy(
                voicePreviewAvailable = false,
                error = "The recording couldn't be saved. Please record again.",
            )
            return
        }
        if (file == null || !file.exists() || file.length() < 512L || durationMs < 300L) {
            file?.delete()
            Timber.w("Voice note was too short or empty to preview")
            _state.value = _state.value.copy(
                voicePreviewAvailable = false,
                error = "No audio was captured. Speak for a moment, then stop to preview.",
            )
            return
        }

        previewFile?.delete()
        previewFile = file
        previewDurationMs = durationMs
        _state.value = _state.value.copy(
            error = null,
            voicePreviewAvailable = true,
            voicePreviewDurationMs = durationMs,
        )
    }

    fun cancelRecording() {
        discardActiveRecording()
        _state.value = _state.value.copy(
            recording = false,
            recordingPaused = false,
            recordingMs = 0,
            voiceLevels = emptyList(),
        )
    }

    private fun discardActiveRecording() {
        amplitudePollJob?.cancel()
        amplitudePollJob = null
        val activeRecorder = recorder
        recorder = null
        if (activeRecorder != null) {
            runCatching { activeRecorder.stop() }
            runCatching { activeRecorder.release() }
        }
        audioCaptureCoordinator.endVoiceNote(this)
        recordingFile?.delete()
        recordingFile = null
        accumulatedRecordingMs = 0
    }

    /** Legacy convenience: stop and either send immediately or cancel. */
    fun stopRecording(send: Boolean) {
        if (send) {
            finishRecording()
            sendVoicePreview()
        } else {
            cancelRecording()
        }
    }

    fun toggleVoicePreviewPlayback() {
        val current = _state.value
        if (!current.voicePreviewAvailable || _state.value.uploadingVoice) return
        if (current.voicePreviewPlaying) {
            stopPlayback()
            return
        }
        val file = previewFile ?: run {
            _state.value = _state.value.copy(error = "The preview file is no longer available. Record again.")
            return
        }
        stopPlayback()
        try {
            val previewPlayer = MediaPlayer()
            player = previewPlayer
            playingId = VOICE_PREVIEW_ID
            previewPlayer.setDataSource(file.absolutePath)
            previewPlayer.setOnPreparedListener { prepared ->
                if (player === prepared) {
                    prepared.start()
                    _state.value = _state.value.copy(voicePreviewPlaying = true)
                }
            }
            previewPlayer.setOnCompletionListener {
                if (player === it) {
                    runCatching { it.release() }
                    player = null
                    playingId = null
                    _state.value = _state.value.copy(voicePreviewPlaying = false)
                }
            }
            previewPlayer.setOnErrorListener { failed, what, extra ->
                Timber.e("Preview playback failed: what=$what extra=$extra")
                runCatching { failed.release() }
                if (player === failed) {
                    player = null
                    playingId = null
                }
                _state.value = _state.value.copy(
                    voicePreviewPlaying = false,
                    error = "Couldn't play the preview. Try recording again.",
                )
                true
            }
            previewPlayer.prepareAsync()
        } catch (error: Exception) {
            Timber.e(error, "Could not initialize voice-note preview")
            stopPlayback()
            _state.value = _state.value.copy(error = "Couldn't play the preview. Try recording again.")
        }
    }

    fun cancelVoicePreview() {
        if (_state.value.uploadingVoice) return
        if (_state.value.voicePreviewPlaying) stopPlayback()
        previewFile?.delete()
        previewFile = null
        previewDurationMs = 0
        _state.value = _state.value.copy(
            voicePreviewAvailable = false,
            voicePreviewDurationMs = 0,
            voicePreviewPlaying = false,
            recordingMs = 0,
            voiceLevels = emptyList(),
            error = null,
        )
    }

    fun sendVoicePreview() {
        val file = previewFile ?: return
        if (_state.value.uploadingVoice) return
        if (_state.value.voicePreviewPlaying) stopPlayback()
        val durationSec = ((previewDurationMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        uploadAndSendVoice(file, durationSec, conversationId)
    }

    private fun uploadAndSendVoice(file: File, durationSec: Int, targetConversationId: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(uploadingVoice = true, error = null)
            try {
                val media: MediaUploadResponse = withContext(Dispatchers.IO) {
                    val requestBody = file.asRequestBody("audio/mp4".toMediaType())
                    val part = MultipartBody.Part.createFormData("file", file.name, requestBody)
                    val response = apiClient.uploadMedia(part)
                    if (!response.isSuccessful) {
                        val detail = response.errorBody()?.string()?.take(160)
                        throw java.io.IOException(detail?.takeIf { it.isNotBlank() }
                            ?: "Media upload failed (HTTP ${response.code()})")
                    }
                    response.body() ?: throw java.io.IOException("Upload returned no media record")
                }
                val sent = safeApiCall {
                    apiClient.sendMessage(
                        targetConversationId,
                        SendMessageRequest(
                            messageType = "AUDIO",
                            content = null,
                            mediaStorageKey = "db:${media.mediaId}",
                            metadata = mapOf("durationSec" to durationSec),
                        ),
                    )
                }
                when (sent) {
                    is Result.Success -> {
                        if (!sent.data.isSuccessful) {
                            val detail = sent.data.errorBody()?.string()?.take(160)
                            throw java.io.IOException(detail?.takeIf { it.isNotBlank() }
                                ?: "Voice message failed to send (HTTP ${sent.data.code()})")
                        }
                        previewFile = null
                        file.delete()
                        previewDurationMs = 0
                        _state.value = _state.value.copy(
                            uploadingVoice = false,
                            voicePreviewAvailable = false,
                            voicePreviewPlaying = false,
                            voicePreviewDurationMs = 0,
                            recordingMs = 0,
                            voiceLevels = emptyList(),
                            error = null,
                        )
                        loadMessages(showSpinner = false)
                    }
                    is Result.Error -> throw sent.exception
                    is Result.Loading -> Unit
                }
            } catch (error: Exception) {
                Timber.e(error, "Voice-note upload/send failed")
                _state.value = _state.value.copy(
                    uploadingVoice = false,
                    error = error.message?.takeIf { it.isNotBlank() }
                        ?: "Couldn't send the voice message. Your preview is still saved; try again.",
                )
            }
        }
    }

    // ========================= LOCATION =========================

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun onLocationPermissionResult(granted: Boolean) {
        _state.value = _state.value.copy(hasLocationPermission = granted)
        if (granted) sendLocation()
    }

    fun sendLocation() {
        viewModelScope.launch {
            val loc = withContext(Dispatchers.IO) { lastKnownLocation() }
            if (loc == null) {
                _state.value = _state.value.copy(error = "Location unavailable — enable GPS and try again")
                return@launch
            }
            _state.value = _state.value.copy(sending = true)
            val result = safeApiCall {
                apiClient.sendMessage(
                    conversationId,
                    SendMessageRequest(
                        messageType = "LOCATION",
                        content = null,
                        mediaStorageKey = null,
                        metadata = mapOf(
                            "latitude" to loc.latitude,
                            "longitude" to loc.longitude,
                        ),
                    ),
                )
            }
            when (result) {
                is Result.Success -> {
                    _state.value = _state.value.copy(sending = false)
                    loadMessages(showSpinner = false)
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(sending = false, error = result.message ?: "Send failed")
                }
                else -> {}
            }
        }
    }

    private fun lastKnownLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        var best: Location? = null
        for (p in providers) {
            try {
                val l = lm.getLastKnownLocation(p) ?: continue
                if (best == null || l.accuracy < best.accuracy) best = l
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            }
        }
        return best
    }

    // ========================= ATTACHMENT DOWNLOAD =========================

    fun downloadAttachment(message: ChatMessage, onComplete: (File?, String?) -> Unit) {
        val mediaId = message.mediaStorageKey?.removePrefix("db:")?.takeIf { it.isNotBlank() }
        if (mediaId == null) {
            onComplete(null, "This attachment has no media file")
            return
        }
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val response = apiClient.fetchMedia(mediaId)
                    if (!response.isSuccessful) throw java.io.IOException("Download failed (HTTP ${response.code()})")
                    val body = response.body() ?: throw java.io.IOException("No media data was returned")
                    val directory = File(appContext.cacheDir, "chat_media")
                    if (!directory.exists() && !directory.mkdirs()) throw java.io.IOException("Couldn't prepare download storage")
                    val name = (message.mediaFileName ?: "attachment")
                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                        .take(100)
                    val output = File(directory, "received_${message.id}_$name")
                    try {
                        body.byteStream().use { input -> output.outputStream().use { sink -> input.copyTo(sink) } }
                    } catch (error: Exception) {
                        output.delete()
                        throw error
                    }
                    output
                }
                onComplete(file, null)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.e(error, "Attachment download failed for message ${message.id}")
                onComplete(null, error.message ?: "Couldn't download the attachment")
            }
        }
    }

    // ========================= VOICE PLAYBACK =========================

    fun togglePlayback(message: ChatMessage) {
        viewModelScope.launch {
            if (playingId == message.id) {
                stopPlayback()
                return@launch
            }
            stopPlayback()
            val mediaId = message.mediaStorageKey?.removePrefix("db:") ?: return@launch
            _state.value = _state.value.copy(playingMessageId = message.id)
            val file = withContext(Dispatchers.IO) {
                runCatching {
                    val resp = apiClient.fetchMedia(mediaId)
                    val body = resp.body() ?: error("empty body")
                    val f = File(appContext.cacheDir, "play_$mediaId.m4a")
                    f.outputStream().use { body.byteStream().copyTo(it) }
                    f
                }.getOrNull()
            }
            if (file == null) {
                _state.value = _state.value.copy(playingMessageId = null, error = "Playback failed")
                return@launch
            }
            withContext(Dispatchers.IO) {
                runCatching {
                    player = MediaPlayer().apply {
                        setDataSource(file.absolutePath)
                        prepare()
                        setOnCompletionListener {
                            _state.value = _state.value.copy(playingMessageId = null)
                            file.delete()
                        }
                        start()
                    }
                    playingId = message.id
                }.onFailure {
                    _state.value = _state.value.copy(playingMessageId = null, error = "Playback failed")
                    file.delete()
                }
            }
        }
    }

    private fun stopPlayback() {
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        playingId = null
        _state.value = _state.value.copy(playingMessageId = null, voicePreviewPlaying = false)
    }

    override fun onCleared() {
        typingBridge.stop()
        if (_state.value.recording) cancelRecording()
        stopPlayback()
        previewFile?.delete()
        previewFile = null
        super.onCleared()
    }
}
