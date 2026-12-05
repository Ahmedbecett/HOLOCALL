package com.holocall.app.ar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.MotionEvent
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.holocall.avatar.GlbFetcher
import com.holocall.avatar.GlbParser
import timber.log.Timber
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicInteger
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2

/**
 * AR Holographic Presence stage (Phase D) backed by ARCore.
 *
 * The view attempts to render a GLB mesh (or the SDK's procedural 3D human
 * fallback) at a tap-created ARCore anchor. Plane detection and optional
 * instant placement are enabled. A DEPTH16 per-fragment occlusion path is
 * attempted when ARCore supplies depth; it has not yet been device-validated.
 * Without usable depth, the anchored mesh renders without environmental
 * occlusion. This is not a volumetric reconstruction of the peer.
 * Devices without ARCore fall back to the ordinary 3D call stage.
 *
 * Free stack: com.google.ar:core (Apache-2.0) - no paid services.
 */
@SuppressLint("ViewConstructor")
class ArHologramView(
    context: Context,
    private val onReady: (Boolean) -> Unit,
) : GLSurfaceView(context) {

    private val renderer = ArRenderer(context, onReady)

    /** Load the peer's signed GLB URL; blank/null restores the procedural 3D human. */
    fun setModelUrl(url: String?) = renderer.setModelUrl(url)

    /** Drive the model's mouth/jaw animation from the peer's live audio level. */
    fun setSpeakingLevel(level: Float) = renderer.setSpeakingLevel(level)

    /** Mirror the peer's detected head yaw and roll on the rigged head joint. */
    /** Mouth opening measured on the peer (motion tracking), 0..1. */
    fun setPeerMouthOpen(open: Float) {
        renderer.setPeerMouthOpen(open)
    }

    fun setPresence(yaw: Float, roll: Float) = renderer.setPresence(yaw, roll)

    /** Full facial pose from ML Kit; eye openness is 1=open, 0=closed. */
    fun setFacialPose(pitch: Float, leftEyeOpen: Float, rightEyeOpen: Float) =
        renderer.setFacialPose(pitch, leftEyeOpen, rightEyeOpen)

    /** Honest AR status for the call HUD ("Tap a surface...", "Anchored"...). */
    var onStatus: ((String) -> Unit)? = null
        set(value) {
            field = value
            renderer.setStatusSink(value)
        }

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    override fun onPause() {
        renderer.pauseSession()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        renderer.resumeSession(this@ArHologramView)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val rotation = display?.rotation ?: 0
        renderer.setDisplayGeometry(rotation, w, h)
    }

    private var gestureDownX = 0f
    private var gestureDownY = 0f
    private var lastGestureX = 0f
    private var lastPinchDistance = 0f
    private var gestureMoved = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gestureDownX = event.x
                gestureDownY = event.y
                lastGestureX = event.x
                gestureMoved = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                lastPinchDistance = pointerDistance(event)
                gestureMoved = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val distance = pointerDistance(event)
                    if (lastPinchDistance > 0f && distance > 0f) {
                        val factor = distance / lastPinchDistance
                        queueEvent { renderer.scaleAvatar(factor) }
                    }
                    lastPinchDistance = distance
                    gestureMoved = true
                } else if (event.pointerCount == 1) {
                    val dx = event.x - lastGestureX
                    if (kotlin.math.abs(event.x - gestureDownX) + kotlin.math.abs(event.y - gestureDownY) > 12f) {
                        gestureMoved = true
                        queueEvent { renderer.rotateAvatar(dx * 0.65f) }
                    }
                    lastGestureX = event.x
                }
            }
            MotionEvent.ACTION_POINTER_UP -> lastPinchDistance = 0f
            MotionEvent.ACTION_UP -> {
                if (!gestureMoved) queueEvent { renderer.onTap(event.x, event.y) }
                lastPinchDistance = 0f
            }
            MotionEvent.ACTION_CANCEL -> lastPinchDistance = 0f
        }
        return true
    }

    private fun pointerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    fun dispose() = renderer.dispose()

    // ==================================================================
    // Renderer
    // ==================================================================

    private class ArRenderer(
        private val appContext: Context,
        private val onReady: (Boolean) -> Unit,
    ) : GLSurfaceView.Renderer {

        @Volatile
        private var statusSink: ((String) -> Unit)? = null

        fun setStatusSink(sink: ((String) -> Unit)?) {
            statusSink = sink
            lastReportedStatus = null
            sink?.let { reportStatus("TAP A DETECTED SURFACE TO PLACE THE 3D AVATAR") }
        }

        private fun reportStatus(message: String) {
            if (message == lastReportedStatus) return
            lastReportedStatus = message
            mainHandler.post {
                if (!disposed) statusSink?.invoke(message)
            }
        }

        // ---------------- shaders (GLSL ES 1.00) ----------------

        private val BG_VERTEX = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform mat4 uTexMat;
            attribute vec3 aPos;
            attribute vec2 aUV;
            varying vec2 vUV;
            void main() {
                vUV = (uTexMat * vec4(aUV, 1.0, 1.0)).xy;
                gl_Position = vec4(aPos.xy, 0.0, 1.0);
            }
        """

        private val BG_FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vUV;
            uniform samplerExternalOES uTex;
            void main() { gl_FragColor = texture2D(uTex, vUV); }
        """

        private val MODEL_VERTEX = """
            precision mediump float;
            uniform mat4 uMVP;
            uniform mat4 uModelView;
            uniform mat3 uNormalMatrix;
            uniform float uMinY;
            uniform float uModelHeight;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            attribute vec4 aColor;
            varying vec3 vNormal;
            varying vec4 vColor;
            varying vec3 vViewPosition;
            varying float vNormHeight;
            void main() {
                vec4 viewPosition = uModelView * vec4(aPos, 1.0);
                vViewPosition = viewPosition.xyz;
                vNormal = normalize(uNormalMatrix * aNormal);
                vColor = aColor;
                vNormHeight = clamp((aPos.y - uMinY) / max(uModelHeight, 0.001), 0.0, 1.0);
                gl_Position = uMVP * vec4(aPos, 1.0);
            }
        """

        private val MODEL_FRAGMENT = """
            precision mediump float;
            varying vec3 vNormal;
            varying vec3 vViewPosition;
            varying float vNormHeight;
            varying vec4 vColor;
            uniform float uTime;
            uniform float uSpeaking;
            uniform sampler2D uRealDepth;
            uniform mat3 uDepthUvTransform;
            uniform vec2 uViewportSize;
            uniform float uDepthAvailable;
            uniform float uEmergence;
            uniform vec3 uRoomColor;
            uniform float uRoomIntensity;
            void main() {
                if (vNormHeight > uEmergence) discard;
                if (uDepthAvailable > 0.5) {
                    vec2 screenUv = gl_FragCoord.xy / max(uViewportSize, vec2(1.0));
                    vec2 depthUv = (uDepthUvTransform * vec3(screenUv, 1.0)).xy;
                    if (depthUv.x >= 0.0 && depthUv.x <= 1.0 && depthUv.y >= 0.0 && depthUv.y <= 1.0) {
                        float realDepthMeters = texture2D(uRealDepth, depthUv).r * 8.0;
                        float virtualDepthMeters = -vViewPosition.z;
                        float depthBias = max(0.035, realDepthMeters * 0.012);
                        if (realDepthMeters > 0.08 && virtualDepthMeters > realDepthMeters + depthBias) discard;
                    }
                }
                // Natural 3-point studio lighting preserving authentic human skin, hair & clothing colors
                vec3 normal = normalize(vNormal);
                vec3 viewDirection = normalize(-vViewPosition);
                vec3 keyDir = normalize(vec3(0.32, 0.78, 0.54));
                vec3 fillDir = normalize(vec3(-0.48, 0.35, 0.65));
                float keyDiff = max(dot(normal, keyDir), 0.0);
                float fillDiff = max(dot(normal, fillDir), 0.0);
                float hemi = 0.5 + 0.5 * normal.y;
                float fresnel = pow(1.0 - max(dot(normal, viewDirection), 0.0), 2.6);

                vec3 warmKey = vec3(1.00, 0.97, 0.94) * (0.62 * keyDiff);
                vec3 softFill = vec3(0.86, 0.92, 1.00) * (0.24 * fillDiff + 0.14 * hemi);
                vec3 roomFill = uRoomColor * (0.10 + 0.18 * clamp(uRoomIntensity, 0.0, 2.0));
                vec3 naturalLit = vColor.rgb * (vec3(0.22) + warmKey + softFill + roomFill);

                // Holographic emergence glow ONLY at the lower base where the person rises from the phone surface
                float baseBand = 1.0 - smoothstep(0.0, 0.24, vNormHeight);
                float voicePulse = clamp(uSpeaking, 0.0, 1.0);
                float microCircuit = 0.85 + 0.15 * sin(vNormHeight * 140.0 - uTime * 4.5);
                vec3 portalCyan = vec3(0.22, 0.82, 1.00);
                vec3 portalViolet = vec3(0.68, 0.44, 1.00);
                vec3 emergenceColor = mix(portalViolet, portalCyan, clamp(fresnel + 0.35, 0.0, 1.0));

                vec3 subtleRim = portalCyan * (fresnel * (0.10 + 0.22 * baseBand + 0.08 * voicePulse));
                vec3 color = mix(naturalLit, emergenceColor * microCircuit, baseBand * 0.62) + subtleRim;
                // Smoothly emerge from the luminous surface into a crisp, solid real human above the base
                float baseAlpha = smoothstep(0.0, 0.09, vNormHeight);
                float alpha = clamp(mix(0.38 + baseAlpha * 0.62, 1.0, smoothstep(0.10, 0.26, vNormHeight)), 0.0, 1.0);
                gl_FragColor = vec4(color, alpha);
            }
        """

        // Luminous holographic emitter ring anchored directly on the phone/table surface
        private val PORTAL_VERTEX = """
            precision mediump float;
            uniform mat4 uPortalMVP;
            attribute vec3 aPos;
            attribute vec2 aLocal;
            varying vec2 vLocal;
            void main() {
                vLocal = aLocal;
                gl_Position = uPortalMVP * vec4(aPos, 1.0);
            }
        """

        private val PORTAL_FRAGMENT = """
            precision mediump float;
            varying vec2 vLocal;
            uniform float uTime;
            uniform float uSpeaking;
            void main() {
                float r = length(vLocal);
                if (r > 1.0) discard;
                float angle = atan(vLocal.y, vLocal.x);
                float voice = clamp(uSpeaking, 0.0, 1.0);
                float innerRing = exp(-pow((r - (0.46 + 0.03 * voice)) * 12.0, 2.0));
                float outerRing = exp(-pow((r - 0.78) * 14.0, 2.0));
                float centerGlow = (1.0 - smoothstep(0.0, 0.62, r)) * (0.42 + 0.20 * voice);
                float arcWave = 0.72 + 0.28 * sin(angle * 4.0 - uTime * 2.4);
                vec3 cyan = vec3(0.20, 0.84, 1.00);
                vec3 violet = vec3(0.66, 0.42, 1.00);
                vec3 col = cyan * (innerRing * 1.15 + centerGlow) + violet * (outerRing * 0.85 * arcWave);
                float alpha = clamp((innerRing * 0.90 + outerRing * 0.55 * arcWave + centerGlow * 0.65) * (1.0 - smoothstep(0.84, 1.0, r)), 0.0, 0.92);
                gl_FragColor = vec4(col, alpha);
            }
        """

        private var session: Session? = null
        private var sessionResumed = false
        private var surfaceTexture: SurfaceTexture? = null
        private var cameraTexture = -1
        private var depthTexture = -1
        private var depthTextureWidth = 0
        private var depthTextureHeight = 0
        private var depthPixels: ByteArray? = null
        private var depthUploadBuffer: ByteBuffer? = null
        private var depthAvailable = false
        private var lastDepthUploadNanos = 0L
        private var lastDepthFrameNanos = 0L
        private val depthUvTransform = FloatArray(9)
        private val depthUvInput = floatBufferOf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f))
        private val depthUvOutput = floatBufferOf(FloatArray(6))
        private val cameraQuadBuffer = floatBufferOf(
            floatArrayOf(
                -1f, -1f, 0f, 1f,
                1f, -1f, 1f, 1f,
                -1f, 1f, 0f, 0f,
                -1f, 1f, 0f, 0f,
                1f, -1f, 1f, 1f,
                1f, 1f, 1f, 0f,
            ),
        )
        private val portalQuadBuffer = floatBufferOf(
            floatArrayOf(
                -0.46f, 0.004f, -0.46f, -1f, -1f,
                 0.46f, 0.004f, -0.46f,  1f, -1f,
                -0.46f, 0.004f,  0.46f, -1f,  1f,
                -0.46f, 0.004f,  0.46f, -1f,  1f,
                 0.46f, 0.004f, -0.46f,  1f, -1f,
                 0.46f, 0.004f,  0.46f,  1f,  1f,
            ),
        )
        private var viewportWidth = 1
        private var viewportHeight = 1
        private var bgProgram = -1
        private var modelProgram = -1
        private var portalProgram = -1
        private val portalModelView = FloatArray(16)
        private val portalMvp = FloatArray(16)
        private var smoothedMouth = 0f
        @Volatile private var presencePitchDegrees = 0f
        @Volatile private var leftEyeOpen = 1f
        @Volatile private var rightEyeOpen = 1f
        private var smoothedPitchDegrees = 0f
        private var smoothedLeftEyeOpen = 1f
        private var smoothedRightEyeOpen = 1f
        private var userScale = 1f
        private var userRotationDegrees = 0f
        private var anchorCreatedAtNanos = 0L
        private var roomColor = floatArrayOf(1f, 1f, 1f)
        private var roomIntensity = 1f
        @Volatile private var programsReady = false
        private var instantPlacementEnabled = false

        @Volatile
        private var requestedModelUrl: String? = null

        @Volatile
        private var pendingModel: GlbParser.Model? = GlbParser.buildFallbackHumanoid()

        @Volatile
        private var modelDirty = true

        @Volatile
        private var modelFetchThread: Thread? = null

        @Volatile
        private var speakingLevel = 0f

        @Volatile
        private var presenceYawDegrees = 0f

        @Volatile
        private var presenceRollDegrees = 0f

        private var smoothedPresenceYawDegrees = 0f
        private var smoothedPresenceRollDegrees = 0f

        private val modelRequestGeneration = AtomicInteger(0)
        private var modelBuffer: FloatBuffer? = null
        private var activeModel: GlbParser.Model? = null
        private var modelVertexData = FloatArray(0)
        private var modelVertexCount = 0
        private val modelFit = FloatArray(16)
        private val modelView = FloatArray(16)
        private val modelMvp = FloatArray(16)
        private val normalMatrix = FloatArray(9)
        private val cameraPosition = FloatArray(3)
        private var arTimeSeconds = 0f
        private var lastFrameNanos = 0L

        private val texMatrix = FloatArray(16)
        private val projection = FloatArray(16)
        private val view = FloatArray(16)
        private val model = FloatArray(16)
        private val mvp = FloatArray(16)
        private val tmpVec = FloatArray(3)

        private var anchor: Anchor? = null

        private val mainHandler = Handler(Looper.getMainLooper())

        @Volatile
        private var lastReportedStatus: String? = null

        @Volatile
        private var disposed = false

        @Volatile
        private var peerMouth = 0f

        fun setSpeakingLevel(level: Float) {
            speakingLevel = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
        }

        /**
         * Mouth opening measured on the peer. The AR stage folds it into the
         * speaking level so the rig's jaw follows the real mouth, not only the
         * audio envelope.
         */
        fun setPeerMouthOpen(open: Float) {
            val measured = if (open.isFinite()) open.coerceIn(0f, 1f) else 0f
            peerMouth = measured
        }

        fun setPresence(yaw: Float, roll: Float) {
            presenceYawDegrees = if (yaw.isFinite()) yaw.coerceIn(-35f, 35f) else 0f
            presenceRollDegrees = if (roll.isFinite()) roll.coerceIn(-35f, 35f) else 0f
        }

        fun setFacialPose(pitch: Float, left: Float, right: Float) {
            presencePitchDegrees = if (pitch.isFinite()) pitch.coerceIn(-25f, 25f) else 0f
            leftEyeOpen = if (left.isFinite()) left.coerceIn(0f, 1f) else 1f
            rightEyeOpen = if (right.isFinite()) right.coerceIn(0f, 1f) else 1f
        }

        fun scaleAvatar(factor: Float) {
            if (factor.isFinite() && factor > 0f) {
                userScale = (userScale * factor.coerceIn(0.65f, 1.45f)).coerceIn(0.45f, 2.4f)
            }
        }

        fun rotateAvatar(deltaDegrees: Float) {
            if (deltaDegrees.isFinite()) userRotationDegrees = (userRotationDegrees + deltaDegrees).coerceIn(-1800f, 1800f)
        }

        fun setModelUrl(url: String?) {
            val normalizedUrl = url?.trim()?.takeIf { it.startsWith("https://") }
            if (normalizedUrl == requestedModelUrl) return
            requestedModelUrl = normalizedUrl
            val generation = modelRequestGeneration.incrementAndGet()
            modelFetchThread?.interrupt()
            modelFetchThread = null

            if (normalizedUrl == null) {
                pendingModel = GlbParser.buildFallbackHumanoid()
                modelDirty = true
                return
            }

            val worker = Thread {
                val parsedModel = try {
                    GlbParser.parse(GlbFetcher.fetch(normalizedUrl))
                } catch (error: Throwable) {
                    Timber.w(error, "AR avatar download failed; using procedural 3D human")
                    GlbParser.buildFallbackHumanoid()
                }
                if (!disposed && modelRequestGeneration.get() == generation) {
                    pendingModel = parsedModel
                    modelDirty = true
                    reportStatus(
                        if (parsedModel.primitives.isNotEmpty()) "3D AVATAR READY" else "3D FALLBACK",
                    )
                }
            }.apply {
                name = "ARAvatarFetch"
                isDaemon = true
            }
            modelFetchThread = worker
            worker.start()
        }

        fun onTap(x: Float, y: Float) {
            val s = session ?: return
            val f = try { s.update() } catch (t: Throwable) { return }
            try {
                val hits: List<HitResult> = f.hitTest(x, y)
                for (hit in hits) {
                    val trackable = hit.trackable
                    val okOnPlane = trackable is Plane && trackable.isPoseInPolygon(hit.hitPose)
                    if (okOnPlane || instantPlacementEnabled) {
                        try { anchor?.detach() } catch (_: Throwable) {}
                        anchor = hit.createAnchor()
                        anchorCreatedAtNanos = System.nanoTime()
                        reportStatus("3D AVATAR ANCHORED")
                        return
                    }
                }
                reportStatus("SCAN A SURFACE, THEN TAP")
            } catch (t: Throwable) {
                Timber.w(t, "AR hit test failed")
                reportStatus("PLACEMENT FAILED")
            }
        }

        fun pauseSession() {
            try {
                session?.pause()
                sessionResumed = false
            } catch (t: Throwable) {
                Timber.w(t, "AR pause")
            }
        }

        fun resumeSession(view: ArHologramView) {
            ensureSession(view)
            try {
                if (session != null && !sessionResumed) {
                    session?.resume()
                    sessionResumed = true
                }
            } catch (t: Throwable) {
                Timber.w(t, "AR resume")
            }
        }

        fun setDisplayGeometry(rotation: Int, width: Int, height: Int) {
            try {
                if (width > 0 && height > 0) session?.setDisplayGeometry(rotation, width, height)
            } catch (_: Throwable) {
            }
        }

        fun dispose() {
            disposed = true
            modelRequestGeneration.incrementAndGet()
            modelFetchThread?.interrupt()
            modelFetchThread = null
            try { anchor?.detach() } catch (_: Throwable) {}
            try { session?.close() } catch (_: Throwable) {}
            session = null
        }

        private fun ensureSession(view: ArHologramView): Boolean {
            if (session != null) return true
            val created = try {
                tryCreateSession(withExtras = true)
            } catch (t: Throwable) {
                Timber.w(t, "AR session (extras) failed - plain config retry")
                try {
                    tryCreateSession(withExtras = false)
                } catch (t2: Throwable) {
                    Timber.w(t2, "AR session unavailable on this device")
                    null
                }
            }
            if (created == null) {
                onReady(false)
                return false
            }
            session = created
            try {
                created.setCameraTextureName(cameraTexture)
                val d = view.display
                if (d != null) created.setDisplayGeometry(d.rotation, view.width, view.height)
            } catch (t: Throwable) {
                Timber.w(t, "AR camera texture / geometry setup failed")
            }
            onReady(true)
            return true
        }

        private fun tryCreateSession(withExtras: Boolean): Session {
            val s = Session(appContext)
            val config = Config(s)
            config.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL)
            config.setFocusMode(Config.FocusMode.AUTO)
            if (withExtras) {
                try {
                    config.setInstantPlacementMode(Config.InstantPlacementMode.LOCAL_Y_UP)
                    instantPlacementEnabled = true
                } catch (t: Throwable) {
                    instantPlacementEnabled = false
                    Timber.w(t, "Instant placement unavailable")
                }
                try {
                    if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                        config.setDepthMode(Config.DepthMode.AUTOMATIC)
                    }
                } catch (t: Throwable) {
                    Timber.w(t, "Depth unavailable")
                }
            }
            s.configure(config)
            return s
        }

        // ---------------- GL ----------------

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)

            // Same rule as the main hologram stage: a driver that rejects a
            // program must not crash the AR call.
            programsReady = try {
                bgProgram = linkProgram(BG_VERTEX, BG_FRAGMENT)
                modelProgram = linkProgram(MODEL_VERTEX, MODEL_FRAGMENT)
                portalProgram = linkProgram(PORTAL_VERTEX, PORTAL_FRAGMENT)
                true
            } catch (error: Throwable) {
                Timber.w(error, "AR shader setup failed")
                false
            }
            modelDirty = true

            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            cameraTexture = tex[0]
            surfaceTexture = SurfaceTexture(cameraTexture)
            try {
                session?.setCameraTextureName(cameraTexture)
            } catch (error: Throwable) {
                Timber.w(error, "AR camera texture attached after session creation failed")
            }
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)

            val depth = IntArray(1)
            GLES20.glGenTextures(1, depth, 0)
            depthTexture = depth[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            viewportWidth = width.coerceAtLeast(1)
            viewportHeight = height.coerceAtLeast(1)
        }

        override fun onDrawFrame(gl: GL10?) {
            if (disposed) return
            if (!programsReady) {
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                return
            }
            val s = session
            if (s == null) {
                drawPlaceholder()
                return
            }
            val frame: Frame = try {
                s.update()
            } catch (t: Throwable) {
                drawPlaceholder()
                return
            }

            if (modelDirty) {
                modelDirty = false
                pendingModel?.let(::applyModel)
            }
            val nowNanos = System.nanoTime()
            val frameDeltaSeconds = if (lastFrameNanos != 0L) {
                ((nowNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
            } else {
                0f
            }
            arTimeSeconds += frameDeltaSeconds
            lastFrameNanos = nowNanos
            val presenceBlend = (frameDeltaSeconds * 8f).coerceIn(0f, 1f)
            smoothedPresenceYawDegrees += (presenceYawDegrees - smoothedPresenceYawDegrees) * presenceBlend
            smoothedPresenceRollDegrees += (presenceRollDegrees - smoothedPresenceRollDegrees) * presenceBlend
            smoothedPitchDegrees += (presencePitchDegrees - smoothedPitchDegrees) * presenceBlend
            smoothedLeftEyeOpen += (leftEyeOpen - smoothedLeftEyeOpen) * presenceBlend
            smoothedRightEyeOpen += (rightEyeOpen - smoothedRightEyeOpen) * presenceBlend
            val targetMouth = maxOf(speakingLevel, peerMouth).coerceIn(0f, 1f)
            val mouthRate = if (targetMouth > smoothedMouth) 18f else 9f
            smoothedMouth += (targetMouth - smoothedMouth) * (frameDeltaSeconds * mouthRate).coerceIn(0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

            // The camera image stays a background. The avatar is depth-tested
            // against itself and against ARCore's real-world depth map below.
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)
            try {
                if (frame.timestamp != 0L) {
                    surfaceTexture?.updateTexImage()
                    surfaceTexture?.getTransformMatrix(texMatrix)
                }
            } catch (t: Throwable) {
                Timber.w(t, "updateTexImage failed")
            }
            drawCamera()
            updateRoomLighting(frame)
            updateDepthTexture(frame)

            GLES20.glDepthMask(true)
            GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            val camera = frame.camera
            if (camera.trackingState == TrackingState.TRACKING) {
                try {
                    camera.getProjectionMatrix(projection, 0, 0.05f, 30f)
                    camera.getViewMatrix(view, 0)
                    drawAnchoredModel(frame)
                } catch (t: Throwable) {
                    Timber.w(t, "AR draw 3D avatar failed")
                }
            } else {
                reportStatus("MOVE THE PHONE TO TRACK THE SPACE")
            }
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)
        }

        private fun drawPlaceholder() {
            GLES20.glClearColor(0.02f, 0.03f, 0.06f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }

        private fun applyModel(parsed: GlbParser.Model) {
            val vertexCount = parsed.primitives.sumOf { it.positions.size / 3 }
            if (vertexCount <= 0) {
                activeModel = null
                modelVertexData = FloatArray(0)
                modelBuffer = null
                modelVertexCount = 0
                return
            }

            activeModel = parsed
            modelVertexCount = vertexCount
            modelVertexData = FloatArray(vertexCount * 10)
            GlbParser.writePoseInterleaved(
                parsed,
                arTimeSeconds,
                maxOf(speakingLevel, peerMouth),
                smoothedPresenceYawDegrees,
                smoothedPresenceRollDegrees,
                modelVertexData,
                headPitchDegrees = smoothedPitchDegrees,
                leftEyeOpen = smoothedLeftEyeOpen,
                rightEyeOpen = smoothedRightEyeOpen,
            )
            modelBuffer = floatBufferOf(modelVertexData)

            val height = parsed.height
            val scaleValue = if (height > 1e-4f) 1.72f / height else 1f
            val translation = FloatArray(16)
            Matrix.setIdentityM(translation, 0)
            translation[12] = -parsed.centerX
            translation[13] = -parsed.minY
            translation[14] = -parsed.centerZ
            val scale = FloatArray(16)
            Matrix.setIdentityM(scale, 0)
            scale[0] = scaleValue
            scale[5] = scaleValue
            scale[10] = scaleValue
            Matrix.multiplyMM(modelFit, 0, scale, 0, translation, 0)
        }

        private fun drawAnchoredModel(frame: Frame) {
            val currentAnchor = anchor
            if (currentAnchor == null) {
                reportStatus("TAP A DETECTED SURFACE TO PLACE THE 3D AVATAR")
                return
            }
            if (currentAnchor.trackingState != TrackingState.TRACKING) {
                reportStatus("RE-LOCALIZING THE 3D AVATAR")
                return
            }
            val parsedModel = activeModel
            val buffer = modelBuffer
            if (buffer == null || modelVertexCount <= 0) {
                reportStatus("LOADING 3D AVATAR")
                return
            }
            if (parsedModel?.rig != null && modelVertexData.isNotEmpty()) {
                GlbParser.writePoseInterleaved(
                    parsedModel,
                    arTimeSeconds,
                    smoothedMouth,
                    smoothedPresenceYawDegrees,
                    smoothedPresenceRollDegrees,
                    modelVertexData,
                    headPitchDegrees = smoothedPitchDegrees,
                    leftEyeOpen = smoothedLeftEyeOpen,
                    rightEyeOpen = smoothedRightEyeOpen,
                )
                buffer.clear()
                buffer.put(modelVertexData)
                buffer.position(0)
            }

            val anchorPose = currentAnchor.pose
            anchorPose.getTranslation(tmpVec, 0)
            val x = tmpVec[0]
            val y = tmpVec[1]
            val z = tmpVec[2]
            frame.camera.displayOrientedPose.getTranslation(cameraPosition, 0)
            val yawDegrees = Math.toDegrees(
                atan2((cameraPosition[0] - x).toDouble(), (cameraPosition[2] - z).toDouble()),
            ).toFloat()

            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, x, y, z)
            Matrix.rotateM(model, 0, yawDegrees + userRotationDegrees, 0f, 1f, 0f)

            // Reveal upward from the grounded emitter over 1.2s; clipping avoids the avatar appearing below the surface.
            val elapsedSeconds = ((System.nanoTime() - anchorCreatedAtNanos).coerceAtLeast(0L) / 1_000_000_000f)
            val progress = (elapsedSeconds / 1.2f).coerceIn(0f, 1f)
            val emergence = progress * progress * (3f - 2f * progress)
            drawPortalRing()
            val emergenceScale = 0.96f + 0.04f * emergence
            val finalScale = userScale * emergenceScale
            Matrix.scaleM(model, 0, finalScale, finalScale, finalScale)

            Matrix.multiplyMM(mvp, 0, model, 0, modelFit, 0)
            Matrix.multiplyMM(modelView, 0, view, 0, mvp, 0)
            Matrix.multiplyMM(modelMvp, 0, projection, 0, modelView, 0)

            normalMatrix[0] = modelView[0]; normalMatrix[1] = modelView[1]; normalMatrix[2] = modelView[2]
            normalMatrix[3] = modelView[4]; normalMatrix[4] = modelView[5]; normalMatrix[5] = modelView[6]
            normalMatrix[6] = modelView[8]; normalMatrix[7] = modelView[9]; normalMatrix[8] = modelView[10]

            GLES20.glUseProgram(modelProgram)
            val positionLocation = GLES20.glGetAttribLocation(modelProgram, "aPos")
            val normalLocation = GLES20.glGetAttribLocation(modelProgram, "aNormal")
            val colorLocation = GLES20.glGetAttribLocation(modelProgram, "aColor")
            buffer.position(0)
            GLES20.glVertexAttribPointer(positionLocation, 3, GLES20.GL_FLOAT, false, 40, buffer)
            GLES20.glEnableVertexAttribArray(positionLocation)
            buffer.position(3)
            GLES20.glVertexAttribPointer(normalLocation, 3, GLES20.GL_FLOAT, false, 40, buffer)
            GLES20.glEnableVertexAttribArray(normalLocation)
            buffer.position(6)
            GLES20.glVertexAttribPointer(colorLocation, 4, GLES20.GL_FLOAT, false, 40, buffer)
            GLES20.glEnableVertexAttribArray(colorLocation)

            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(modelProgram, "uMVP"), 1, false, modelMvp, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(modelProgram, "uModelView"), 1, false, modelView, 0)
            GLES20.glUniformMatrix3fv(GLES20.glGetUniformLocation(modelProgram, "uNormalMatrix"), 1, false, normalMatrix, 0)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(modelProgram, "uMinY"), parsedModel?.minY ?: 0f)
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(modelProgram, "uModelHeight"),
                parsedModel?.height?.coerceAtLeast(0.001f) ?: 1.72f,
            )
            GLES20.glUniform1f(GLES20.glGetUniformLocation(modelProgram, "uTime"), arTimeSeconds)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(modelProgram, "uEmergence"), emergence)
            GLES20.glUniform3f(
                GLES20.glGetUniformLocation(modelProgram, "uRoomColor"),
                roomColor[0], roomColor[1], roomColor[2],
            )
            GLES20.glUniform1f(GLES20.glGetUniformLocation(modelProgram, "uRoomIntensity"), roomIntensity)
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(modelProgram, "uSpeaking"),
                smoothedMouth,
            )
            GLES20.glUniformMatrix3fv(
                GLES20.glGetUniformLocation(modelProgram, "uDepthUvTransform"),
                1,
                false,
                depthUvTransform,
                0,
            )
            GLES20.glUniform2f(
                GLES20.glGetUniformLocation(modelProgram, "uViewportSize"),
                viewportWidth.toFloat(),
                viewportHeight.toFloat(),
            )
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(modelProgram, "uDepthAvailable"),
                if (depthAvailable) 1f else 0f,
            )
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(modelProgram, "uRealDepth"), 1)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, modelVertexCount)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            reportStatus("AVATAR PLACED · PINCH TO RESIZE · DRAG TO ROTATE · TAP TO MOVE")
        }

        private fun drawPortalRing() {
            if (portalProgram <= 0) return
            Matrix.multiplyMM(portalModelView, 0, view, 0, model, 0)
            Matrix.multiplyMM(portalMvp, 0, projection, 0, portalModelView, 0)

            GLES20.glDepthMask(false)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            GLES20.glUseProgram(portalProgram)
            val posLoc = GLES20.glGetAttribLocation(portalProgram, "aPos")
            val localLoc = GLES20.glGetAttribLocation(portalProgram, "aLocal")
            portalQuadBuffer.position(0)
            GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 20, portalQuadBuffer)
            GLES20.glEnableVertexAttribArray(posLoc)
            portalQuadBuffer.position(3)
            GLES20.glVertexAttribPointer(localLoc, 2, GLES20.GL_FLOAT, false, 20, portalQuadBuffer)
            GLES20.glEnableVertexAttribArray(localLoc)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(portalProgram, "uPortalMVP"), 1, false, portalMvp, 0)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(portalProgram, "uTime"), arTimeSeconds)
            GLES20.glUniform1f(GLES20.glGetUniformLocation(portalProgram, "uSpeaking"), smoothedMouth)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(true)
        }

        private fun drawCamera() {
            GLES20.glUseProgram(bgProgram)
            val quad = cameraQuadBuffer
            val posLoc = GLES20.glGetAttribLocation(bgProgram, "aPos")
            val uvLoc = GLES20.glGetAttribLocation(bgProgram, "aUV")
            quad.position(0)
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glEnableVertexAttribArray(posLoc)
            quad.position(2)
            GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 16, quad)
            GLES20.glEnableVertexAttribArray(uvLoc)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(bgProgram, "uTexMat"), 1, false, texMatrix, 0)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(bgProgram, "uTex"), 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
            GLES20.glEnable(GLES20.GL_BLEND)
        }

        /** Apply ARCore's per-frame ambient intensity and camera white-balance estimate. */
        private fun updateRoomLighting(frame: Frame) {
            try {
                val estimate = frame.lightEstimate
                if (estimate.state != com.google.ar.core.LightEstimate.State.VALID) return
                roomIntensity = estimate.pixelIntensity.coerceIn(0.25f, 2f)
                val correction = FloatArray(4)
                estimate.getColorCorrection(correction, 0)
                val maxChannel = maxOf(correction[0], correction[1], correction[2], 0.001f)
                for (index in 0..2) {
                    val target = (correction[index] / maxChannel).coerceIn(0.65f, 1.35f)
                    roomColor[index] += (target - roomColor[index]) * 0.12f
                }
            } catch (error: Throwable) {
                // Light estimation is optional; keep the calibrated studio fill if unavailable.
                Timber.d(error, "ARCore ambient light estimate unavailable")
            }
        }

        /**
         * Upload ARCore DEPTH16 at a bounded 15 fps and compare virtual fragment
         * view-space Z against sampled real-scene depth. Missing depth is a
         * normal device/runtime condition and simply disables occlusion.
         */
        private fun updateDepthTexture(frame: Frame) {
            val now = System.nanoTime()
            if (now - lastDepthUploadNanos < 66_000_000L) {
                depthAvailable = lastDepthFrameNanos != 0L && now - lastDepthFrameNanos < 300_000_000L
                return
            }
            lastDepthUploadNanos = now

            var depthImage: android.media.Image? = null
            try {
                updateDepthUvTransform(frame)
                depthImage = frame.acquireDepthImage16Bits()
                val plane = depthImage.planes.firstOrNull() ?: return
                val width = depthImage.width
                val height = depthImage.height
                if (width <= 0 || height <= 0) return

                val pixelCount = width * height
                if (depthPixels?.size != pixelCount) depthPixels = ByteArray(pixelCount)
                val output = depthPixels ?: return
                val source = plane.buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                val sourceBaseOffset = source.position()
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                for (y in 0 until height) {
                    val rowOffset = sourceBaseOffset + y * rowStride
                    for (x in 0 until width) {
                        val sourceOffset = rowOffset + x * pixelStride
                        val packed = if (sourceOffset + 1 < source.limit()) {
                            source.getShort(sourceOffset).toInt() and 0xFFFF
                        } else {
                            0
                        }
                        val millimeters = packed and 0x1FFF
                        val confidence = (packed ushr 13) and 0x7
                        val encoded = if (millimeters < 80 || confidence < 2) {
                            0
                        } else {
                            ((millimeters.coerceAtMost(8_000) * 255) / 8_000).coerceIn(1, 255)
                        }
                        output[y * width + x] = encoded.toByte()
                    }
                }

                val resized = width != depthTextureWidth || height != depthTextureHeight
                if (resized || depthUploadBuffer == null) {
                    depthTextureWidth = width
                    depthTextureHeight = height
                    depthUploadBuffer = ByteBuffer.allocateDirect(pixelCount)
                }
                val upload = depthUploadBuffer ?: return
                upload.clear()
                upload.put(output)
                upload.position(0)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
                if (resized) {
                    GLES20.glTexImage2D(
                        GLES20.GL_TEXTURE_2D,
                        0,
                        GLES20.GL_LUMINANCE,
                        width,
                        height,
                        0,
                        GLES20.GL_LUMINANCE,
                        GLES20.GL_UNSIGNED_BYTE,
                        upload,
                    )
                } else {
                    GLES20.glTexSubImage2D(
                        GLES20.GL_TEXTURE_2D,
                        0,
                        0,
                        0,
                        width,
                        height,
                        GLES20.GL_LUMINANCE,
                        GLES20.GL_UNSIGNED_BYTE,
                        upload,
                    )
                }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                depthAvailable = true
                lastDepthFrameNanos = now
            } catch (error: Throwable) {
                depthAvailable = lastDepthFrameNanos != 0L && now - lastDepthFrameNanos < 300_000_000L
                if (error !is com.google.ar.core.exceptions.NotYetAvailableException) {
                    Timber.w(error, "ARCore depth frame unavailable; virtual avatar remains visible")
                }
            } finally {
                depthImage?.close()
            }
        }

        private fun updateDepthUvTransform(frame: Frame) {
            depthUvInput.position(0)
            depthUvOutput.position(0)
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                depthUvInput,
                Coordinates2d.IMAGE_NORMALIZED,
                depthUvOutput,
            )
            depthUvOutput.position(0)
            val u0 = depthUvOutput.get()
            val v0 = depthUvOutput.get()
            val u1 = depthUvOutput.get()
            val v1 = depthUvOutput.get()
            val u2 = depthUvOutput.get()
            val v2 = depthUvOutput.get()
            depthUvTransform[0] = u1 - u0
            depthUvTransform[1] = v1 - v0
            depthUvTransform[2] = 0f
            depthUvTransform[3] = u2 - u0
            depthUvTransform[4] = v2 - v0
            depthUvTransform[5] = 0f
            depthUvTransform[6] = u0
            depthUvTransform[7] = v0
            depthUvTransform[8] = 1f
        }

        private fun floatBufferOf(a: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(a.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(a); position(0) }

        private fun linkProgram(vs: String, fs: String): Int {
            val v = compile(GLES20.GL_VERTEX_SHADER, vs)
            val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, v)
            GLES20.glAttachShader(p, f)
            GLES20.glLinkProgram(p)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) throw IllegalStateException("AR program link: ${GLES20.glGetProgramInfoLog(p)}")
            return p
        }

        private fun compile(type: Int, src: String): Int {
            val sh = GLES20.glCreateShader(type)
            GLES20.glShaderSource(sh, src)
            GLES20.glCompileShader(sh)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) throw IllegalStateException("AR shader: ${GLES20.glGetShaderInfoLog(sh)}")
            return sh
        }
    }

}
