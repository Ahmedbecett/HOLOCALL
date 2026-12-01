@file:OptIn(com.google.accompanist.permissions.ExperimentalPermissionsApi::class)

package com.holocall.app.presentation.call

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.google.ar.core.ArCoreApk
import com.holocall.app.ar.ArHologramView
import com.holocall.app.BuildConfig
import com.holocall.app.presence.DeviceInfoCollector
import com.holocall.app.service.CallService
import com.holocall.app.signaling.SignalingClient
import com.holocall.app.webrtc.FaceTrackingSink
import com.holocall.app.webrtc.MicLevelMeter
import com.holocall.app.webrtc.LivePersonSegmenter
import com.holocall.app.webrtc.WebRtcManager
import com.holocall.calls.data.ActiveCallData
import com.holocall.calls.presentation.ActiveCallScreen
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.design.theme.HolocallTheme
import com.holocall.network.data.local.CallPreferences
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import org.webrtc.SdpObserver
import timber.log.Timber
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

    private var signalingClient: SignalingClient? = null
    private var isMicOn = true
    private var isSpeakerOn = true
    private var isCameraOn = true
    private var offerSent = false
    private var callEstablished = false

    private val callId: String? get() = intent.getStringExtra(EXTRA_CALL_ID)
    private val isCaller: Boolean get() = intent.getBooleanExtra(EXTRA_IS_CALLER, false)

    // Tracks media toggle state for the UI (WebRTC tracks updated directly).
    private val callEndedSignal = mutableStateOf(false)

    // Live lip-sync (Phase B1): local mic level -> peer over signaling;
    // the peer's level drives the hologram's mouth in real time.
    private val peerSpeakingLevel = mutableStateOf(0f)
    private var micMeter: MicLevelMeter? = null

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
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Holographic Presence: consent store + honest ARCore support check.
        callPreferences = CallPreferences(this)
        checkArSupport()

        // The hologram stage is a full-screen GLSurfaceView: its surface is
        // composited BELOW the window, so the window background must be
        // transparent or it would paint over the GL scene.
        window.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),
        )

        // Start call service (foreground notification + process priority)
        startCallService()

        setContent {
            HolocallTheme {
                // Permissions are requested from composition (Composable API).
                val cameraPermissionState = rememberPermissionState(Manifest.permission.CAMERA)
                val microphonePermissionState = rememberPermissionState(Manifest.permission.RECORD_AUDIO)

                LaunchedEffect(Unit) {
                    if (!cameraPermissionState.status.isGranted) {
                        cameraPermissionState.launchPermissionRequest()
                    }
                    if (!microphonePermissionState.status.isGranted) {
                        microphonePermissionState.launchPermissionRequest()
                    }
                }

                LaunchedEffect(callEndedSignal.value) {
                    if (callEndedSignal.value) finish()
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
                    LaunchedEffect(callEstablished) {
                        if (callData.localVideoTrack == null) {
                            webrtcManager.localVideoTrack()?.let {
                                callData = callData.copy(localVideoTrack = it)
                            }
                        }
                    }

                    ActiveCallScreen(
                        callData = callData,
                        peerSpeakingLevel = peerSpeakingLevel.value,
                        remoteVideoTrack = remoteVideoTrackState.value,
                        eglContext = webrtcManager.eglContext(),
                        presenceYaw = peerPresenceYaw.value,
                        presenceRoll = peerPresenceRoll.value,
                        presenceSmile = peerPresenceSmile.value,
                        livePerson = livePersonState.value,
                        livePersonAspect = livePersonAspectState.value,
                        peerDeviceDescribe = DeviceInfoCollector.describe(peerDeviceState.value),
                        peerBattery = DeviceInfoCollector.batteryPercent(peerDeviceState.value),
                        peerCharging = DeviceInfoCollector.isCharging(peerDeviceState.value),
                        netRttMs = netRttState.value,
                        netRelay = netRelayState.value,
                        arStatus = arStatusState.value,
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
                                        onStatus = { st -> arStatusState.value = st }
                                        setLivePerson(livePersonState.value)
                                    }
                                },
                                update = { view -> view.setLivePerson(livePersonState.value) },
                            )
                        } } else null,
                        onToggleMic = { handleToggleMic() },
                        onToggleSpeaker = { handleToggleSpeaker() },
                        onToggleCamera = { handleToggleCamera() },
                        onSwitchCamera = { /* TODO: Switch front/back camera */ },
                        onEndCall = { handleEndCall() },
                        onChangeAngle = { /* handled inside the hologram stage */ },
                        onChangeBackground = { /* handled inside the hologram stage */ },
                        onOpenChat = { /* TODO: Open chat overlay */ },
                    )
                }
            }
        }

        // Bring up WebRTC + signaling after the composition is set.
        lifecycleScope.launch { setupCall() }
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

    private suspend fun setupCall() {
        val id = callId ?: run {
            Timber.w("CallActivity started without callId")
            finish()
            return
        }

        val accessToken = tokenManager.getAccessToken() ?: run {
            Timber.w("No access token — cannot join signaling room")
            finish()
            return
        }

        // 1) WebRTC engine (process-wide init is handled inside the manager)

        // Holographic Presence (Phase C): segment the REMOTE speaker's video
        // into a live cut-out for the hologram stage — hologram/AR modes only
        // (Standard mode keeps the raw P2P video, zero extra cost).
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"
        if (callType != "STANDARD") {
            personSegmenter = LivePersonSegmenter(this@CallActivity) { cutout, aspect ->
                runOnUiThread {
                    livePersonState.value = cutout
                    livePersonAspectState.value = aspect
                }
            }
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
                if (state == PeerConnection.PeerConnectionState.CONNECTED) {
                    callEstablished = true
                }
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
        webrtcManager.createLocalTracks()

        // 2) Signaling
        val client = SignalingClient(BuildConfig.WS_SIGNALING_URL, accessToken)
        signalingClient = client
        client.connect(object : SignalingClient.Listener {
            override fun onPeerReady(from: String) {
                Timber.d("Peer ready: $from (isCaller=$isCaller)")
                // Messenger-style ringback while the callee is picking up.
                if (isCaller) com.holocall.app.util.CallTonePlayer.playOutgoingRingback(this@CallActivity)
                // The CALLER initiates the SDP negotiation once both sides sit in the room.
                if (isCaller && !offerSent) {
                    offerSent = true
                    createAndSendOffer(id)
                }
            }

            override fun onOffer(type: String, sdp: String, from: String) {
                // Callee path: set the remote offer, then answer.
                val remoteSdp = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp)
                webrtcManager.setRemoteDescription(remoteSdp, simpleObserver(
                    onSetSuccess = { createAndSendAnswer(id) },
                    onSetFailure = { Timber.w("setRemoteDescription failed: $it") },
                ))
            }

            override fun onAnswer(type: String, sdp: String, from: String) {
                com.holocall.app.util.CallTonePlayer.stopAll()
                // Caller path: apply the callee's answer.
                val remoteSdp = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp)
                webrtcManager.setRemoteDescription(remoteSdp, simpleObserver(
                    onSetSuccess = { Timber.d("Remote answer applied — call establishing") },
                    onSetFailure = { Timber.w("setRemoteDescription(answer) failed: $it") },
                ))
            }

            override fun onIceCandidate(candidate: JSONObject, from: String) {
                val ice = IceCandidate(
                    candidate.optString("sdpMid", "0"),
                    candidate.optInt("sdpMLineIndex", 0),
                    candidate.optString("candidate"),
                )
                webrtcManager.addIceCandidate(ice)
            }

            override fun onCallEnded(from: String) {
                runOnUiThread { callEndedSignal.value = true }
            }

            override fun onSpeakingLevel(level: Float) {
                runOnUiThread { peerSpeakingLevel.value = level }
            }

            override fun onPresence(yaw: Float, roll: Float, smile: Float) {
                runOnUiThread {
                    peerPresenceYaw.value = yaw
                    peerPresenceRoll.value = roll
                    peerPresenceSmile.value = smile
                }
            }

            override fun onDeviceInfo(device: JSONObject) {
                runOnUiThread { peerDeviceState.value = device }
            }

            override fun onAuthError(message: String) {
                Timber.w("Signaling auth error: $message")
                runOnUiThread { callEndedSignal.value = true }
            }

            override fun onDisconnected(reason: String) {
                Timber.w("Signaling disconnected: $reason")
            }
        })

        // Live lip-sync (Phase B1): stream local mic amplitude to the peer;
        // the peer's amplitude arrives via onSpeakingLevel -> hologram mouth.
        micMeter = MicLevelMeter(this@CallActivity) { level -> client.sendSpeakingLevel(id, level) }
        micMeter?.start()

        // Facial presence (Phase B2): the local face (from the very frames
        // the call sends) drives the peer's hologram head + smile.
        faceSink = FaceTrackingSink { yaw, roll, smile -> client.sendPresence(id, yaw, roll, smile) }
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
    }

    private fun createAndSendOffer(id: String) {
        webrtcManager.createOffer(MediaConstraints(), simpleObserver(
            onCreateSuccess = { sdp ->
                webrtcManager.setLocalDescription(sdp, simpleObserver())
                signalingClient?.sendOffer(id, sdp.type.canonicalForm(), sdp.description)
                Timber.d("Offer sent")
            },
            onCreateFailure = { Timber.w("createOffer failed: $it") },
        ))
    }

    private fun createAndSendAnswer(id: String) {
        webrtcManager.createAnswer(MediaConstraints(), simpleObserver(
            onCreateSuccess = { sdp ->
                webrtcManager.setLocalDescription(sdp, simpleObserver())
                signalingClient?.sendAnswer(id, sdp.type.canonicalForm(), sdp.description)
                Timber.d("Answer sent")
            },
            onCreateFailure = { Timber.w("createAnswer failed: $it") },
        ))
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

    private fun startCallService() {
        val id = callId ?: return
        val contactId = intent.getStringExtra(EXTRA_CONTACT_ID) ?: ""
        val contactName = intent.getStringExtra(EXTRA_CONTACT_NAME) ?: "Unknown"
        val callType = intent.getStringExtra(EXTRA_CALL_TYPE) ?: "HOLOGRAM"

        val serviceIntent = Intent(this, CallService::class.java).apply {
            action = CallService.ACTION_START_CALL
            putExtra(CallService.EXTRA_CALL_ID, id)
            putExtra(CallService.EXTRA_CONTACT_ID, contactId)
            putExtra(CallService.EXTRA_CONTACT_NAME, contactName)
            putExtra(CallService.EXTRA_CALL_TYPE, callType)
        }

        startForegroundService(serviceIntent)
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
    }

    private fun handleToggleSpeaker() {
        isSpeakerOn = !isSpeakerOn
        webrtcManager.toggleSpeaker(isSpeakerOn)
    }

    private fun handleToggleCamera() {
        isCameraOn = !isCameraOn
        webrtcManager.toggleCamera(isCameraOn)
    }

    private fun handleEndCall() {
        val id = callId
        if (id != null) {
            signalingClient?.sendCallEnded(id)
            signalingClient?.leaveRoom(id)
        }
        signalingClient?.disconnect()

        val serviceIntent = Intent(this, CallService::class.java).apply {
            action = CallService.ACTION_END_CALL
        }
        startService(serviceIntent)

        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        com.holocall.app.util.CallTonePlayer.stopAll()
        micMeter?.stop()
        micMeter = null
        faceSink?.close()
        personSegmenter?.close()
        personSegmenter = null
        deviceInfoJob?.cancel()
        statsJob?.cancel()
        faceSink = null
        // Only tear down media when the user really leaves (not on rotation —
        // configChanges handles orientation; this activity only dies on finish).
        if (isFinishing) {
            signalingClient?.disconnect()
            signalingClient = null
            webrtcManager.close()
        }
    }
}
