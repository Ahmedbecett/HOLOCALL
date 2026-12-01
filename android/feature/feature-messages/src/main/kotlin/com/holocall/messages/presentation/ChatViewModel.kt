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
import com.holocall.network.data.model.SendMessageRequest
import com.holocall.network.data.model.MediaUploadResponse
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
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
)

/**
 * Chat detail ViewModel: text + voice notes + location sharing.
 * Polls GET conversations/:id/messages every 3s (standard mode, zero-cost
 * realtime approximation) while the screen is active.
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val apiClient: HolocallApiClient,
    tokenManager: com.holocall.network.data.local.TokenManager,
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

    fun start(conversationId: String, peerId: String) {
        this.conversationId = conversationId
        this.peerId = peerId
        _state.value = _state.value.copy(hasLocationPermission = hasLocationPermission())
        refreshMe()
        // Poll loop — stops when the ViewModel is cleared.
        viewModelScope.launch {
            while (isActive) {
                loadMessages(showSpinner = false)
                delay(3000)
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
        if (conversationId.isEmpty()) return
        viewModelScope.launch {
            if (showSpinner) _state.value = _state.value.copy(loading = true)
            when (val result = safeApiCall { apiClient.getMessages(conversationId) }) {
                is Result.Success -> {
                    val body = result.data.body()
                    val items = body?.items ?: emptyList()
                    _state.value = _state.value.copy(
                        loading = false,
                        error = null,
                        messages = items.map { it.toChatMessage() },
                    )
                    // Messenger behavior: opening/refreshing the chat reads it.
                    if (items.any { it.senderId != myUserId && it.readAt == null }) {
                        safeApiCall { apiClient.markAllMessagesRead(conversationId) }
                    }
                }
                is Result.Error -> {
                    _state.value = _state.value.copy(
                        loading = false,
                        error = result.message ?: "Network error",
                    )
                }
                else -> {}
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
        )
    }

    private fun MessageResponse.contentOrNull(): String? = null

    fun sendText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || conversationId.isEmpty()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(sending = true)
            val result = safeApiCall {
                apiClient.sendMessage(
                    conversationId,
                    SendMessageRequest(
                        messageType = "TEXT",
                        content = trimmed,
                        mediaStorageKey = null,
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
        if (_state.value.recording) stopRecording(send = false)
        stopPlayback()
        super.onCleared()
    }
}
