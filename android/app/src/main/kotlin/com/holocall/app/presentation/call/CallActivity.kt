package com.holocall.app.presentation.call

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.lifecycleScope
import com.google.ar.core.ArCoreApk
import com.holocall.app.ar.ArHologramView
import com.holocall.app.BuildConfig
import com.holocall.app.presence.DeviceInfoCollector
import com.holocall.app.service.CallService
import com.holocall.app.signaling.SignalingClient
import com.holocall.app.webrtc.FaceTrackingSink
import com.holocall.app.webrtc.LivePersonSegmenter
import com.holocall.app.webrtc.WebRtcManager
import com.holocall.calls.data.ActiveCallData
import com.holocall.calls.presentation.ActiveCallScreen
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.design.theme.HolocallTheme
import com.holocall.messages.presentation.ChatScreen
import com.holocall.messages.presentation.ChatViewModel
import com.holocall.network.data.local.AudioCaptureCoordinator
import com.holocall.network.data.local.CallPreferences
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.model.CreateConversationRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import org.webrtc.SdpObserver
import timber.log.Timber
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * Active Call Activity — the live WebRTC call screen.
 *
 * Flow (matches backend/src/signaling/signaling.gateway.ts):
 *  1. Caller: POST /calls -> CallActivity(isCaller=true, callId)
 *     Callee: FCM push -> IncomingCallActivity -> accept -> CallActivity(isCaller=false, callId)
 *  2. Both: connect Socket.IO (/signaling, JWT auth) -> join-room(callId)
 *  3. Caller waits for peer-ready, then sends an SDP offer.
 *  4. Callee sets remote offer, sends an answer.
 *  5. Both exchange trickle ICE candidates; P2P media flows directly.
 *
 * The 3D avatar (Unity) renders the remote side; the raw camera/mic feeds
 * WebRTC while lip-sync drives the hologram.
 */
