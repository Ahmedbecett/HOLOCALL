package com.holocall.app.webrtc

import android.content.Context
import android.media.AudioDeviceInfo
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import org.webrtc.*
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * WebRTC Manager - Handles WebRTC peer connection, audio/video tracks,
 * and signaling for HOLOCALL calls.
 *
 * This manager is responsible for:
 * - Creating and managing PeerConnection
 * - Handling ICE candidates
 * - Managing local and remote audio/video tracks
 * - Processing SDP offers/answers
 * - Integrating with Unity for 3D avatar rendering
 */
@Singleton
class WebRtcManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var localAudioTrack: AudioTrack? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteAudioTrack: AudioTrack? = null
    private var remoteVideoTrack: VideoTrack? = null

    private var audioSource: AudioSource? = null
    private var videoSource: VideoSource? = null
    private var cameraEnumerator: CameraEnumerator? = null
    private var videoCapturer: VideoCapturer? = null
    private var isCapturingVideo = false
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var eglBase: EglBase? = null
    /**
     * Consumers of the local camera frames. There are two now — facial presence
     * and the motion engine — so a single slot (the old design) would silently
     * unhook the first one.
     */
    private val localFrameSinks = java.util.concurrent.CopyOnWriteArrayList<VideoSink>()

    private var isMuted = false
    private var isCameraEnabled = true
    private var isSpeakerOn = true
    private var previousAudioMode: Int? = null
    private var previousSpeakerphoneOn: Boolean? = null
    private var previousCommunicationDevice: AudioDeviceInfo? = null
    private var previousCommunicationDeviceCaptured = false

    interface Listener {
        fun onIceCandidate(candidate: IceCandidate)
        fun onTrackAdded(track: MediaStreamTrack)
        fun onConnectionStateChange(state: PeerConnection.PeerConnectionState)
        fun onIceConnectionStateChange(state: PeerConnection.IceConnectionState) {}
        fun onCallEnded()
    }

    private var listener: Listener? = null

    companion object {
        @Volatile
        private var globallyInitialized = false
    }

    fun initialize(listener: Listener) {
        this.listener = listener

        // PeerConnectionFactory.initialize must run exactly once per process.
        if (!globallyInitialized) {
            val options = PeerConnectionFactory.InitializationOptions.builder(context)
                .setEnableInternalTracer(true)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(options)
            globallyInitialized = true
        }

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options())
            .createPeerConnectionFactory()

        Timber.d("WebRTC initialized")
    }

    fun createPeerConnection(iceServers: List<PeerConnection.IceServer>, config: PeerConnection.RTCConfiguration) {
        peerConnection = peerConnectionFactory?.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(signalingState: PeerConnection.SignalingState?) {}

            // The active-call UI and duration timer are driven by this state.
            // Without forwarding it, WebRTC can connect successfully while the
            // screen remains stuck at "Connecting · 00:00" forever.
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                newState?.let { listener?.onConnectionStateChange(it) }
            }

            override fun onIceConnectionChange(iceConnectionState: PeerConnection.IceConnectionState?) {
                iceConnectionState?.let { listener?.onIceConnectionStateChange(it) }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}

            override fun onIceGatheringChange(iceGatheringState: PeerConnection.IceGatheringState?) {}

            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate?.let { listener?.onIceCandidate(it) }
            }

            override fun onIceCandidatesRemoved(iceCandidates: Array<out IceCandidate>?) {}

            override fun onAddStream(mediaStream: MediaStream?) {
                Timber.d("Remote stream added")
            }

            override fun onRemoveStream(mediaStream: MediaStream?) {}

            override fun onDataChannel(dataChannel: DataChannel?) {}

            override fun onRenegotiationNeeded() {}

            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track() ?: return
                Timber.d("Track added: ${track.kind()}")
                listener?.onTrackAdded(track)

                when (track.kind()) {
                    "audio" -> {
                        remoteAudioTrack = track as AudioTrack
                        remoteAudioTrack?.setEnabled(true)
                    }
                    "video" -> {
                        remoteVideoTrack = track as VideoTrack
                    }
                }
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                transceiver?.receiver?.track()?.let { listener?.onTrackAdded(it) }
            }
        })

        Timber.d("PeerConnection created")
    }

    fun createLocalTracks(enableVideo: Boolean = true) {
        val factory = peerConnectionFactory ?: return

        // Audio is required for every call.
        audioSource = factory.createAudioSource(MediaConstraints())
        localAudioTrack = factory.createAudioTrack("audio0", audioSource)
        localAudioTrack?.setEnabled(!isMuted)
        localAudioTrack?.let { track -> peerConnection?.addTrack(track, listOf("holocall-call")) }

        // Voice calls must not request or open the camera.
        localVideoTrack = null
        if (!enableVideo) return

        // Video (front camera when available).
        // Camera1Enumerator delivers CPU I420 frames (Camera2 delivers GPU
        // textures) — that lets FaceTrackingSink read the very same frames
        // the call sends, with zero extra camera opens (Phase B2).
        val enumerator = Camera1Enumerator(false)
        cameraEnumerator = enumerator
        val cameraName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()

        if (cameraName != null) {
            var capturer: VideoCapturer? = null
            try {
                val egl = eglBase ?: EglBase.create().also { eglBase = it }
                val helper = SurfaceTextureHelper.create("CaptureThread", egl.eglBaseContext)
                surfaceTextureHelper = helper

                val activeCapturer = enumerator.createCapturer(cameraName, null)
                    ?: throw IllegalStateException("No camera capturer available for $cameraName")
                capturer = activeCapturer
                videoCapturer = activeCapturer

                videoSource = factory.createVideoSource(activeCapturer.isScreencast)
                activeCapturer.initialize(helper, context, videoSource?.capturerObserver)
                activeCapturer.startCapture(640, 480, 15)
                isCapturingVideo = true

                localVideoTrack = factory.createVideoTrack("video0", videoSource)
                localVideoTrack?.setEnabled(isCameraEnabled)
                localVideoTrack?.let { track -> peerConnection?.addTrack(track, listOf("holocall-call")) }
                localFrameSinks.forEach { sink -> runCatching { localVideoTrack?.addSink(sink) } }
            } catch (t: Throwable) {
                runCatching { capturer?.stopCapture() }
                runCatching { capturer?.dispose() }
                videoCapturer = null
                isCapturingVideo = false
                Timber.e(t, "Failed to start camera capture — continuing audio-only")
                // The call continues with audio only; the 3D avatar still renders.
            }
        }
    }

    /**
     * Receive the local camera frames the call is already sending (Phase B2
     * facial presence). Frames are CPU I420 because we use Camera1Enumerator.
     */
    fun addLocalFrameSink(sink: VideoSink) {
        if (!localFrameSinks.contains(sink)) localFrameSinks.add(sink)
        runCatching { localVideoTrack?.addSink(sink) }
    }

    /** Detaches one consumer without disturbing the others. */
    fun removeLocalFrameSink(sink: VideoSink) {
        localFrameSinks.remove(sink)
        runCatching { localVideoTrack?.removeSink(sink) }
    }

    /** The peer's video track once negotiated (null until the call connects). */
    fun remoteVideoTrack(): VideoTrack? = remoteVideoTrack

    /** The LOCAL camera track (self-view for the Standard Video mode). */
    fun localVideoTrack(): VideoTrack? = localVideoTrack

    /** Shared EGL context for any extra renderers (e.g. the video PIP). */
    fun eglContext(): EglBase.Context? = eglBase?.eglBaseContext

    fun createOffer(constraints: MediaConstraints, callback: SdpObserver) {
        peerConnection?.createOffer(callback, constraints)
    }

    fun createAnswer(constraints: MediaConstraints, callback: SdpObserver) {
        peerConnection?.createAnswer(callback, constraints)
    }

    fun setLocalDescription(sdp: SessionDescription, callback: SdpObserver) {
        peerConnection?.setLocalDescription(callback, sdp)
    }

    fun setRemoteDescription(sdp: SessionDescription, callback: SdpObserver) {
        peerConnection?.setRemoteDescription(callback, sdp)
    }

    fun addIceCandidate(candidate: IceCandidate) {
        peerConnection?.addIceCandidate(candidate)
    }

    fun toggleMic(muted: Boolean) {
        isMuted = muted
        localAudioTrack?.setEnabled(!muted)
        Timber.d("Mic ${if (muted) "muted" else "unmuted"}")
    }

    fun toggleCamera(enabled: Boolean, onError: (String) -> Unit = {}) {
        isCameraEnabled = enabled
        localVideoTrack?.setEnabled(enabled)
        val capturer = videoCapturer
        if (capturer == null) {
            if (enabled) onError("Camera is not available for this call")
            return
        }
        if (enabled == isCapturingVideo) return

        try {
            if (enabled) {
                capturer.startCapture(640, 480, 15)
                isCapturingVideo = true
            } else {
                capturer.stopCapture()
                isCapturingVideo = false
            }
            Timber.d("Camera ${if (enabled) "enabled" else "disabled"}")
        } catch (t: Throwable) {
            if (enabled) {
                isCameraEnabled = false
                localVideoTrack?.setEnabled(false)
            }
            Timber.e(t, "Failed to ${if (enabled) "start" else "stop"} camera capture")
            onError("Could not ${if (enabled) "start" else "stop"} camera capture")
        }
    }

    fun switchCamera(onError: (String) -> Unit = {}) {
        val capturer = videoCapturer as? CameraVideoCapturer
        if (capturer == null) {
            onError("Camera switching is not available on this device")
            return
        }
        if (!isCapturingVideo) {
            onError("Turn on your camera before switching")
            return
        }

        try {
            capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                    Timber.d("Switched to ${if (isFrontCamera) "front" else "back"} camera")
                }

                override fun onCameraSwitchError(errorDescription: String) {
                    Timber.w("Camera switch failed: $errorDescription")
                    onError(errorDescription.ifBlank { "Could not switch cameras" })
                }
            })
        } catch (t: Throwable) {
            Timber.w(t, "Camera switch failed")
            onError(t.message?.takeIf { it.isNotBlank() } ?: "Could not switch cameras")
        }
    }

    fun toggleSpeaker(speakerOn: Boolean) {
        isSpeakerOn = speakerOn
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        if (previousAudioMode == null) previousAudioMode = audioManager.mode
        if (previousSpeakerphoneOn == null) previousSpeakerphoneOn = audioManager.isSpeakerphoneOn
        audioManager.mode = android.media.AudioManager.MODE_IN_COMMUNICATION

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val routed = runCatching {
                if (!previousCommunicationDeviceCaptured) {
                    previousCommunicationDevice = audioManager.communicationDevice
                    previousCommunicationDeviceCaptured = true
                }
                val preferredTypes = if (speakerOn) {
                    listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                } else {
                    listOf(
                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                        AudioDeviceInfo.TYPE_BLE_HEADSET,
                        AudioDeviceInfo.TYPE_WIRED_HEADSET,
                        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
                    )
                }
                val target = audioManager.availableCommunicationDevices.firstOrNull { it.type in preferredTypes }
                target != null && audioManager.setCommunicationDevice(target)
            }.onFailure { Timber.w(it, "Could not select the requested call audio route") }
                .getOrDefault(false)
            if (!routed) {
                @Suppress("DEPRECATION")
                runCatching { audioManager.isSpeakerphoneOn = speakerOn }
            }
        } else {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = speakerOn
        }
        Timber.d("Speaker ${if (speakerOn) "ON" else "OFF"}")
    }

    /**
     * REAL connection quality from WebRTC's own stats: current round-trip
     * time (seconds) and whether the selected candidate pair goes through
     * a TURN relay. Any missing/absent field → null (the UI shows N/A —
     * no fabricated numbers).
     */
    fun sampleConnectionStats(onResult: (rttMs: Int?, isRelay: Boolean?) -> Unit) {
        val pc = peerConnection ?: run { onResult(null, null); return }
        try {
            pc.getStats { report ->
                val stats = report.statsMap.values
                val localCandidateTypes = stats
                    .filter { it.type == "local-candidate" }
                    .mapNotNull { candidate ->
                        (candidate.id to (candidate.members["candidateType"] as? String))
                            .takeIf { (id, type) -> id.isNotBlank() && type != null }
                    }
                    .toMap()
                val selectedPair = stats.firstOrNull { pair ->
                    pair.type == "candidate-pair" &&
                        (pair.members["selected"] == true || pair.members["nominated"] == true)
                }
                val rttMs = (selectedPair?.members?.get("currentRoundTripTime") as? Number)
                    ?.let { (it.toDouble() * 1000).toInt() }
                val localCandidateId = selectedPair?.members?.get("localCandidateId") as? String
                val isRelay = localCandidateId?.let { id ->
                    localCandidateTypes[id]?.equals("relay", ignoreCase = true)
                }
                onResult(rttMs, isRelay)
            }
        } catch (t: Throwable) {
            Timber.w(t, "getStats failed")
            onResult(null, null)
        }
    }

    /**
     * Sample the already-running WebRTC capture graph for the local microphone
     * level. This deliberately avoids opening a second AudioRecord against the
     * same microphone, which can cause Android to mute one of the two clients.
     */
    fun sampleLocalAudioLevel(onResult: (Float) -> Unit) {
        if (isMuted) {
            onResult(0f)
            return
        }
        val pc = peerConnection ?: run { onResult(0f); return }
        try {
            pc.getStats { report ->
                val localAudioLevel = report.statsMap.values
                    .asSequence()
                    .filter { stats -> stats.type in setOf("media-source", "track", "outbound-rtp") }
                    .filter { stats ->
                        stats.members["kind"] == "audio" || stats.members["mediaType"] == "audio" ||
                            stats.type == "media-source"
                    }
                    .mapNotNull { stats -> stats.members["audioLevel"] as? Number }
                    .map { it.toFloat() }
                    .firstOrNull { it.isFinite() }
                    ?.coerceIn(0f, 1f)
                    ?: 0f
                onResult(localAudioLevel)
            }
        } catch (error: Throwable) {
            Timber.v(error, "WebRTC local audio level is not available")
            onResult(0f)
        }
    }

    fun close() {
        try {
            if (isCapturingVideo) videoCapturer?.stopCapture()
        } catch (t: Throwable) {
            Timber.w(t, "stopCapture failed")
        }
        isCapturingVideo = false
        videoCapturer?.dispose()
        videoCapturer = null
        surfaceTextureHelper?.dispose()
        surfaceTextureHelper = null

        localAudioTrack?.dispose()
        localAudioTrack = null
        localVideoTrack?.dispose()
        localVideoTrack = null
        remoteAudioTrack?.dispose()
        remoteAudioTrack = null
        remoteVideoTrack?.dispose()
        remoteVideoTrack = null
        audioSource?.dispose()
        audioSource = null
        videoSource?.dispose()
        videoSource = null
        peerConnection?.close()
        peerConnection = null
        peerConnectionFactory?.dispose()
        peerConnectionFactory = null
        eglBase?.release()
        eglBase = null
        localFrameSinks.forEach { sink -> runCatching { localVideoTrack?.removeSink(sink) } }
        localFrameSinks.clear()
        cameraEnumerator = null
        listener = null
        isMuted = false
        isCameraEnabled = true
        if (previousAudioMode != null || previousSpeakerphoneOn != null || previousCommunicationDeviceCaptured) {
            runCatching {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                val restoredCommunicationRoute =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && previousCommunicationDeviceCaptured) {
                        val previousDevice = previousCommunicationDevice
                        if (previousDevice != null) audioManager.setCommunicationDevice(previousDevice)
                        else {
                            audioManager.clearCommunicationDevice()
                            true
                        }
                    } else false
                if (!restoredCommunicationRoute) {
                    @Suppress("DEPRECATION")
                    previousSpeakerphoneOn?.let { audioManager.isSpeakerphoneOn = it }
                }
                audioManager.mode = previousAudioMode ?: android.media.AudioManager.MODE_NORMAL
            }.onFailure { Timber.w(it, "Could not restore audio routing") }
        }
        previousAudioMode = null
        previousSpeakerphoneOn = null
        previousCommunicationDevice = null
        previousCommunicationDeviceCaptured = false
        isSpeakerOn = true

        Timber.d("WebRTC closed")
    }
}
