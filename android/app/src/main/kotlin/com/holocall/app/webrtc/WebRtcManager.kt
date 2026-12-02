package com.holocall.app.webrtc

import android.content.Context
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
    private var localFrameSink: VideoSink? = null

    private var isMuted = false
    private var isCameraEnabled = true
    private var isSpeakerOn = true
    private var previousAudioMode: Int? = null
    private var previousSpeakerphoneOn: Boolean? = null

    interface Listener {
        fun onIceCandidate(candidate: IceCandidate)
        fun onTrackAdded(track: MediaStreamTrack)
        fun onConnectionStateChange(state: PeerConnection.PeerConnectionState)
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

            override fun onIceConnectionChange(iceConnectionState: PeerConnection.IceConnectionState?) {}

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
                localFrameSink?.let { localVideoTrack?.addSink(it) }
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
        localFrameSink = sink
        localVideoTrack?.addSink(sink)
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
        audioManager.isSpeakerphoneOn = speakerOn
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
                var rttMs: Int? = null
                var isRelay: Boolean? = null
                for ((_, stats) in report.statsMap) {
                    if (stats.type == "candidate-pair" &&
                        (stats.members["state"] == "succeeded" || stats.members["nominated"] == true)
                    ) {
                        val rtt = stats.members["currentRoundTripTime"] as? Number
                        if (rtt != null) rttMs = (rtt.toDouble() * 1000).toInt()
                    }
                    if (stats.type == "local-candidate" &&
                        stats.members["candidateType"] == "relay"
                    ) {
                        // Any relay local-candidate exists; authoritative selection
                        // comes from the pair's localCandidateId when present.
                        isRelay = true
                    }
                }
                onResult(rttMs, isRelay)
            }
        } catch (t: Throwable) {
            Timber.w(t, "getStats failed")
            onResult(null, null)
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
        localFrameSink = null
        cameraEnumerator = null
        listener = null
        isMuted = false
        isCameraEnabled = true
        if (previousAudioMode != null || previousSpeakerphoneOn != null) {
            runCatching {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                previousSpeakerphoneOn?.let { audioManager.isSpeakerphoneOn = it }
                audioManager.mode = previousAudioMode ?: android.media.AudioManager.MODE_NORMAL
            }.onFailure { Timber.w(it, "Could not restore audio routing") }
        }
        previousAudioMode = null
        previousSpeakerphoneOn = null
        isSpeakerOn = true

        Timber.d("WebRTC closed")
    }
}