@AndroidEntryPoint
class CallActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.holocall.common.util.LanguageManager.wrap(newBase))
    }

    companion object {
        const val EXTRA_CALL_ID = "callId"
        const val EXTRA_CONTACT_ID = "contactId"
        const val EXTRA_CONTACT_NAME = "contactName"
        const val EXTRA_CALL_TYPE = "callType"
        const val EXTRA_IS_CALLER = "isCaller"
        const val EXTRA_AVATAR_MODEL_KEY = "avatarModelKey"
        const val EXTRA_AVATAR_PREVIEW_KEY = "avatarPreviewKey"
        const val EXTRA_SESSION_ID = "sessionId"

        fun createIntent(
            context: Context,
            callId: String,
            contactId: String,
            contactName: String,
            callType: String,
            isCaller: Boolean = false,
        ): Intent {
            return Intent(context, CallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_CONTACT_ID, contactId)
                putExtra(EXTRA_CONTACT_NAME, contactName)
                putExtra(EXTRA_CALL_TYPE, callType)
                putExtra(EXTRA_IS_CALLER, isCaller)
            }
        }
    }

    @Inject lateinit var webrtcManager: WebRtcManager
    @Inject lateinit var tokenManager: TokenManager
    @Inject lateinit var apiClient: HolocallApiClient
    @Inject lateinit var audioCaptureCoordinator: AudioCaptureCoordinator
    private val callChatViewModel: ChatViewModel by viewModels()

    private val inCallChatVisibleState = mutableStateOf(false)
    private val inCallChatLoadingState = mutableStateOf(false)
    private val inCallChatConversationIdState = mutableStateOf<String?>(null)
    private val inCallChatErrorState = mutableStateOf<String?>(null)

    private var signalingClient: SignalingClient? = null
    private var isMicOn = true
    private var isSpeakerOn = true
    private var isCameraOn = true
    private var offerSent = false
    private val peerConnectionState = mutableStateOf(PeerConnection.PeerConnectionState.NEW)
    private val localCameraAvailable = mutableStateOf(false)
    private var callSetupStarted = false
    private var callEndRequested = false

    private val callId: String? get() = intent.getStringExtra(EXTRA_CALL_ID)
    private val isCaller: Boolean get() = intent.getBooleanExtra(EXTRA_IS_CALLER, false)

    // Tracks media toggle state for the UI (WebRTC tracks updated directly).
    private val callEndedSignal = mutableStateOf(false)

    // Live lip-sync (Phase B1): local mic level -> peer over signaling;
    // the peer's level drives the hologram's mouth in real time.
    private val peerSpeakingLevel = mutableStateOf(0f)
    private var micLevelJob: kotlinx.coroutines.Job? = null
    private val micStatsInFlight = AtomicBoolean(false)
    private val pendingRemoteIceCandidates = ConcurrentLinkedQueue<IceCandidate>()
    @Volatile private var remoteDescriptionReady = false
    private var iceRestartJob: kotlinx.coroutines.Job? = null
    private var iceRestartAttempts = 0
    @Volatile private var latestIceState = PeerConnection.IceConnectionState.NEW
    private var connectionTimeoutJob: kotlinx.coroutines.Job? = null

    // Facial presence (Phase B2): local face -> peer hologram; the peer's
    // face drives our hologram head/expression. PIP shows the real camera.
    private var faceSink: FaceTrackingSink? = null
    private val peerPresenceYaw = mutableStateOf(0f)
    private val peerPresenceRoll = mutableStateOf(0f)
    private val peerPresenceSmile = mutableStateOf(0f)
    private val remoteVideoTrackState = mutableStateOf<org.webrtc.VideoTrack?>(null)

    // Phase C — Holographic Presence: live segmented cut-out of the REMOTE
    // speaker (MediaPipe SelfieSegmenter), fed into the hologram stage.
    private val livePersonState = mutableStateOf<android.graphics.Bitmap?>(null)
    private val livePersonAspectState = mutableStateOf(0.5625f)
    private var personSegmenter: LivePersonSegmenter? = null

    // A2 — REAL DEPTH (SYSTEM B): MiDaS Small runs on-device over the peer's
    // cut-out and its depth map becomes geometry in the hologram stage.
    private val livePersonDepthState = mutableStateOf<android.graphics.Bitmap?>(null)
    private val depthStatusState = mutableStateOf("")
    private var depthRepository: com.holocall.app.depth.DepthModelRepository? = null
    private var depthEstimator: com.holocall.app.depth.MidasDepthEstimator? = null
    private var depthJob: kotlinx.coroutines.Job? = null

    // SYSTEM B consent (privacy): the peer's REAL likeness is only projected as
    // a 3D hologram after they explicitly allow it. "idle" | "waiting" |
    // "granted" | "denied" — anything but "granted" keeps the normal video.
    private val presenceConsentState = mutableStateOf("idle")

    // Motion engine (3D video call): the peer's measured face/body motion arrives
    // as motion packets; the mouth opening is applied to the 3D stage.
    private val peerMouthState = mutableStateOf(0f)
    private val peerMotionState = mutableStateOf<com.holocall.avatar.motion.MotionPacket?>(null)
    private val motionStatusState = mutableStateOf("off")
    @Volatile private var motionTracker: com.holocall.app.webrtc.HumanMotionTracker? = null
    @Volatile private var lastMotionSentMs = 0L
    private val presenceRequestFromState = mutableStateOf<String?>(null)

    // Digital glass mirror + REAL connection stats (getStats) + AR support.
    private val peerDeviceState = mutableStateOf<JSONObject?>(null)
    private val netRttState = mutableStateOf<Int?>(null)
    private val netRelayState = mutableStateOf<Boolean?>(null)
    private val arStatusState = mutableStateOf("")
    private var callPreferences: CallPreferences? = null
    private var deviceInfoJob: kotlinx.coroutines.Job? = null
    private var statsJob: kotlinx.coroutines.Job? = null

    @Volatile
    private var arSupported = false

    /** Honest ARCore support check (optional feature — never blocks the call). */
    private fun checkArSupport() {
        arSupported = try {
            val availability = ArCoreApk.getInstance().checkAvailability(this)
            if (availability == ArCoreApk.Availability.UNKNOWN_CHECKING ||
                availability == ArCoreApk.Availability.UNKNOWN_TIMED_OUT
            ) {
                Thread {
                    arSupported = ArCoreApk.getInstance().checkAvailability(this).isSupported
                }.apply { isDaemon = true }.start()
                false
            } else {
                availability.isSupported
            }
        } catch (t: Throwable) {
            Timber.w(t, "ARCore availability check failed")
            false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.holocall.app.service.CallActivityState.inCall = true
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        audioCaptureCoordinator.beginCall()

        // Holographic Presence: consent store + honest ARCore support check.
        callPreferences = CallPreferences(this)
        checkArSupport()

        // The hologram stage is a full-screen GLSurfaceView: its surface is
        // composited BELOW the window, so the window background must be
        // transparent or it would paint over the GL scene.
        window.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),
        )

        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"

        setContent {
            HolocallTheme {
                BackHandler(enabled = !callEndedSignal.value) { handleEndCall() }

                // Microphone is required for every call; camera access is only
                // requested for video-capable modes.
                val mediaPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) {
                    val microphoneGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    val cameraRequired = callType != "AUDIO"
                    val cameraGranted = checkSelfPermission(Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                    when {
                        !microphoneGranted -> endCallBeforeMediaSetup("Microphone permission is required to join a call.")
                        cameraRequired && !cameraGranted -> endCallBeforeMediaSetup(
                            "Camera permission is required for a video or 3D call. Choose Voice Call to join without a camera.",
                        )
                        else -> startCallSetupOnce()
                    }
                }

                LaunchedEffect(callType) {
                    val requiredPermissions = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (callType != "AUDIO") add(Manifest.permission.CAMERA)
                    }
                    val missingPermissions = requiredPermissions.filter { permission ->
                        checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
                    }
                    if (missingPermissions.isEmpty()) {
                        startCallSetupOnce()
                    } else {
                        mediaPermissionLauncher.launch(missingPermissions.toTypedArray())
                    }
                }

                LaunchedEffect(callEndedSignal.value) {
                    if (callEndedSignal.value) {
                        if (!callEndRequested) {
                            callEndRequested = true
                            callId?.takeIf { it.isNotBlank() }?.let(::requestServerCallEnd)
                        }
                        finish()
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    // Transparent: the hologram stage (GLSurfaceView) renders
                    // its own full-screen scene underneath and must not be
                    // covered by an opaque window background.
                    color = Color.Transparent,
                ) {
                    var callData by remember { mutableStateOf(getCallDataFromIntent()) }

                    // Fetch the peer's avatar GLB (signed URL) for the hologram.
                    LaunchedEffect(callData.contactId) {
                        if (callData.contactId.isNotBlank()) {
                            when (val res = safeApiCall { apiClient.getPeerAvatar(callData.contactId) }) {
                                is Result.Success -> {
                                    val url = res.data.body()?.avatar?.modelUrl
                                    if (!url.isNullOrBlank()) {
                                        callData = callData.copy(remoteAvatarUrl = url)
                                    } else {
                                        Timber.d("Peer avatar has no model URL — hologram uses fallback")
                                    }
                                }
                                is Result.Error -> Timber.w("Peer avatar fetch failed — hologram uses fallback")
                                is Result.Loading -> Unit
                            }
                        }
                    }

                    // Standard Video mode: attach the LOCAL camera track for
                    // the self-view PIP (tracks exist after setupCall).
                    LaunchedEffect(peerConnectionState.value) {
                        if (peerConnectionState.value == PeerConnection.PeerConnectionState.CONNECTED &&
                            callData.localVideoTrack == null
                        ) {
                            webrtcManager.localVideoTrack()?.let {
                                callData = callData.copy(localVideoTrack = it)
                            }
                        }
                    }

                    // SYSTEM B consent prompt: the peer asked to see me in 3D.
                    presenceRequestFromState.value?.let { _ ->
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { },
                            title = { Text("طلب حضور ثلاثي الأبعاد") },
                            text = {
                                Text(
                                    "يريد الطرف الآخر رؤيتك في المكالمة كحضور ثلاثي الأبعاد " +
                                        "يتجاوز حدود الشاشة. لا يُرسل أي شيء قبل موافقتك، " +
                                        "ويمكنك الرفض ومتابعة المكالمة بالفيديو العادي.",
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    presenceRequestFromState.value = null
                                    callId?.takeIf { it.isNotBlank() }?.let { room ->
                                        signalingClient?.sendPresenceConsent(room, true)
                                    }
                                }) { Text("أوافق") }
                            },
                            dismissButton = {
                                TextButton(onClick = {
                                    presenceRequestFromState.value = null
                                    callId?.takeIf { it.isNotBlank() }?.let { room ->
                                        signalingClient?.sendPresenceConsent(room, false)
                                    }
                                }) { Text("رفض") }
                            },
                        )
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        ActiveCallScreen(
                            callData = callData,
                            connectionStatus = peerConnectionState.value.name,
                            hasLocalCamera = localCameraAvailable.value,
                            peerSpeakingLevel = peerSpeakingLevel.value,
                            remoteVideoTrack = remoteVideoTrackState.value,
                            eglContext = webrtcManager.eglContext(),
                            presenceYaw = peerPresenceYaw.value,
                            presenceRoll = peerPresenceRoll.value,
                            presenceSmile = peerPresenceSmile.value,
                            peerMouthOpen = peerMouthState.value,
                            peerMotion = peerMotionState.value,
                            livePerson = livePersonState.value,
                            livePersonAspect = livePersonAspectState.value,
                            livePersonDepth = livePersonDepthState.value,
                            depthStatus = depthStatusState.value,
                            peerDeviceDescribe = DeviceInfoCollector.describe(peerDeviceState.value),
                            peerBattery = DeviceInfoCollector.batteryPercent(peerDeviceState.value),
                            peerCharging = DeviceInfoCollector.isCharging(peerDeviceState.value),
                            netRttMs = netRttState.value,
                            netRelay = netRelayState.value,
                            arStatus = arStatusState.value,
                            presenceConsent = presenceConsentState.value,
                            onHologramToggle = { enabled ->
                                if (enabled) {
                                    when (presenceConsentState.value) {
                                        "granted" -> ensurePersonSegmenter()
                                        "waiting" -> {
                                            // Re-send politely — the first request may have been lost
                                            // before the room was joined. Still show waiting UI.
                                            val room = callId
                                            if (!room.isNullOrBlank()) {
                                                signalingClient?.sendPresenceRequest(room)
                                                Toast.makeText(this@CallActivity, "تم إعادة إرسال طلب الحضور 3D", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        else -> {
                                            val room = callId
                                            if (room.isNullOrBlank()) {
                                                Toast.makeText(
                                                    this@CallActivity,
                                                    "لا يمكن طلب الحضور 3D الآن",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            } else {
                                                presenceConsentState.value = "waiting"
                                                signalingClient?.sendPresenceRequest(room)
                                            }
                                        }
                                    }
                                } else {
                                    // Turning off 3D keeps the call on normal video
                                    Toast.makeText(this@CallActivity, "تم إيقاف العرض ثلاثي الأبعاد", Toast.LENGTH_SHORT).show()
                                }
                            },
                            arStage = if (callData.callType == "AR" && arSupported) { {
                                AndroidView(
                                    factory = { ctx ->
                                        ArHologramView(ctx, onReady = { ok ->
                                            if (!ok) {
                                                arSupported = false
                                                runOnUiThread {
                                                    Toast.makeText(
                                                        this@CallActivity,
                                                        "AR unavailable on this device — 3D hologram stage",
                                                        Toast.LENGTH_LONG,
                                                    ).show()
                                                }
                                            }
                                        }).apply {
                                            onStatus = { st -> runOnUiThread { arStatusState.value = st } }
                                            setModelUrl(callData.remoteAvatarUrl)
                                            setSpeakingLevel(peerSpeakingLevel.value)
                                            setPresence(peerPresenceYaw.value, peerPresenceRoll.value)
                                            setPeerMouthOpen(peerMouthState.value)
                                        }
                                    },
                                    update = { view ->
                                        view.setModelUrl(callData.remoteAvatarUrl)
                                        view.setSpeakingLevel(peerSpeakingLevel.value)
                                        view.setPresence(peerPresenceYaw.value, peerPresenceRoll.value)
                                        view.setPeerMouthOpen(peerMouthState.value)
                                    },
                                )
                            } } else null,
                            onToggleMic = { handleToggleMic() },
                            onToggleSpeaker = { handleToggleSpeaker() },
                            onToggleCamera = { handleToggleCamera() },
                            onSwitchCamera = { handleSwitchCamera() },
                            onEndCall = { handleEndCall() },
                            onChangeAngle = { /* handled inside the hologram stage */ },
                            onChangeBackground = { /* handled inside the hologram stage */ },
                            onOpenChat = { openInCallChat() },
                        )

                        if (inCallChatVisibleState.value) {
                            Dialog(
                                onDismissRequest = { closeInCallChat() },
                                properties = DialogProperties(usePlatformDefaultWidth = false),
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(0.88f)
                                        .padding(horizontal = 10.dp, vertical = 18.dp),
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.background,
                                ) {
                                    val conversationId = inCallChatConversationIdState.value
                                    when {
                                        !conversationId.isNullOrBlank() -> ChatScreen(
                                            conversationId = conversationId,
                                            peerId = intent.getStringExtra(EXTRA_CONTACT_ID).orEmpty(),
                                            peerName = intent.getStringExtra(EXTRA_CONTACT_NAME).orEmpty(),
                                            onBack = { closeInCallChat() },
                                            viewModel = callChatViewModel,
                                            inCall = true,
                                        )
                                        inCallChatLoadingState.value -> androidx.compose.foundation.layout.Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = androidx.compose.ui.Alignment.Center,
                                        ) {
                                            androidx.compose.foundation.layout.Column(
                                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                            ) {
                                                androidx.compose.material3.CircularProgressIndicator()
                                                Text("Opening chat…", modifier = Modifier.padding(top = 12.dp))
                                            }
                                        }
                                        else -> androidx.compose.foundation.layout.Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(24.dp),
                                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                        ) {
                                            Text(inCallChatErrorState.value ?: "Could not open this conversation")
                                            TextButton(onClick = { openInCallChat() }) { Text("Try again") }
                                            TextButton(onClick = { closeInCallChat() }) { Text("Close") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    }

    // ============================================================
    // WebRTC + Signaling
    // ============================================================

    /**
     * ICE servers: STUN always available; TURN (UDP/TCP/TLS via Metered)
     * is fetched from the backend endpoint /ice-servers for the logged-in
     * user. Credentials live only in server env vars — they arrive here
     * over HTTPS at call time and are never logged, never embedded in the
     * APK, and never committed to Git. Falls back to the built-in STUN
     * server on any failure so calls on permissive networks still connect.
     */
    private suspend fun fetchIceServers(): List<PeerConnection.IceServer> {
        val fallback = listOf(
            PeerConnection.IceServer.builder(BuildConfig.STUN_SERVER).createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.relay.metered.ca:80").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer(),
        )
        return try {
            val resp = apiClient.getIceServers()
            val body = resp.body()
            if (!resp.isSuccessful || body == null) {
                Timber.w("ICE servers fetch failed (HTTP ${resp.code()}) — STUN-only fallback")
                return fallback
            }
            val servers = body.iceServers.mapNotNull { dto ->
                if (dto.urls.isEmpty()) return@mapNotNull null
                val builder = PeerConnection.IceServer.builder(dto.urls)
                dto.username?.let { builder.setUsername(it) }
                dto.credential?.let { builder.setPassword(it) }
                builder.createIceServer()
            }
            if (servers.isEmpty()) {
                Timber.w("ICE servers empty — STUN-only fallback")
                fallback
            } else {
                Timber.i("ICE servers loaded: ${servers.size} entries (turnAvailable=${body.turnAvailable})")
                servers
            }
        } catch (e: Exception) {
            Timber.w(e, "ICE servers fetch error — STUN-only fallback")
            fallback
        }
    }

    private fun startCallSetupOnce() {
        if (callSetupStarted) return
        callSetupStarted = true
        startCallService()
        lifecycleScope.launch { setupCall() }
    }

    private fun requestServerCallEnd(id: String) {
        val intent = Intent(this, CallService::class.java).apply {
            action = CallService.ACTION_END_CALL
            putExtra(CallService.EXTRA_CALL_ID, id)
        }
        runCatching { startService(intent) }
            .onFailure { Timber.w(it, "Could not start call cleanup service") }
    }

    private fun endCallBeforeMediaSetup(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        callId?.takeIf { it.isNotBlank() }?.let(::requestServerCallEnd)
        finish()
    }

    private suspend fun setupCall() {
        try {
            setupCallInternal()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Timber.e(error, "Call setup failed; closing the server call and releasing local media")
            Toast.makeText(this, "Couldn't connect this call. Please try again.", Toast.LENGTH_LONG).show()
            callId?.takeIf { it.isNotBlank() }?.let(::requestServerCallEnd)
            finish()
        }
    }

    /**
     * Start (or reuse) the live-person segmenter for THIS call.
     *
     * Hologram/AR/voice calls start it eagerly. Standard video calls start it
     * only when the user turns "3D Hologram" on, so an ordinary video call never
     * pays the ~5 fps segmentation cost on low-end phones. If the remote video
     * track already arrived it is attached immediately; otherwise onTrackAdded
     * attaches it later.
     */
    /**
     * A2 — downloads (once, verified) and loads the MiDaS depth model.
     * Everything happens off the UI thread; if anything fails the call simply
     * keeps the flat hologram (the feature is additive, never a hard dependency).
     */
    private fun prepareDepthEngine() {
        if (depthEstimator != null || depthJob != null) return
        depthStatusState.value = "Depth: downloading model…"
        depthJob = lifecycleScope.launch {
            val repository = depthRepository ?: com.holocall.app.depth.DepthModelRepository(this@CallActivity)
                .also { depthRepository = it }
            // In a call we only spend mobile data when the user is on Wi-Fi;
            // otherwise the model stays unavailable until Settings > Avatar >
            // "Depth engine test" downloads it explicitly.
            val file = repository.ensureModel(allowMetered = false)
            if (file == null) {
                depthStatusState.value = "Depth: model unavailable"
                Timber.w("Depth model unavailable — flat hologram stays")
                return@launch
            }
            val estimator = com.holocall.app.depth.MidasDepthEstimator()
            val info = withContext(kotlinx.coroutines.Dispatchers.Default) { estimator.load(file) }
            if (info == null) {
                depthStatusState.value = "Depth: model rejected"
                estimator.close()
                return@launch
            }
            depthEstimator = estimator
            depthStatusState.value = "Depth: real (${info.backend})"
            Timber.i("Depth engine ready: ${info.inputShape} -> ${info.outputShape} on ${info.backend}")
        }
    }

    /** Runs on the segmentation thread — returns a grayscale depth bitmap. */
    private fun runDepthOnCutout(cutout: android.graphics.Bitmap): android.graphics.Bitmap? {
        val estimator = depthEstimator ?: return null
        if (!estimator.isReady) return null
        // A fresh preview bitmap per depth frame keeps the renderer's identity
        // check meaningful (same instance = nothing new to upload).
        val depth = estimator.estimate(cutout, null) ?: return null
        runOnUiThread {
            depthStatusState.value = "Depth: real · ${depth.inferenceMs} ms"
        }
        return depth.preview
    }

    private fun ensurePersonSegmenter() {
        if (personSegmenter != null) return
        personSegmenter = LivePersonSegmenter(
            context = this@CallActivity,
            onPerson = { cutout, aspect, depth ->
                runOnUiThread {
                    livePersonState.value = cutout
                    livePersonAspectState.value = aspect
                    livePersonDepthState.value = depth
                }
            },
            // ~2 fps MiDaS inference on the segmentation thread.
            depthProvider = { bitmap -> runDepthOnCutout(bitmap) },
        )
        prepareDepthEngine()
        remoteVideoTrackState.value?.let { track ->
            runCatching { track.addSink(personSegmenter!!.videoSink) }
                .onFailure { Timber.w(it, "Hologram: could not attach the person segmenter") }
        }
        Timber.i("Hologram: live-person segmenter started on demand")
    }

    private suspend fun setupCallInternal() {
        // A blank id would paint a call screen that can never connect — the
        // "fake call screen" the product rules forbid.
        val id = callId?.takeIf { it.isNotBlank() } ?: run {
            Timber.w("CallActivity started without a usable callId")
            Toast.makeText(this, "تعذّر فتح المكالمة: لا يوجد معرّف مكالمة", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val accessToken = tokenManager.getAccessToken() ?: run {
            Timber.w("No access token — cannot join signaling room")
            requestServerCallEnd(id)
            Toast.makeText(this, "Your session expired. Please sign in again.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        // 1) WebRTC engine (process-wide init is handled inside the manager)

        // Holographic Presence (Phase C): segment the REMOTE speaker's video
        // into a live cut-out for the hologram stage — hologram/AR modes only
        // (Standard mode keeps the raw P2P video, zero extra cost).
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"
        // SYSTEM B: hologram/AR calls project the REAL person, so they need the
        // peer's consent before anything is rendered. Until it arrives the call
        // stays on the normal video path (no silent projection).
        // Human telepresence is the product, so every call with video asks the
        // peer for presence consent. Until they answer, the call runs on the
        // real video feed — asking never blocks or delays the connection.
        val wantsHologramCall = callType != "AUDIO"
        // Start idle — we only show "waiting" after the signaling room is
        // actually joined. Setting "waiting" before join caused the UI to
        // display بانتظار... forever when the request was rejected by the
        // server as "Join the signaling room before..." (race).
        if (wantsHologramCall) {
            // Fresh call — reset any stale waiting state from a previous attempt
            if (presenceConsentState.value != "granted") {
                presenceConsentState.value = "idle"
            }
        } else {
            presenceConsentState.value = "idle"
        }

        webrtcManager.initialize(object : WebRtcManager.Listener {
            override fun onIceCandidate(candidate: IceCandidate) {
                signalingClient?.sendIceCandidate(id, candidateToJson(candidate))
            }

            override fun onTrackAdded(track: MediaStreamTrack) {
                Timber.d("Remote track added: ${track.kind()}")
                if (track.kind() == "video") {
                    val videoTrack = track as org.webrtc.VideoTrack
                    runOnUiThread { remoteVideoTrackState.value = videoTrack }
                    // Feed the segmenter so the hologram shows the real person.
                    personSegmenter?.let { videoTrack.addSink(it.videoSink) }
                }
            }

            override fun onConnectionStateChange(state: PeerConnection.PeerConnectionState) {
                Timber.d("Peer connection state: $state")
                runOnUiThread { peerConnectionState.value = state }
            }

            override fun onIceConnectionStateChange(state: PeerConnection.IceConnectionState) {
                Timber.i("ICE connection state: $state")
                runOnUiThread { handleIceConnectionState(id, state) }
            }

            override fun onCallEnded() {
                runOnUiThread { callEndedSignal.value = true }
            }
        })

        // ICE: STUN + TURN (from backend, JWT-authorized) with graceful
        // STUN-only fallback — see fetchIceServers().
        val iceServers = fetchIceServers()
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        webrtcManager.createPeerConnection(iceServers, rtcConfig)
        webrtcManager.createLocalTracks(enableVideo = callType != "AUDIO")
        runOnUiThread { localCameraAvailable.value = webrtcManager.localVideoTrack() != null }
        webrtcManager.toggleSpeaker(isSpeakerOn)

        // 2) Signaling
        val client = SignalingClient(BuildConfig.WS_SIGNALING_URL, accessToken)
        signalingClient = client
        client.connect(object : SignalingClient.Listener {
            override fun onRoomJoined(roomId: String) {
                Timber.i("Joined signaling room $roomId — requesting 3D presence if needed")
                if (wantsHologramCall && presenceConsentState.value == "idle") {
                    presenceConsentState.value = "waiting"
                    // Small delay ensures server has fully added us to room before relaying
                    lifecycleScope.launch {
                        delay(300)
                        if (!callEndRequested && presenceConsentState.value == "waiting") {
                            client.sendPresenceRequest(id)
                        }
                    }
                } else if (wantsHologramCall && presenceConsentState.value == "waiting") {
                    // Already waiting — re-send to cover the case where the first
                    // request was sent before join and was rejected.
                    lifecycleScope.launch {
                        delay(500)
                        if (!callEndRequested) client.sendPresenceRequest(id)
                    }
                }
            }
            override fun onRoomJoinError(message: String) {
                Timber.w("Room join failed: $message")
                runOnUiThread {
                    Toast.makeText(this@CallActivity, "فشل الاتصال بالغرفة: $message", Toast.LENGTH_LONG).show()
                }
            }
            override fun onPeerReady(from: String) {
                Timber.d("Peer ready: $from (isCaller=$isCaller)")
                // Messenger-style ringback while the callee is picking up.
                if (isCaller) com.holocall.app.util.CallTonePlayer.playOutgoingRingback(this@CallActivity)
                // Ensure 3D presence request is sent once peer is present
                if (wantsHologramCall && presenceConsentState.value == "idle") {
                    presenceConsentState.value = "waiting"
                    client.sendPresenceRequest(id)
                } else if (wantsHologramCall && presenceConsentState.value == "waiting") {
                    // Peer just arrived — our earlier request may have gone to empty room; re-send
                    client.sendPresenceRequest(id)
                }
                // The CALLER initiates the SDP negotiation once both sides sit in the room.
                if (isCaller && !offerSent) {
                    offerSent = true
                    createAndSendOffer(id)
                }
            }

            override fun onOffer(type: String, sdp: String, from: String) {
                // Buffer trickle candidates until the remote description is applied.
                remoteDescriptionReady = false
                val remoteSdp = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp)
                webrtcManager.setRemoteDescription(remoteSdp, simpleObserver(
                    onSetSuccess = {
                        remoteDescriptionReady = true
                        flushRemoteIceCandidates()
                        createAndSendAnswer(id)
                    },
                    onSetFailure = { Timber.e("setRemoteDescription(offer) failed: $it") },
                ))
            }

            override fun onAnswer(type: String, sdp: String, from: String) {
                com.holocall.app.util.CallTonePlayer.stopAll()
                remoteDescriptionReady = false
                val remoteSdp = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp)
                webrtcManager.setRemoteDescription(remoteSdp, simpleObserver(
                    onSetSuccess = {
                        remoteDescriptionReady = true
                        flushRemoteIceCandidates()
                        Timber.d("Remote answer applied — call establishing")
                    },
                    onSetFailure = { Timber.e("setRemoteDescription(answer) failed: $it") },
                ))
            }

            override fun onIceCandidate(candidate: JSONObject, from: String) {
                val ice = IceCandidate(
                    candidate.optString("sdpMid", "0"),
                    candidate.optInt("sdpMLineIndex", 0),
                    candidate.optString("candidate"),
                )
                if (remoteDescriptionReady) webrtcManager.addIceCandidate(ice)
                else pendingRemoteIceCandidates.add(ice)
            }

            override fun onCallEnded(from: String) {
                runOnUiThread { callEndedSignal.value = true }
            }

            override fun onSpeakingLevel(level: Float) {
                runOnUiThread { peerSpeakingLevel.value = level }
            }

            override fun onMotion(encoded: String) {
                // Untrusted input from the network: decode failure is silent.
                val packet = com.holocall.avatar.motion.MotionPacket.decode(encoded) ?: return
                runOnUiThread {
                    peerMotionState.value = packet
                    peerMouthState.value = packet.jawOpen
                    peerPresenceYaw.value = packet.headYaw
                    peerPresenceRoll.value = packet.headRoll
                    peerPresenceSmile.value = packet.mouthSmile
                }
            }

            override fun onPresence(yaw: Float, roll: Float, smile: Float) {
                runOnUiThread {
                    peerPresenceYaw.value = yaw
                    peerPresenceRoll.value = roll
                    peerPresenceSmile.value = smile
                }
            }

            override fun onPresenceRequest(from: String) {
                // The peer wants to see ME in 3D — only the user can allow that.
                runOnUiThread { presenceRequestFromState.value = "peer" }
            }

            override fun onPresenceConsent(from: String, allowed: Boolean) {
                runOnUiThread {
                    if (allowed) {
                        presenceConsentState.value = "granted"
                        ensurePersonSegmenter()
                        Toast.makeText(
                            this@CallActivity,
                            "وافق الطرف الآخر على الحضور ثلاثي الأبعاد",
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        presenceConsentState.value = "denied"
                        Toast.makeText(
                            this@CallActivity,
                            "رفض الطرف الآخر الحضور ثلاثي الأبعاد — الفيديو العادي",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }

            override fun onDeviceInfo(device: JSONObject) {
                runOnUiThread { peerDeviceState.value = device }
            }

            override fun onAuthError(message: String) {
                Timber.w("Signaling auth error: $message")
                runOnUiThread {
                    Toast.makeText(this@CallActivity, "انتهت الجلسة، يرجى تسجيل الدخول مرة أخرى", Toast.LENGTH_LONG).show()
                    callEndedSignal.value = true
                }
            }

            override fun onDisconnected(reason: String) {
                Timber.w("Signaling disconnected: $reason")
                // Only warn if we were not already ending; a transient drop can recover via socket.io reconnect
                if (!callEndRequested && latestIceState != PeerConnection.IceConnectionState.CONNECTED) {
                    Timber.w("Signaling dropped while not connected — ICE may stall")
                }
            }

        })

        // Lip-sync level comes from WebRTC's existing audio capture stats. Do
        // not open a parallel AudioRecord while WebRTC owns the microphone.
        micLevelJob = lifecycleScope.launch {
            while (isActive && !callEndRequested) {
                if (!isMicOn) {
                    client.sendSpeakingLevel(id, 0f)
                } else if (micStatsInFlight.compareAndSet(false, true)) {
                    webrtcManager.sampleLocalAudioLevel { level ->
                        micStatsInFlight.set(false)
                        if (signalingClient === client) {
                            client.sendSpeakingLevel(id, if (isMicOn) level else 0f)
                        }
                    }
                }
                delay(180)
            }
        }

        // ON-DEVICE MOTION ENGINE (3D video call): the frames this phone already
        // sends are also fed to Face/Pose/Hand landmarkers; the result is packed
        // and relayed to the peer. Failure disables the feature, never the call.
        startMotionEngine(id, client)

        // Facial presence (Phase B2): the local face (from the very frames
        // the call sends) drives the peer's hologram head + smile.
        // When the motion engine is running it carries the same head/face data in
        // a richer packet, so the older presence stream is muted to avoid two
        // sources fighting over the peer's head on every frame.
        faceSink = FaceTrackingSink { yaw, roll, smile ->
            if (motionStatusState.value != "ready") client.sendPresence(id, yaw, roll, smile)
        }
        webrtcManager.addLocalFrameSink(faceSink!!)

        // Digital glass mirror (Phase C): send THIS device's info every 60 s
        // — ONLY if the user enabled consent in Settings (privacy-first).
        deviceInfoJob = lifecycleScope.launch {
            while (true) {
                try {
                    if (callPreferences?.shareDeviceInfoOnce() == true) {
                        client.sendDeviceInfo(id, DeviceInfoCollector.collect(this@CallActivity))
                    }
                } catch (t: Throwable) {
                    Timber.w(t, "device-info send failed")
                }
                kotlinx.coroutines.delay(60_000)
            }
        }

        // REAL connection truth for the mirror panel: WebRTC getStats every 5 s.
        statsJob = lifecycleScope.launch {
            while (true) {
                webrtcManager.sampleConnectionStats { rtt, relay ->
                    runOnUiThread {
                        netRttState.value = rtt
                        netRelayState.value = relay
                    }
                }
                kotlinx.coroutines.delay(5_000)
            }
        }

        client.joinRoom(id)
        startConnectionWatchdog(id)
        // Presence request is now sent from onRoomJoined / onPeerReady after
        // the server confirms we are in the room — not here where it would
        // be rejected as "Join the signaling room before...".
    }

    /**
     * Starts the on-device motion tracker and streams its packets to the peer.
     *
     * Models are downloaded once (Apache-2.0 MediaPipe files) and cached; if
     * that fails the feature reports its status and the call continues.
     */
    private fun startMotionEngine(id: String, client: SignalingClient) {
        if (motionTracker != null) return
        val tracker = com.holocall.app.webrtc.HumanMotionTracker(
            context = this,
            onPacket = { packet ->
                val now = android.os.SystemClock.elapsedRealtime()
                // 12 fps cap: motion must not compete with the video encoder.
                if (now - lastMotionSentMs >= 80L) {
                    lastMotionSentMs = now
                    runCatching { client.sendMotion(id, packet.encode()) }
                }
            },
            onStatus = { status ->
                runOnUiThread { motionStatusState.value = status.name.lowercase() }
            },
        )
        motionTracker = tracker
        webrtcManager.addLocalFrameSink(tracker.videoSink)
        tracker.start()
        Timber.i("Motion engine: starting on-device face/pose/hand tracking")
    }

    private fun stopMotionEngine() {
        motionTracker?.let { tracker ->
            webrtcManager.removeLocalFrameSink(tracker.videoSink)
            tracker.stop()
        }
        motionTracker = null
    }

    private fun createAndSendOffer(id: String, iceRestart: Boolean = false) {
        if (callEndRequested) return
        val constraints = MediaConstraints()
        if (iceRestart) {
            constraints.mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
        }
        webrtcManager.createOffer(constraints, simpleObserver(
            onCreateSuccess = { sdp ->
                // SDP must be installed before it is signaled; otherwise the
                // peer can answer before this PeerConnection reaches have-local-offer.
                webrtcManager.setLocalDescription(sdp, simpleObserver(
                    onSetSuccess = {
                        signalingClient?.sendOffer(id, sdp.type.canonicalForm(), sdp.description)
                        Timber.i("${if (iceRestart) "ICE-restart o" else "O"}ffer sent")
                    },
                    onSetFailure = { Timber.e("setLocalDescription(offer) failed: $it") },
                ))
            },
            onCreateFailure = { Timber.e("createOffer failed: $it") },
        ))
    }

    private fun createAndSendAnswer(id: String) {
        if (callEndRequested) return
        webrtcManager.createAnswer(MediaConstraints(), simpleObserver(
            onCreateSuccess = { sdp ->
                webrtcManager.setLocalDescription(sdp, simpleObserver(
                    onSetSuccess = {
                        signalingClient?.sendAnswer(id, sdp.type.canonicalForm(), sdp.description)
                        Timber.d("Answer sent")
                    },
                    onSetFailure = { Timber.e("setLocalDescription(answer) failed: $it") },
                ))
            },
            onCreateFailure = { Timber.e("createAnswer failed: $it") },
        ))
    }

    private fun flushRemoteIceCandidates() {
        while (true) {
            val candidate = pendingRemoteIceCandidates.poll() ?: break
            webrtcManager.addIceCandidate(candidate)
        }
    }

    private fun handleIceConnectionState(callId: String, state: PeerConnection.IceConnectionState) {
        latestIceState = state
        when (state) {
            PeerConnection.IceConnectionState.CONNECTED,
            PeerConnection.IceConnectionState.COMPLETED -> {
                iceRestartAttempts = 0
                iceRestartJob?.cancel()
                iceRestartJob = null
                connectionTimeoutJob?.cancel()
                connectionTimeoutJob = null
                // ICE connected means media can flow — reflect it in UI even if
                // PeerConnectionState is still lagging (WebRTC quirk).
                if (peerConnectionState.value != PeerConnection.PeerConnectionState.CONNECTED) {
                    peerConnectionState.value = PeerConnection.PeerConnectionState.CONNECTED
                    com.holocall.app.util.CallTonePlayer.stopAll()
                }
            }
            PeerConnection.IceConnectionState.CHECKING -> {
                // Still negotiating — ensure timeout watchdog is running
            }
            PeerConnection.IceConnectionState.DISCONNECTED -> scheduleIceRestart(callId, 5_000)
            PeerConnection.IceConnectionState.FAILED -> {
                // Immediate user feedback for TURN-required failures
                runOnUiThread {
                    Toast.makeText(this, "فشل الاتصال المباشر — قد تحتاج شبكة مختلفة أو TURN", Toast.LENGTH_LONG).show()
                }
                scheduleIceRestart(callId, 250)
            }
            else -> Unit
        }
    }

    private fun startConnectionWatchdog(callId: String) {
        connectionTimeoutJob?.cancel()
        connectionTimeoutJob = lifecycleScope.launch {
            delay(18_000)
            val ice = latestIceState
            val pc = peerConnectionState.value
            if (!callEndRequested && pc != PeerConnection.PeerConnectionState.CONNECTED &&
                ice != PeerConnection.IceConnectionState.CONNECTED &&
                ice != PeerConnection.IceConnectionState.COMPLETED
            ) {
                Timber.w("Call $callId still not connected after 18s (pc=$pc ice=$ice) — attempting ICE restart")
                runOnUiThread {
                    Toast.makeText(this@CallActivity, "لا يزال الاتصال قيد الإنشاء… نحاول إعادة الاتصال", Toast.LENGTH_SHORT).show()
                }
                if (isCaller && !callEndRequested) {
                    // Force an ICE restart as caller; callee will answer
                    createAndSendOffer(callId, iceRestart = true)
                }
                delay(12_000)
                val ice2 = latestIceState
                val pc2 = peerConnectionState.value
                if (!callEndRequested && pc2 != PeerConnection.PeerConnectionState.CONNECTED &&
                    ice2 != PeerConnection.IceConnectionState.CONNECTED &&
                    ice2 != PeerConnection.IceConnectionState.COMPLETED
                ) {
                    runOnUiThread {
                        Toast.makeText(this@CallActivity, "تعذر إنشاء الاتصال المباشر — تحقق من الشبكة أو حاول مكالمة صوتية", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /** Caller-led ICE restart after a sustained outage; ordinary transient
     * disconnects are allowed to recover automatically before renegotiation. */
    private fun scheduleIceRestart(callId: String, waitMs: Long) {
        if (!isCaller || callEndRequested || iceRestartAttempts >= 2 || iceRestartJob?.isActive == true) return
        iceRestartJob = lifecycleScope.launch {
            delay(waitMs)
            if (callEndRequested || latestIceState == PeerConnection.IceConnectionState.CONNECTED ||
                latestIceState == PeerConnection.IceConnectionState.COMPLETED
            ) return@launch
            if (latestIceState != PeerConnection.IceConnectionState.DISCONNECTED &&
                latestIceState != PeerConnection.IceConnectionState.FAILED
            ) return@launch

            iceRestartAttempts += 1
            Timber.w("Attempting ICE restart $iceRestartAttempts/2 for call $callId")
            createAndSendOffer(callId, iceRestart = true)
            delay(6_000)
            val currentIceState = latestIceState
            if (!callEndRequested && currentIceState != PeerConnection.IceConnectionState.CONNECTED &&
                currentIceState != PeerConnection.IceConnectionState.COMPLETED && iceRestartAttempts < 2
            ) {
                iceRestartJob = null
                scheduleIceRestart(callId, 500)
            }
        }
    }

    private fun simpleObserver(
        onCreateSuccess: (SessionDescription) -> Unit = {},
        onCreateFailure: (String) -> Unit = {},
        onSetSuccess: () -> Unit = {},
        onSetFailure: (String) -> Unit = {},
    ): SdpObserver = object : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) {
            sdp?.let(onCreateSuccess)
        }

        override fun onSetSuccess() = onSetSuccess()

        override fun onCreateFailure(error: String?) = onCreateFailure(error ?: "create failed")

        override fun onSetFailure(error: String?) = onSetFailure(error ?: "set failed")
    }

    private fun candidateToJson(candidate: IceCandidate): JSONObject = JSONObject().apply {
        put("candidate", candidate.sdp)
        put("sdpMid", candidate.sdpMid ?: "0")
        put("sdpMLineIndex", candidate.sdpMLineIndex)
    }

    // ============================================================
    // UI handlers
    // ============================================================

    private fun openInCallChat() {
        inCallChatVisibleState.value = true
        val peerId = intent.getStringExtra(EXTRA_CONTACT_ID).orEmpty()
        if (peerId.isBlank()) {
            inCallChatErrorState.value = "This call has no conversation participant."
            return
        }

        inCallChatConversationIdState.value?.let { conversationId ->
            callChatViewModel.start(conversationId, peerId)
            callChatViewModel.setChatVisible(true)
            return
        }
        if (inCallChatLoadingState.value) return

        inCallChatErrorState.value = null
        inCallChatLoadingState.value = true
        lifecycleScope.launch {
            when (val result = safeApiCall {
                apiClient.createConversation(CreateConversationRequest(otherUserId = peerId))
            }) {
                is Result.Success -> {
                    val response = result.data
                    val conversationId = response.body()?.id
                    if (response.isSuccessful && !conversationId.isNullOrBlank()) {
                        inCallChatConversationIdState.value = conversationId
                        callChatViewModel.start(conversationId, peerId)
                        callChatViewModel.setChatVisible(true)
                    } else {
                        inCallChatErrorState.value =
                            "Couldn't open chat (HTTP ${response.code()}). Try again."
                    }
                }
                is Result.Error -> {
                    inCallChatErrorState.value = result.message ?: "Couldn't connect to chat. Try again."
                }
                is Result.Loading -> Unit
            }
            inCallChatLoadingState.value = false
        }
    }

    private fun closeInCallChat() {
        inCallChatVisibleState.value = false
        callChatViewModel.setChatVisible(false)
    }

    private fun startCallService() {
        val id = callId ?: return
        val contactId = intent.getStringExtra(EXTRA_CONTACT_ID) ?: ""
        val contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Unknown"
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"
        val caller = isCaller

        val serviceIntent = Intent(this, CallService::class.java).apply {
            action = CallService.ACTION_START_CALL
            putExtra(CallService.EXTRA_CALL_ID, id)
            putExtra(CallService.EXTRA_CONTACT_ID, contactId)
            putExtra(CallService.EXTRA_CONTACT_NAME, contactName)
            putExtra(CallService.EXTRA_CALL_TYPE, callType)
            putExtra(CallService.EXTRA_IS_CALLER, caller)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }

    private fun getCallDataFromIntent(): ActiveCallData {
        return ActiveCallData(
            callId = callId ?: "",
            sessionId = intent.getStringExtra(EXTRA_SESSION_ID) ?: "",
            contactId = intent.getStringExtra(EXTRA_CONTACT_ID) ?: "",
            contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Unknown",
            callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM",
            callerAvatarModelKey = intent.getStringExtra(EXTRA_AVATAR_MODEL_KEY),
            callerAvatarPreviewKey = intent.getStringExtra(EXTRA_AVATAR_PREVIEW_KEY),
            startedAt = System.currentTimeMillis(),
        )
    }

    private fun handleToggleMic() {
        isMicOn = !isMicOn
        webrtcManager.toggleMic(!isMicOn)
        if (!isMicOn) callId?.let { signalingClient?.sendSpeakingLevel(it, 0f) }
    }

    private fun handleToggleSpeaker() {
        isSpeakerOn = !isSpeakerOn
        webrtcManager.toggleSpeaker(isSpeakerOn)
    }

    private fun handleToggleCamera() {
        isCameraOn = !isCameraOn
        webrtcManager.toggleCamera(isCameraOn) { message ->
            runOnUiThread {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleSwitchCamera() {
        webrtcManager.switchCamera { message ->
            runOnUiThread {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleEndCall() {
        if (callEndRequested) return
        callEndRequested = true
        val id = callId
        if (!id.isNullOrBlank()) {
            // Relay immediately to the peer; the foreground call service also
            // persists the end through REST so the server cannot leave this
            // pair stuck in CONNECTED if the socket disconnects first.
            signalingClient?.sendCallEnded(id)
            signalingClient?.leaveRoom(id)
            requestServerCallEnd(id)
        } else {
            startService(Intent(this, CallService::class.java).apply {
                action = CallService.ACTION_END_CALL
            })
        }
        signalingClient?.disconnect()
        finish()
    }

    override fun onDestroy() {
        com.holocall.app.service.CallActivityState.inCall = false
        callChatViewModel.setChatVisible(false)
        super.onDestroy()
        com.holocall.app.util.CallTonePlayer.stopAll()
        micLevelJob?.cancel()
        micLevelJob = null
        iceRestartJob?.cancel()
        iceRestartJob = null
        connectionTimeoutJob?.cancel()
        connectionTimeoutJob = null
        pendingRemoteIceCandidates.clear()
        remoteDescriptionReady = false
        stopMotionEngine()
        faceSink?.close()
        personSegmenter?.close()
        personSegmenter = null
        // A2: release the depth interpreter and its textures/bitmaps.
        depthJob?.cancel()
        depthJob = null
        depthEstimator?.close()
        depthEstimator = null
        livePersonDepthState.value = null
        deviceInfoJob?.cancel()
        statsJob?.cancel()
        faceSink = null
        // Only tear down media when the user really leaves (not on rotation —
        // configChanges handles orientation; this activity only dies on finish).
        if (isFinishing) {
            audioCaptureCoordinator.endCall()
            signalingClient?.disconnect()
            signalingClient = null
            webrtcManager.close()
        }
    }
}
