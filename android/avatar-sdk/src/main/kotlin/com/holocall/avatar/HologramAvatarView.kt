package com.holocall.avatar

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.opengl.GLSurfaceView
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import timber.log.Timber
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val FRAME_INTERVAL_MS = 34L // ~29fps cap for the animated hologram stage.

/** Loading lifecycle reported back to the UI. */
interface HologramLoadListener {
    fun onLoading(modelUrl: String?) {}
    fun onReady(usedRealModel: Boolean) {}
    fun onFallback(reason: String) {}

    /** The GL stage could not draw at all (shader rejected / no GL context). */
    fun onStageFailure(reason: String) {}
}

/**
 * Interactive hologram stage: a [GLSurfaceView] rendering the remote (or own)
 * avatar as a glowing hologram — projection base, light cone, rising
 * particles, scanline-shaded mesh.
 *
 * Gestures:
 *  - horizontal drag -> orbit yaw, vertical drag -> pitch
 *  - pinch -> zoom
 *  - single tap -> forwarded through [onSingleTap] (used to toggle call UI)
 *
 * Guarantees:
 *  - `setModelUrl(null)` or a failed download falls back to the procedural
 *    humanoid — the hologram NEVER shows a broken/blank experience.
 *  - Model fetches run on a daemon thread and are cancelled on re-set.
 */
class HologramAvatarView(context: Context) : GLSurfaceView(context) {

    private val renderer = HologramRenderer()
    private val frameHandler = Handler(Looper.getMainLooper())
    private var frameTickerRunning = false
    private val frameTicker = object : Runnable {
        override fun run() {
            if (!frameTickerRunning || !isAttachedToWindow || windowVisibility != View.VISIBLE) return
            requestRender()
            frameHandler.postDelayed(this, FRAME_INTERVAL_MS)
        }
    }

    /** Currently loaded URL (used by the Compose wrapper to avoid re-fetches). */
    var currentUrl: String? = null
        private set

    var onSingleTap: (() -> Unit)? = null
    var listener: HologramLoadListener? = null

