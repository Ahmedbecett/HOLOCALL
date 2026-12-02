package com.holocall.messages.presentation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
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
    val mediaStorageKey: String?, // "db:<uuid>" for voice notes
    val latitude: Double?,
    val longitude: Double?,
    val durationSec: Int?,
    val createdAt: String,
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
    // Voice recording
    val recording: Boolean = false,
    val recordingMs: Long = 0,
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
) : ViewModel() {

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
    private var recordingStartMs: Long = 0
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
        messagePollJob?.cancel()
        messagePollJob = null
        messageLoadJob?.cancel()
        messageLoadJob = null
        messageLoadConversationId = null
        messageLoadActive = false
        typingBridge.stop()

        this.conversationId = conversationId
        this.peerId = peerId
        _state.value = ChatState(hasLocationPermission = hasLocationPermission())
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
                delay(5000)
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
            latitude = lat,
            longitude = lng,
            durationSec = duration,
            createdAt = createdAt,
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

    fun sendText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || conversationId.isEmpty()) return
        val replyTo = _state.value.replyTo
        viewModelScope.launch {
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

    /** Photo picker result → POST /media → IMAGE message. */
    fun sendImage(uri: android.net.Uri) {
        viewModelScope.launch {
            _state.value = _state.value.copy(sending = true)
            try {
                val file = withContext(Dispatchers.IO) {
                    val f = File(appContext.cacheDir, "img_${System.currentTimeMillis()}.jpg")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        f.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Cannot open image")
                    f
                }
                val uploaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val body = file.asRequestBody("image/jpeg".toMediaType())
                        val part = MultipartBody.Part.createFormData("file", file.name, body)
                        apiClient.uploadMedia(part)
                    }
                }
                file.delete()
                val response = uploaded.getOrNull()
                val media = if (response?.isSuccessful == true) response.body() else null
                if (media == null) {
                    _state.value = _state.value.copy(sending = false, error = "Image upload failed")
                    return@launch
                }
                val sent = safeApiCall {
                    apiClient.sendMessage(
                        conversationId,
                        SendMessageRequest(
                            messageType = "IMAGE",
                            content = null,
                            mediaStorageKey = "db:${media.mediaId}",
                        ),
                    )
                }
                _state.value = _state.value.copy(
                    sending = false,
                    error = (sent as? Result.Error)?.message,
                )
                loadMessages(showSpinner = false)
            } catch (e: Exception) {
                _state.value = _state.value.copy(sending = false, error = e.message ?: "Send failed")
            }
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

    fun startRecording() {
        if (_state.value.recording) return
        try {
            val dir = File(appContext.cacheDir, "voice").apply { mkdirs() }
            val f = File(dir, "vn_${System.currentTimeMillis()}.m4a")
            val mr: MediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(32000)
            mr.setAudioSamplingRate(16000)
            mr.setAudioChannels(1)
            mr.setOutputFile(f.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            recordingFile = f
            recordingStartMs = System.currentTimeMillis()
            _state.value = _state.value.copy(recording = true, recordingMs = 0)
            // Live recording timer
            viewModelScope.launch {
                while (_state.value.recording && isActive) {
                    _state.value = _state.value.copy(recordingMs = System.currentTimeMillis() - recordingStartMs)
                    delay(250)
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "startRecording failed")
            _state.value = _state.value.copy(recording = false, error = "Recording failed")
        }
    }

    fun stopRecording(send: Boolean) {
        val mr = recorder ?: return
        recorder = null
        val durationSec = ((System.currentTimeMillis() - recordingStartMs) / 1000).toInt()
        _state.value = _state.value.copy(recording = false)
        runCatching { mr.stop() }
        runCatching { mr.release() }
        val f = recordingFile
        if (!send || f == null || !f.exists() || f.length() < 512) {
            f?.delete()
            return
        }
        uploadAndSendVoice(f, durationSec)
    }

    private fun uploadAndSendVoice(file: File, durationSec: Int) {
        viewModelScope.launch {
            _state.value = _state.value.copy(uploadingVoice = true)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = "audio/mp4"
                    val body = file.asRequestBody(mime.toMediaType())
                    val part = MultipartBody.Part.createFormData("file", file.name, body)
                    apiClient.uploadMedia(part)
                }
            }
            val response = result.getOrNull()
            val media: MediaUploadResponse? = if (response?.isSuccessful == true) response.body() else null
            if (media != null) {
                val sent = safeApiCall {
                    apiClient.sendMessage(
                        conversationId,
                        SendMessageRequest(
                            messageType = "AUDIO",
                            content = null,
                            mediaStorageKey = "db:${media.mediaId}",
                            metadata = mapOf("durationSec" to durationSec),
                        ),
                    )
                }
                _state.value = _state.value.copy(uploadingVoice = false, error = (sent as? Result.Error)?.message)
                loadMessages(showSpinner = false)
            } else {
                _state.value = _state.value.copy(uploadingVoice = false, error = "Upload failed")
            }
            file.delete()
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
        _state.value = _state.value.copy(playingMessageId = null)
    }

    override fun onCleared() {
        typingBridge.stop()
        if (_state.value.recording) stopRecording(send = false)
        stopPlayback()
        super.onCleared()
    }
}
