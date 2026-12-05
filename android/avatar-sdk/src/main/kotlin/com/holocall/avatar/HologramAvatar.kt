package com.holocall.avatar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/** Simplified hologram load state for Compose callers. */
enum class HologramLoadState { LOADING, READY, FALLBACK }

/**
 * Compose entry point for the hologram stage.
 *
 * Renders the avatar GLB (from a signed URL) as a glowing interactive
 * hologram. When the URL is null/unreachable the procedural humanoid is
 * shown instead — the stage is never blank.
 *
 * @param modelUrl   signed GLB url (peer's during calls, own in preview)
 * @param speaking   drives the mouth-glow band + faster scanlines
 * @param viewMode   camera framing preset (HALF_BODY / FULL_BODY / HEAD_ONLY)
 * @param backgroundStyle  palette index 0..2 (cycled by the Background button)
 * @param onSingleTap  called for taps on the stage (toggle call controls)
 * @param onLoadState  loading lifecycle updates
 */
@Composable
fun HologramAvatar(
    modelUrl: String?,
    /** When set, the stage shows this AI companion's human body instead of a GLB. */
    personaId: String? = null,
    /**
     * Bundled photogrammetry scan to render instead (APK asset path, e.g.
     * "models/man-in-t-shirt-lite.glb"). Takes precedence over [personaId].
     */
    scanAsset: String? = null,
    modifier: Modifier = Modifier,
    speaking: Boolean = false,
    speakingLevel: Float = 0f,
    presenceYaw: Float = 0f,
    presenceRoll: Float = 0f,
    presenceSmile: Float = 0f,
    /** Expressive full-body motion for the scanned 3D human (when non-null, overrides presenceYaw/Roll/Smile). */
    scanMotion: ScanMotion? = null,
    /** Peer's measured mouth opening (0..1) from on-device face tracking. */
    peerMouthOpen: Float = 0f,
    /**
     * Full motion frame from the peer (face + skeleton). When present it drives
     * the body joints as well as the head and mouth.
     */
    peerMotion: com.holocall.avatar.motion.MotionPacket? = null,
    viewMode: ViewMode = ViewMode.HALF_BODY,
    backgroundStyle: Int = 0,
    /** Real person: natural colours + contact shadow instead of a blue hologram. */
    photoreal: Boolean = true,
    livePerson: android.graphics.Bitmap? = null,
    livePersonAspect: Float = 0.5625f,
    /** A2 — real depth map (grayscale, bright = near) for the live person. */
    livePersonDepth: android.graphics.Bitmap? = null,
    autoRotate: Boolean = true,
    effectsEnabled: Boolean = true,
    onSingleTap: (() -> Unit)? = null,
    onLoadState: ((HologramLoadState) -> Unit)? = null,
    /** Called once when the GL stage cannot draw (with the driver reason). */
    onStageFailure: ((String) -> Unit)? = null,
) {
    val currentOnTap by rememberUpdatedState(onSingleTap)
    val currentOnStageFailure by rememberUpdatedState(onStageFailure)
    val stageView = remember { mutableStateOf<HologramAvatarView?>(null) }
    val currentOnState by rememberUpdatedState(onLoadState)

    // Surface a hard GL failure to the caller instead of a silent black stage.
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(700)
            val reason = stageView.value?.stageFailure
            if (!reason.isNullOrBlank()) {
                currentOnStageFailure?.invoke(reason)
                break
            }
        }
    }

    AndroidView(
        factory = { context ->
            HologramAvatarView(context).apply {
                stageView.value = this
                listener = object : HologramLoadListener {
                    override fun onLoading(modelUrl: String?) {
                        currentOnState?.invoke(HologramLoadState.LOADING)
                    }

                    override fun onReady(usedRealModel: Boolean) {
                        currentOnState?.invoke(HologramLoadState.READY)
                    }

                    override fun onFallback(reason: String) {
                        currentOnState?.invoke(HologramLoadState.FALLBACK)
                    }
                }
                setAutoRotate(autoRotate)
                setEffectsEnabled(effectsEnabled)
                setSpeaking(speaking)
                setSpeakingLevel(speakingLevel)
                if (scanMotion != null) {
                    setScanMotion(scanMotion)
                } else {
                    setPresence(presenceYaw, presenceRoll, presenceSmile)
                }
                setPeerMouthOpen(peerMouthOpen)
                setPeerMotion(peerMotion)
                setViewMode(viewMode)
                setBackgroundStyle(backgroundStyle)
                setPhotorealPerson(photoreal)
                when {
                    scanAsset != null -> setScanAsset(scanAsset)
                    personaId != null -> setPersona(personaId)
                    else -> setModelUrl(modelUrl)
                }
            }
        },
        onRelease = { it.dispose() },
        update = { view ->
            view.onSingleTap = { currentOnTap?.invoke() }
            view.setAutoRotate(autoRotate)
            view.setEffectsEnabled(effectsEnabled)
            view.setSpeaking(speaking)
            view.setSpeakingLevel(speakingLevel)
            if (scanMotion != null) {
                view.setScanMotion(scanMotion)
            } else {
                view.setPresence(presenceYaw, presenceRoll, presenceSmile)
            }
            view.setPeerMouthOpen(peerMouthOpen)
            view.setPeerMotion(peerMotion)
            view.setViewMode(viewMode)
            view.setBackgroundStyle(backgroundStyle)
            view.setPhotorealPerson(photoreal)
            view.setLivePerson(livePerson, livePersonAspect)
            view.setLivePersonDepth(livePersonDepth)
            if (scanAsset != null) {
                view.setScanAsset(scanAsset)
            } else if (personaId != null) {
                view.setPersona(personaId)
            } else if (view.currentUrl != modelUrl) {
                view.setModelUrl(modelUrl)
            }
        },
        modifier = modifier,
    )
}