    private var fetchThread: Thread? = null
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private val tapDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                onSingleTap?.invoke()
                return true
            }
        },
    )

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val inverse = if (detector.scaleFactor > 0f) 1f / detector.scaleFactor else 1f
                renderer.adjustDistance(inverse)
                return true
            }
        },
    )

    init {
        setEGLContextClientVersion(2)
        // A depth buffer is required for a SOLID body: without it every part of
        // the mesh painted over the others, so arms, legs and hair showed as
        // z-fighting stripes and the figure looked broken.
        runCatching { setEGLConfigChooser(8, 8, 8, 8, 16, 0) }
        setRenderer(renderer)
        // Render at the target rate instead of waking the GL thread at display refresh (often 60–120 Hz).
        renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startFrameTicker()
    }

    override fun onDetachedFromWindow() {
        stopFrameTicker()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) startFrameTicker() else stopFrameTicker()
    }

    override fun onPause() {
        stopFrameTicker()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (isAttachedToWindow && windowVisibility == View.VISIBLE) startFrameTicker()
    }

    private fun startFrameTicker() {
        if (frameTickerRunning || !isAttachedToWindow || windowVisibility != View.VISIBLE) return
        frameTickerRunning = true
        frameHandler.removeCallbacks(frameTicker)
        frameHandler.post(frameTicker)
    }

    private fun stopFrameTicker() {
        frameTickerRunning = false
        frameHandler.removeCallbacks(frameTicker)
    }

    // ------------------------------------------------------------------
    // Model loading
    // ------------------------------------------------------------------

    /**
     * Load the avatar mesh from a (signed) URL. Pass null to reset to the
     * procedural fallback humanoid. Same-URL calls are ignored (cheap).
     */
    /** Which companion body is currently built (null = GLB / generic). */
    @Volatile
    var currentPersona: String? = null
        private set

    /** Build and show the AI companion body (NOVA / ATLAS / LUMI). */
    /** Currently loaded bundled scan asset (empty when none). */
    var currentScanAsset: String? = null

    /**
     * Load a REAL scanned person from the APK assets (e.g.
     * "models/man-in-t-shirt-lite.glb") instead of the procedural body.
     *
     * Parsing 45k vertices + a 1 MB GLB on the UI thread would jank the whole
     * screen, so it happens on a worker thread; the GL thread only uploads.
     * Any failure is reported to [listener] and the stage keeps the procedural
     * body — it never goes blank.
     */
    fun setScanAsset(assetPath: String?) {
        if (assetPath == currentScanAsset) return
        // Remembered before anything is cleared, so a failed load can put the
        // companion that WAS on stage back instead of a hard-coded default.
        val fallbackPersona = currentPersona
        currentScanAsset = assetPath
        if (assetPath.isNullOrBlank()) {
            renderer.setScan(null)
            return
        }
        currentPersona = null
        currentUrl = null
        fetchThread?.interrupt()
        val thread = Thread({
            try {
                val bytes = getContext().assets.open(assetPath).use { it.readBytes() }
                val scan = GlbParser.parseScan(bytes)
                queueEvent { renderer.setScan(scan) }
                listener?.onReady(true)
                Timber.i("Scan asset loaded: %s (%d triangles)", assetPath, scan.triangleCount)
            } catch (error: Throwable) {
                Timber.e(error, "Scan asset failed: %s — falling back to the procedural body", assetPath)
                queueEvent {
                    renderer.setScan(null)
                    renderer.setPersona(fallbackPersona ?: "NOVA")
                }
                listener?.onFallback("scan load failed: ${error.message}")
            }
        }, "holocall-scan-loader")
        thread.isDaemon = true
        fetchThread = thread
        thread.start()
    }

    /**
     * true = draw the peer as a real person in a room (what an ordinary call
     * wants), false = the blue hologram look.
     */
    /** Full motion frame of the peer (head + face + skeleton). */
    fun setPeerMotion(packet: com.holocall.avatar.motion.MotionPacket?) {
        renderer.setPeerMotion(packet)
    }

    /** Mouth opening measured on the peer (motion tracking), 0..1. */
    fun setPeerMouthOpen(open: Float) {
        renderer.setPeerMouthOpen(open)
    }

    fun setPhotorealPerson(enabled: Boolean) {
        renderer.photorealPerson = enabled
    }

    fun setPersona(personaId: String?) {
        if (personaId == currentPersona) return
        fetchThread?.interrupt()
        fetchThread = null
        currentUrl = null
        currentScanAsset = null
        currentPersona = personaId
        renderer.setPersona(personaId)
        listener?.onReady(true)
    }

    fun setModelUrl(url: String?) {
        if (url == currentUrl) return
        currentUrl = url
        fetchThread?.interrupt()
        fetchThread = null

        currentPersona = null
        currentScanAsset = null
        if (url.isNullOrBlank()) {
            renderer.setModel(null)
            listener?.onFallback("no avatar url")
            return
        }

        listener?.onLoading(url)
        val thread = Thread {
            try {
                val bytes = GlbFetcher.fetch(url)
                val parsed = GlbParser.parse(bytes)
                renderer.setModel(parsed)
                post {
                    listener?.onReady(true)
                    Timber.d("Hologram model loaded (%d bytes)", bytes.size)
                }
            } catch (t: Throwable) {
                Timber.w(t, "Hologram model failed — using fallback humanoid")
                renderer.setModel(null)
                post { listener?.onFallback(t.message ?: "load failed") }
            }
        }
        thread.isDaemon = true
        fetchThread = thread
        thread.start()
    }

    /** Load an in-memory GLB (useful for previews/tests). */
    fun setModelBytes(bytes: ByteArray?) {
        currentUrl = null
        fetchThread?.interrupt()
        fetchThread = null
        val parsed = try {
            if (bytes != null) GlbParser.parse(bytes) else null
        } catch (t: Throwable) {
            Timber.w(t, "GLB bytes invalid — fallback")
            null
        }
        renderer.setModel(parsed)
        if (parsed != null) listener?.onReady(true) else listener?.onFallback("invalid bytes")
    }

    // ------------------------------------------------------------------
    // State passthrough
    // ------------------------------------------------------------------

    fun setSpeaking(active: Boolean) {
        renderer.speaking = active
    }

    /**
     * Phase C — Holographic Presence: feed the live segmented person
     * (background removed). Pass null to fall back to the 3D avatar.
     */
    fun setLivePerson(bitmap: android.graphics.Bitmap?, sourceAspect: Float) {
        renderer.setLivePerson(bitmap, sourceAspect)
    }

    /**
     * A2 — real depth map of the live person (MiDaS Small, on-device).
     * Grayscale, bright = near; null clears the depth mesh.
     */
    fun setLivePersonDepth(depth: android.graphics.Bitmap?) {
        renderer.setPersonDepth(depth)
    }

    /** "mesh" | "parallax" | "off" — what the GPU is actually doing with depth. */
    val depthRenderMode: String get() = renderer.depthRenderMode

    /**
     * Non-null when the GL stage failed to initialise on this device.
     * The UI surfaces it instead of showing an unexplained black box.
     */
    val stageFailure: String? get() = renderer.glFailure

    /** Live mouth amplitude 0..1 — drives the hologram's lip-sync. */
    fun setSpeakingLevel(level: Float) {
        renderer.setSpeakingLevel(level)
    }

    /** Peer facial presence (head yaw/roll + smile) — Phase B2. */
    fun setPresence(yaw: Float, roll: Float, smile: Float) {
        renderer.setPresence(yaw, roll, smile)
    }

    /** Full-body conversational motion targets for the scanned 3D human. */
    fun setScanMotion(motion: ScanMotion?) {
        renderer.setScanMotion(motion)
    }

    fun setViewMode(mode: ViewMode) {
        renderer.setViewMode(mode)
    }

    fun setBackgroundStyle(style: Int) {
        renderer.backgroundStyle = style
    }

    fun setAutoRotate(enabled: Boolean) {
        renderer.autoRotate = enabled
    }

    fun setEffectsEnabled(enabled: Boolean) {
        renderer.effectsEnabled = enabled
    }

    fun dispose() {
        stopFrameTicker()
        fetchThread?.interrupt()
        fetchThread = null
    }

    // ------------------------------------------------------------------
    // Gestures
    // ------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        tapDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                renderer.touch()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    if (dx != 0f || dy != 0f) renderer.orbitBy(dx * 0.45f, dy * 0.22f)
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Unit
        }
        return true
    }
}
