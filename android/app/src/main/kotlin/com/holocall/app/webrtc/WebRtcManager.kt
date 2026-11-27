package com.holocall.app.webrtc

import android.content.Context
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
    private val context: Context,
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

    private var isMuted = false
    private var isCameraEnabled = true
    private var isSpeakerOn = true

    interface Listener {
        fun onIceCandidate(candidate: IceCandidate)
        fun onTrackAdded(track: MediaStreamTrack)
        fun onConnectionStateChange(state: PeerConnection.PeerConnectionState)
        fun onCallEnded()
    }

    private var listener: Listener? = null

    fun initialize(listener: Listener) {
        this.listener = listener

        val options = PeerConnectionFactory.InitializationOptions.builder(context)
            .setEnableInternalTracer(true)
            .createInitializationOptions()

        PeerConnectionFactory.initialize(options)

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

    fun createLocalTracks() {
        val factory = peerConnectionFactory ?: return

        // Audio
        audioSource = factory.createAudioSource(MediaConstraints())
        localAudioTrack = factory.createAudioTrack("audio0", audioSource)
        localAudioTrack?.setEnabled(!isMuted)

        // Video
        cameraEnumerator = Camera2Enumerator(context)
        val cameraName = cameraEnumerator?.deviceNames?.firstOrNull {
            cameraEnumerator.isFrontFacing(it)
        }

        if (cameraName != null) {
            val surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", factory.createVideoCapturer(cameraName).eglContext)
            val videoCapturer = cameraEnumerator!!.createCapturer(cameraName, null)
            videoSource = factory.createVideoSource(videoCapturer.isScreencast)
            videoCapturer.initialize(surfaceTextureHelper, context, videoSource?.capturerObserver)
            videoCapturer.startCapture(1280, 720, 30)
            localVideoTrack = factory.createVideoTrack("video0", videoSource)
            localVideoTrack?.setEnabled(isCameraEnabled)
        }
    }

    fun createOffer(constraints: MediaConstraints, callback: PeerConnection.SdpObserver) {
        peerConnection?.createOffer(callback, constraints)
    }

    fun createAnswer(constraints: MediaConstraints, callback: PeerConnection.SdpObserver) {
        peerConnection?.createAnswer(callback, constraints)
    }

    fun setLocalDescription(sdp: SessionDescription, callback: PeerConnection.SdpObserver) {
        peerConnection?.setLocalDescription(callback, sdp)
    }

    fun setRemoteDescription(sdp: SessionDescription, callback: PeerConnection.SdpObserver) {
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

    fun toggleCamera(enabled: Boolean) {
        isCameraEnabled = enabled
        localVideoTrack?.setEnabled(enabled)
        Timber.d("Camera ${if (enabled) "enabled" else "disabled"}")
    }

    fun toggleSpeaker(speakerOn: Boolean) {
        isSpeakerOn = speakerOn
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        audioManager.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = speakerOn
        Timber.d("Speaker ${if (speakerOn) "ON" else "OFF"}")
    }

    fun close() {
        localAudioTrack?.dispose()
        localVideoTrack?.dispose()
        remoteAudioTrack?.dispose()
        remoteVideoTrack?.dispose()
        peerConnection?.close()
        peerConnection?.dispose()
        peerConnectionFactory?.dispose()

        Timber.d("WebRTC closed")
    }
}
