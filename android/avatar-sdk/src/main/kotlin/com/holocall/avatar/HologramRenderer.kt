package com.holocall.avatar

import android.graphics.Bitmap
import android.opengl.GLUtils
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import com.holocall.avatar.motion.MotionPacket
import com.holocall.avatar.motion.MotionRetargeter
import timber.log.Timber

/**
 * The HOLOCALL hologram renderer (OpenGL ES 2.0, zero dependencies).
 *
 * Scene layers, drawn back-to-front:
 *   1. Background quad      — vertical gradient + soft radial glow + sweep
 *   2. Projection base ring — glowing ellipse the avatar "stands" on
 *   3. Light cone           — translucent beam above the base (slow swirl)
 *   4. Rising particles     — floating energy motes inside the cone
 *   5. Avatar mesh          — additive hologram material (fresnel rim glow,
 *                             horizontal scanlines, fine bands, flicker,
 *                             mouth glow band while the peer is speaking)
 *
 * Everything is additive over the background so the silhouette looks like
 * light, not plastic — matching the HOLOCALL concept renders.
 *
 * Thread-safety: UI-thread setters only write @Volatile fields; the GL thread
 * reads them each frame. Buffer uploads happen on the GL thread only.
 */
class HologramRenderer : GLSurfaceView.Renderer {

    // ------------------------------------------------------------------
    // Public (UI thread) state
    // ------------------------------------------------------------------

    @Volatile var autoRotate: Boolean = true

    /** Optional visual particle layer; disable on low-end devices to save GPU time. */
    @Volatile var effectsEnabled: Boolean = true

    @Volatile var speaking: Boolean = false
        set(value) {
            field = value
            speakingLevel = if (value) 1f else 0f
        }

    @Volatile private var speakingLevel = 0f

    /** Live audio level 0..1 for simple jaw motion (not phoneme-level lip sync). */
    fun setSpeakingLevel(level: Float) {
        speakingLevel = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
    }

    /**
     * Facial presence from the peer's real face (Phase B2): head yaw/roll in
     * degrees and smile intensity 0..1. Smoothed on the GL thread.
     */
    /**
     * Full motion frame from the peer: head, face and body.
     *
     * The body is applied to the persona rig as joint rotations; the head and
     * mouth are applied to every stage (mesh, scan and AR).
     */
    fun setPeerMotion(packet: MotionPacket?) {
        if (packet == null) {
            peerRigRotations = null
            peerMouthOpen = 0f
            return
        }
        peerMouthOpen = packet.jawOpen
        targetHeadYaw = if (packet.headYaw.isFinite()) packet.headYaw.coerceIn(-60f, 60f) else 0f
        targetHeadRoll = if (packet.headRoll.isFinite()) packet.headRoll.coerceIn(-45f, 45f) else 0f
        smileLevel = packet.mouthSmile.coerceIn(0f, 1f)
        peerRigRotations = MotionRetargeter.rigRotations(packet)
    }

    /** Mouth opening from the peer's tracked face (0..1). */
    fun setPeerMouthOpen(open: Float) {
        peerMouthOpen = if (open.isFinite()) open.coerceIn(0f, 1f) else 0f
    }

    fun setPresence(yaw: Float, roll: Float, smile: Float) {
        targetHeadYaw = if (yaw.isFinite()) yaw.coerceIn(-35f, 35f) else 0f
        targetHeadRoll = if (roll.isFinite()) roll.coerceIn(-35f, 35f) else 0f
        smileLevel = if (smile.isFinite()) smile.coerceIn(0f, 1f) else 0f
    }

    /** Full-body conversational motion targets for the scanned 3D human. */
    fun setScanMotion(motion: ScanMotion?) {
        val m = motion ?: ScanMotion()
        targetHeadYaw = if (m.headYaw.isFinite()) m.headYaw.coerceIn(-35f, 35f) else 0f
        targetHeadPitch = if (m.headPitch.isFinite()) m.headPitch.coerceIn(-25f, 25f) else 0f
        targetHeadRoll = if (m.headRoll.isFinite()) m.headRoll.coerceIn(-25f, 25f) else 0f
        targetTorsoPitch = if (m.torsoPitch.isFinite()) m.torsoPitch.coerceIn(-12f, 12f) else 0f
        targetTorsoYaw = if (m.torsoYaw.isFinite()) m.torsoYaw.coerceIn(-18f, 18f) else 0f
        targetLeftArmLift = if (m.leftArmLift.isFinite()) m.leftArmLift.coerceIn(0f, 1f) else 0f
        targetRightArmLift = if (m.rightArmLift.isFinite()) m.rightArmLift.coerceIn(0f, 1f) else 0f
        targetLeftElbowBend = if (m.leftElbowBend.isFinite()) m.leftElbowBend.coerceIn(0f, 1f) else 0f
        targetRightElbowBend = if (m.rightElbowBend.isFinite()) m.rightElbowBend.coerceIn(0f, 1f) else 0f
        smileLevel = if (m.smile.isFinite()) m.smile.coerceIn(0f, 1f) else 0f
        targetBreathRate = if (m.breathRate.isFinite()) m.breathRate.coerceIn(0.6f, 1.8f) else 1f
    }

    /** Background palette index (cycled by the Background call button). */
    @Volatile var backgroundStyle: Int = 0

    /** Orbit state (radians for yaw/pitch, world units for distance). */
    @Volatile var yaw: Float = 0f

    @Volatile var pitch: Float = 0.12f

    @Volatile var distance: Float = DEFAULT_DISTANCE

    @Volatile private var pendingModel: GlbParser.Model? = null
    @Volatile private var modelDirty = false
    @Volatile var hasRealModel: Boolean = false

    /** Opaque, lit rendering (persona body or a real scanned person). */
    @Volatile
    var realisticMode: Boolean = false
        private set

    private var solidProgram = 0

    // ---- photogrammetry scan (indexed + textured) --------------------------
    private var scanProgram = 0
    // Written from the UI/worker thread, read on the GL thread: both need
    // @Volatile, otherwise a scan can sit "pending" forever on some CPUs.
    @Volatile
    private var scanPending: GlbParser.ScanMesh? = null
    @Volatile
    private var scanDirty = false
    @Volatile
    private var scanMesh: GlbParser.ScanMesh? = null
    private var scanVertexBuffer: FloatBuffer? = null
    private var scanIndexBuffer: ShortBuffer? = null
    private var scanIndexCount = 0
    private var scanTexture = 0
    private val scanFix = FloatArray(16)
    private var scanHeadStart = 1.485f
    private var scanWaistY = 0.98f
    private var scanJawPivotY = 1.565f
    private var scanJawZ = 0.045f
    private var scanJawFrontZ = 0.068f

    private val HOLOGRAM_VERTEX = """
        attribute vec3 aPos;
        attribute vec3 aNormal;
        attribute vec4 aColor;
        uniform mat4 uMVP;
        uniform mat4 uMV;
        uniform mat3 uNormalMat;
        uniform float uMinY;
        uniform float uInvHeight;
        varying highp vec3 vNormal;
        varying highp vec3 vViewPos;
        varying highp float vH;
        varying highp vec4 vColor;
        void main() {
            vec4 viewPos = uMV * vec4(aPos, 1.0);
            vViewPos = viewPos.xyz;
            vNormal = uNormalMat * aNormal;
            vColor = aColor;
            vH = clamp((aPos.y - uMinY) * uInvHeight, 0.0, 1.0);
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """

    @Volatile private var lastTouchTime = System.currentTimeMillis()

    // Peer facial presence (Phase B2) — targets written from the UI/reader
    // thread, smoothed here on the GL thread each frame.
    /**
     * Mouth opening measured on the peer's face (MediaPipe jawOpen blendshape,
     * 0..1) and delivered inside the motion packet. It drives the jaw of the
     * mesh/scan stages; for the real-video stage the lips are already real.
     */
    @Volatile private var peerMouthOpen = 0f

    /**
     * The peer's tracked skeleton, already converted to per-joint quaternions
     * (see MotionRetargeter.rigRotations). Computed once per packet on the
     * calling thread so the GL thread only reads it.
     */
    @Volatile private var peerRigRotations: Map<String, FloatArray>? = null

    @Volatile private var targetHeadYaw = 0f
    @Volatile private var targetHeadPitch = 0f
    @Volatile private var targetHeadRoll = 0f
    @Volatile private var targetTorsoPitch = 0f
    @Volatile private var targetTorsoYaw = 0f
    @Volatile private var targetLeftArmLift = 0f
    @Volatile private var targetRightArmLift = 0f
    @Volatile private var targetLeftElbowBend = 0f
    @Volatile private var targetRightElbowBend = 0f
    @Volatile private var targetBreathRate = 1f
    @Volatile private var smileLevel = 0f
    private var headYaw = 0f
    private var headPitch = 0f
    private var headRoll = 0f
    private var torsoPitch = 0f
    private var torsoYaw = 0f
    private var leftArmLift = 0f
    private var rightArmLift = 0f
    private var leftElbowBend = 0f
    private var rightElbowBend = 0f
    private var smoothSmile = 0f
    private var breathPhase = 0f

    /** View mode presets (camera framing). */
    fun setViewMode(mode: ViewMode) {
        val preset = when (mode) {
            ViewMode.FULL_BODY -> Framing(0.88f, 3.35f)
            ViewMode.HALF_BODY -> Framing(1.26f, 1.92f)
            ViewMode.HEAD_ONLY -> Framing(1.56f, 1.05f)
        }
        targetY = preset.targetY
        targetDistance = preset.distance
        if (!hasInitializedFraming) {
            currentTargetY = preset.targetY
            distance = preset.distance
            hasInitializedFraming = true
        }
    }

    private var currentTargetY = 0.88f
    private var hasInitializedFraming = false

    fun setOrbit(yawDegrees: Float, pitchDegrees: Float, dist: Float) {
        yaw = Math.toRadians(yawDegrees.toDouble()).toFloat()
        pitch = Math.toRadians(pitchDegrees.toDouble()).toFloat().coerceIn(-0.35f, 1.1f)
        distance = dist.coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        targetDistance = distance
        touch()
    }

    fun orbitBy(yawDegreesDelta: Float, pitchDegreesDelta: Float) {
        yaw += Math.toRadians(yawDegreesDelta.toDouble()).toFloat()
        pitch = (pitch + Math.toRadians(pitchDegreesDelta.toDouble()).toFloat()).coerceIn(-0.35f, 1.1f)
        touch()
    }

    /** Pinch zoom helper: pass the inverse of the scale factor. */
    fun adjustDistance(scaleInverse: Float) {
        targetDistance = (targetDistance * scaleInverse).coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        touch()
    }

    fun touch() {
        lastTouchTime = System.currentTimeMillis()
    }

    /**
     * Swap the avatar mesh. Pass `null` to (re)load the procedural fallback
     * humanoid — the hologram NEVER shows a broken experience.
     */
    /**
     * Shows one of the built-in AI companions as a REAL human body.
     *
     * The AI screen used to fall back to box people, which on a phone reads as
     * "a blue beam with nothing in it". This builds the rigged humanoid for the
     * chosen persona (NOVA / ATLAS / LUMI) with its own build, skin, hair and
     * clothes, and the existing rig pass animates head yaw, jaw and breathing.
     */
    fun setPersona(personaId: String?) {
        val look = PersonaHumanoid.look(personaId)
        // A companion is a PERSON, not a projection: render the body with the
        // opaque, lit shader instead of the additive hologram one, otherwise
        // skin and clothes are washed out into a blue ghost.
        setModel(PersonaHumanoid.build(look))
        realisticMode = true
        personaIdActive = look.id
    }

    /** Which companion body is on the stage (null = generic model/GLB). */
    var personaIdActive: String? = null
        private set

    /**
     * Put a real scanned person (textured, indexed) on the stage.
     * Null removes it and returns to the procedural body / GLB avatar.
     */
    fun setScan(scan: GlbParser.ScanMesh?) {
        scanPending = scan
        scanDirty = true
        realisticMode = scan != null
        if (scan != null) personaIdActive = null
    }

    /** True when a scan is currently uploaded and drawable. */
    val hasScan: Boolean get() = scanMesh != null

    fun setModel(model: GlbParser.Model?) {
        // A raw GLB keeps the hologram look; only personas switch to solid.
        // A scan and a rigged model are different stages: the newest call wins,
        // otherwise switching companion while a scan is loaded looks broken.
        if (scanMesh != null || scanPending != null) {
            scanPending = null
            scanMesh = null
            scanDirty = true
        }
        realisticMode = false
        pendingModel = model ?: GlbParser.buildFallbackHumanoid()
        hasRealModel = model != null
        modelDirty = true
    }

    // ------------------------------------------------------------------
    // GL state
    // ------------------------------------------------------------------

    /** False when the driver rejected a shader program — draw nothing, never crash. */
    @Volatile private var glReady = false

    /** Human-readable reason for a rejected program (shown in the UI, logged). */
    @Volatile
    var glFailure: String? = null
        private set

    /** True when the 3D stage is actually drawing (used by the UI to be honest). */
    val isStageDrawable: Boolean get() = glReady
    private var bgProgram = -1
    private var glowProgram = -1
    private var particleProgram = -1
    private var hologramProgram = -1
    private var personProgram = -1
    private var personTexture = -1

    // Phase C — live segmented person (Holographic Presence). The bitmap is
    // replaced about 5 fps by LivePersonSegmenter and uploaded to the GL texture
    // on the render thread; while active it REPLACES the 3D avatar mesh so
    // the stage shows the peer's real body as a glowing hologram.
    @Volatile
    private var personBitmap: Bitmap? = null

    @Volatile
    private var personDirty = false

    @Volatile
    private var personActive = false

    /**
     * PHOTOREAL presence: the peer's real cut-out is drawn as a person standing
     * in the room (natural colours, soft edge, contact shadow), NOT as a blue
     * hologram. The hologram pass stays available for the 3D-avatar stage.
     */
    @Volatile
    var photorealPerson: Boolean = true

    private var photorealFrame = false

    private val studioWallTop = floatArrayOf(0.105f, 0.115f, 0.135f)
    private val studioWallBottom = floatArrayOf(0.200f, 0.212f, 0.240f)

    private var personRealProgram = 0
    private var shadowProgram = 0
    private var shadowBuffer: FloatBuffer? = null

    @Volatile
    private var personSourceAspect = 0.5625f

    // "Emerges from the phone screen" entrance: time of the first cut-out
    // arrival drives a 0→1 progress that lifts the person out of the
    // projection base with a brightness burst (replayed on reconnection).
    @Volatile
    private var personFirstTsNanos = 0L

    private var personQuadBuffer: FloatBuffer? = null

    // A2 — REAL DEPTH. A MiDaS depth map arrives from the app layer and is
    // uploaded as a texture; the person quad becomes a subdivided mesh whose
    // vertices are pushed towards the viewer by that depth, so the figure has
    // geometry instead of a flat billboard.
    @Volatile
    private var personDepthBitmap: Bitmap? = null

    @Volatile
    private var personDepthDirty = false

    private var depthTexture = -1

    private var depthUploadedWidth = 0
    private var depthUploadedHeight = 0

    /** How the depth map is applied: "mesh" (vertex displacement), "parallax" or "off". */
    @Volatile
    var depthRenderMode: String = "off"
        private set

    /** Vertex texture units available on this GPU (0 → no vertex displacement). */
    private var vertexTextureUnits = 0

    private var personGridSegmentsX = 0
    private var personGridSegmentsY = 0
    private var personGridVertexCount = 0

    /** Aspect the cached person quad was built for (-1 = none yet). */
    private var personQuadAspect = -1f

    /** World height of the cached person quad. */
    private var personQuadHeight = -1f

    /** Perspective floor grid under the projection base (pos3 + alpha). */
    private var gridBuffer: FloatBuffer? = null
    private var gridVertexCount = 0

    private var bgQuadBuffer: FloatBuffer? = null
    private var ringBuffer: FloatBuffer? = null
    private var coneBuffer: FloatBuffer? = null
    private var particleSeedBuffer: FloatBuffer? = null
    private var particleSizeBuffer: FloatBuffer? = null
    private var modelBuffer: FloatBuffer? = null
    private var activeModel: GlbParser.Model? = null
    private var modelVertexData = FloatArray(0)
    private var modelVertexCount = 0

    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val viewProjection = FloatArray(16)
    private val modelFix = FloatArray(16)
    private val modelRotate = FloatArray(16)
    private val model = FloatArray(16)
    private val modelView = FloatArray(16)
    private val mvp = FloatArray(16)
    private val normalMat = FloatArray(9)

    private var targetY = 0.85f
    private var targetDistance = DEFAULT_DISTANCE
    private var modelScale = 1f
    private var aspect = 1f
    private var timeSeconds = 0f
    private var lastFrameTime = System.nanoTime()
    private var lastDrawNanos = 0L

    private var ringColor: FloatArray = PALETTES[0].accent
    private var coneColor: FloatArray = PALETTES[0].accent
    private var bgColorTop: FloatArray = PALETTES[0].top
    private var bgColorBottom: FloatArray = PALETTES[0].bottom
    private var glowColor: FloatArray = PALETTES[0].accent

    // Model tint (slightly different from the base glow so the figure pops).
    private val colorLow = FloatArray(3)
    private val colorHigh = FloatArray(3)
    private val rimColor = FloatArray(3)

    private data class Framing(val targetY: Float, val distance: Float)
    private data class Palette(val top: FloatArray, val bottom: FloatArray, val accent: FloatArray)

    companion object {
        private const val TARGET_HEIGHT = 1.8f
        private const val DEFAULT_DISTANCE = 2.05f
        private const val MIN_DISTANCE = 1.0f
        private const val MAX_DISTANCE = 5.0f

        /** Widest the live-person hologram may get, so wide crops stay human-sized. */
        private const val PERSON_MAX_WIDTH = 1.15f
        private const val PARTICLE_COUNT = 90

        // Same visual identity as HolocallColors (#397BFF blue / #875BFF purple).
        private val PALETTES = arrayOf(
            Palette(floatArrayOf(0.043f, 0.066f, 0.125f), floatArrayOf(0.118f, 0.106f, 0.294f), floatArrayOf(0.224f, 0.482f, 1.0f)),
            Palette(floatArrayOf(0.020f, 0.039f, 0.078f), floatArrayOf(0.063f, 0.149f, 0.231f), floatArrayOf(0.0f, 0.898f, 1.0f)),
            Palette(floatArrayOf(0.078f, 0.043f, 0.133f), floatArrayOf(0.165f, 0.071f, 0.251f), floatArrayOf(0.698f, 0.420f, 1.0f)),
        )
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        // Shader setup must never take the call down: a driver that rejects a
        // program (older GPUs, odd precision rules) leaves the stage empty
        // instead of throwing on the GL thread and killing the app.
        // Every program is linked on its own. A driver that rejects one of them
        // (strict precision rules, no vertex texture units, …) must NOT blank
        // the whole stage — the remaining layers keep rendering, and the AI /
        // peer avatar never turns into a black box.
        glFailure = null
        // A2: can this GPU sample a texture inside the vertex shader? That is
        // what turns the depth map into real geometry (Mali-400-era GPUs have
        // 0 vertex texture units → the flat person shader is used instead).
        run {
            val units = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS, units, 0)
            vertexTextureUnits = units[0]
        }
        bgProgram = tryLink("background", BG_VERTEX, BG_FRAGMENT)
        glowProgram = tryLink("glow", GLOW_VERTEX, GLOW_FRAGMENT)
        particleProgram = tryLink("particles", PARTICLE_VERTEX, PARTICLE_FRAGMENT)
        hologramProgram = tryLink("hologram", HOLOGRAM_VERTEX, HOLOGRAM_FRAGMENT)
        solidProgram = tryLink("solid", SOLID_VERTEX, SOLID_FRAGMENT)
        scanProgram = tryLink("scan", SCAN_VERTEX, SCAN_FRAGMENT)
        personRealProgram = tryLink("person-real", PERSON_REAL_VERTEX, PERSON_REAL_FRAGMENT)
        shadowProgram = tryLink("shadow", SHADOW_VERTEX, SHADOW_FRAGMENT)
        // The flat person shader works everywhere; the depth variant needs
        // vertex texture fetch, so it is the one allowed to fail.
        personProgram = if (vertexTextureUnits > 0) {
            tryLink("person-depth", PERSON_VERTEX, PERSON_FRAGMENT)
                .takeIf { it > 0 }
                ?: tryLink("person-flat", PERSON_VERTEX_FLAT, PERSON_FRAGMENT)
                .also { if (it > 0) depthRenderMode = "off" }
        } else {
            tryLink("person-flat", PERSON_VERTEX_FLAT, PERSON_FRAGMENT)
        }
        val essentialsLinked = bgProgram > 0 && hologramProgram > 0
        // Surface recreation invalidates GL objects — force a texture re-upload.
        personTexture = -1
        personDirty = true

        bgQuadBuffer = floatBufferOf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f, 1f))
        ringBuffer = floatBufferOf(buildRing(64))
        val grid = buildFloorGrid()
        gridBuffer = floatBufferOf(grid)
        gridVertexCount = grid.size / 4
        coneBuffer = floatBufferOf(buildCone(48))
        val seeds = buildParticles(90)
        particleSeedBuffer = floatBufferOf(seeds.first)
        particleSizeBuffer = floatBufferOf(seeds.second)

        depthTexture = -1
        personDepthDirty = true

        modelDirty = true
        // The stage is drawable as long as the background + avatar programs
        // exist; optional layers simply skip themselves.
        glReady = essentialsLinked
        if (!essentialsLinked) {
            android.util.Log.e("HologramRenderer", "GL stage disabled: $glFailure")
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aspect = if (height > 0) width.toFloat() / height.toFloat() else 1f
        Matrix.perspectiveM(projection, 0, 32f, aspect, 0.05f, 60f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        // Frame pacing cap (~30fps): full-tilt 60fps rendering overheats
        // low-end devices and drains battery. The scene is slow-moving
        // (orbit + shimmer) so 30fps is visually indistinguishable here.
        if (now - lastDrawNanos < 32_000_000L) return
        lastDrawNanos = now
        // A rejected shader program leaves the stage blank instead of throwing
        // on the GL thread (which would crash the whole call).
        if (!glReady) {
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            return
        }
        val dt = ((now - lastFrameTime) / 1_000_000_000f).coerceIn(0f, 0.1f)
        lastFrameTime = now
        timeSeconds += dt

        // Apply a pending model swap on the GL thread.
        if (modelDirty) {
            pendingModel?.let { applyModel(it) }
            modelDirty = false
        }
        if (scanDirty) {
            applyScan(scanPending)
            scanDirty = false
        }

        // Idle auto-rotation (only after a few seconds without touch).
        if (autoRotate && System.currentTimeMillis() - lastTouchTime > 3_000) {
            yaw += dt * 0.22f
        }
        // Smooth camera zoom & framing height.
        val camK = (dt * 6f).coerceIn(0f, 1f)
        distance += (targetDistance - distance) * camK
        currentTargetY += (targetY - currentTargetY) * camK

        // Smooth full-body & facial presence on the GL thread so transitions
        // between listening, thinking, greeting, and explaining feel organic.
        val headK = (dt * 7.5f).coerceIn(0f, 1f)
        val bodyK = (dt * 4.5f).coerceIn(0f, 1f)
        headYaw += (targetHeadYaw - headYaw) * headK
        headPitch += (targetHeadPitch - headPitch) * headK
        headRoll += (targetHeadRoll - headRoll) * headK
        torsoPitch += (targetTorsoPitch - torsoPitch) * bodyK
        torsoYaw += (targetTorsoYaw - torsoYaw) * bodyK
        leftArmLift += (targetLeftArmLift - leftArmLift) * bodyK
        rightArmLift += (targetRightArmLift - rightArmLift) * bodyK
        leftElbowBend += (targetLeftElbowBend - leftElbowBend) * headK
        rightElbowBend += (targetRightElbowBend - rightElbowBend) * headK
        smoothSmile += (smileLevel - smoothSmile) * headK
        breathPhase += dt * 1.45f * targetBreathRate

        // Palette (apply instantly when cycled).
        val palette = PALETTES[backgroundStyle.coerceIn(0, PALETTES.size - 1)]
        bgColorTop = palette.top
        bgColorBottom = palette.bottom
        glowColor = palette.accent
        ringColor = palette.accent
        coneColor = palette.accent
        colorLow[0] = palette.accent[0] * 0.55f + 0.04f
        colorLow[1] = palette.accent[1] * 0.55f + 0.06f
        colorLow[2] = palette.accent[2] * 0.55f + 0.14f
        colorHigh[0] = palette.accent[0] * 0.85f + 0.15f
        colorHigh[1] = palette.accent[1] * 0.85f + 0.17f
        colorHigh[2] = palette.accent[2] * 0.85f + 0.22f
        rimColor[0] = palette.accent[0] * 0.9f + 0.25f
        rimColor[1] = palette.accent[1] * 0.9f + 0.28f
        rimColor[2] = palette.accent[2] * 0.9f + 0.30f

        // Camera (spherical orbit around the model).
        val cosPitch = cos(pitch)
        val eyeX = sin(yaw) * cosPitch * distance
        val eyeY = currentTargetY + sin(pitch) * distance * 0.6f + 0.04f
        val eyeZ = cos(yaw) * cosPitch * distance
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, 0f, currentTargetY, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)

        // A photoreal person (live camera cut-out OR bundled real human scan)
        // stands in a clean studio room — switch off the sci-fi blue projection
        // cone, floor grid, base ring and particles BEFORE drawing the backdrop.
        val photorealNow = personActive && photorealPerson && personRealProgram > 0
        val scanRealNow = !personActive && scanMesh != null && scanProgram > 0 && photorealPerson
        photorealFrame = photorealNow || scanRealNow

        val clearCol = if (photorealFrame) studioWallTop else bgColorTop
        GLES20.glClearColor(clearCol[0] * 0.5f, clearCol[1] * 0.5f, clearCol[2] * 0.5f, 1f)
        // Depth is cleared too (mask on) so the opaque body of this frame can be
        // sorted against itself instead of painting over its own back faces.
        GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glDepthMask(false)

        // ---- 1) Background (no blending — fully replaces the clear color) --
        GLES20.glDisable(GLES20.GL_BLEND)
        drawBackground()
        GLES20.glEnable(GLES20.GL_BLEND)

        if (!photorealFrame) {
            // ---- 2/3/4) Floor grid, base ring, light cone, particles --------
            drawGlow(gridBuffer, gridVertexCount, ringColor, 0.34f, viewProjection)
            drawGlow(ringBuffer, 384, ringColor, 0.85f, viewProjection)
            Matrix.setIdentityM(modelRotate, 0)
            Matrix.rotateM(modelRotate, 0, timeSeconds * 12f, 0f, 1f, 0f)
            Matrix.multiplyMM(mvp, 0, viewProjection, 0, modelRotate, 0)
            drawGlow(coneBuffer, 288, coneColor, 1.0f, mvp)
            if (effectsEnabled) drawParticles()
        }

        // ---- 5) Holographic Presence: live person beats the 3D avatar ------
        // When segmentation is active the peer's REAL body (background
        // removed) is projected as a glowing hologram; otherwise the GLB /
        // procedural avatar hologram renders as before.
        if (personDirty) uploadPersonTexture()
        if (personDepthDirty) uploadDepthTexture()
        if (photorealNow) {
            drawPersonShadow()
            drawPersonPhotoreal()
        } else if (personActive && personTexture > 0 && personProgram > 0) {
            drawPersonQuad()
        } else if (scanMesh != null && scanProgram > 0) {
            if (scanRealNow) drawScanShadow()
            drawScan()
        } else {
            drawModel()
        }
    }

    // ------------------------------------------------------------------
    // Live person (Holographic Presence, Phase C)
    // ------------------------------------------------------------------

    /** Feed the latest segmentation cut-out (null = fall back to the avatar). */
    fun setLivePerson(bitmap: Bitmap?, sourceAspect: Float) {
        if (bitmap === personBitmap && sourceAspect == personSourceAspect) return
        personBitmap = bitmap
        personActive = bitmap != null
        if (bitmap != null && sourceAspect > 0.05f) personSourceAspect = sourceAspect
        if (bitmap != null && personFirstTsNanos == 0L) personFirstTsNanos = System.nanoTime()
        if (bitmap == null) personFirstTsNanos = 0L
        personDirty = true
    }

    /**
     * A2 — feed the REAL depth map of the peer's cut-out (MiDaS Small, on-device).
     *
     * [bitmap] is a grayscale depth map in the same orientation as the cut-out:
     * bright = near. Passing null disables the depth mesh and the stage falls
     * back to the flat hologram shader.
     */
    fun setPersonDepth(bitmap: Bitmap?) {
        if (bitmap === personDepthBitmap) return
        if (bitmap != null && (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0)) return
        personDepthBitmap = bitmap
        personDepthDirty = true
        if (bitmap == null) depthRenderMode = "off"
    }

    /** Entrance progress: 0 = inside the base, 1 = fully risen (≈1.4 s). */
    private fun emergenceProgress(): Float {
        if (personFirstTsNanos == 0L) return 1f
        val elapsed = (System.nanoTime() - personFirstTsNanos) / 1.4e9f
        val p = elapsed.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p) // smoothstep
    }

    /** GL-thread upload of the latest depth map (grayscale) into its texture. */
    private fun uploadDepthTexture() {
        personDepthDirty = false
        val bmp = personDepthBitmap
        if (bmp == null || bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) {
            personDepthBitmap = null
            depthRenderMode = "off"
            return
        }
        if (depthTexture <= 0) {
            val handle = IntArray(1)
            GLES20.glGenTextures(1, handle, 0)
            depthTexture = handle[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
        try {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            depthUploadedWidth = bmp.width
            depthUploadedHeight = bmp.height
            depthRenderMode = if (vertexTextureUnits > 0) "mesh" else "parallax"
        } catch (t: Throwable) {
            Timber.w(t, "Depth texture upload failed")
            depthRenderMode = "off"
            personDepthBitmap = null
        }
    }

    /** GL-thread upload of the latest cut-out into the person texture. */
    private fun uploadPersonTexture() {
        personDirty = false
        val bmp = personBitmap
        if (bmp == null || bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) {
            personActive = false
            return
        }
        if (personTexture == -1) {
            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            personTexture = tex[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, personTexture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, personTexture)
        try {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        } catch (t: Throwable) {
            Timber.w(t, "Person texture upload failed")
            personActive = false
        }
    }

    /**
     * Volumetric live-person stage.
     *
     * The cut-out is a flat bitmap, so the depth is built the way a real
     * hologram projector does it: a sharp core pass plus two dimmed ghost
     * slices behind/in front of it, a floor reflection and a silhouette rim.
     * Together with the cone taper and the peer's live head yaw this reads as
     * a standing 3D person above the projection base — using the peer's REAL
     * face/body colours, not a stylised avatar.
     */
    /**
     * Build (or reuse) the subdivided quad the peer cut-out is mapped onto.
     *
     * BOTH render paths need it: the hologram pass and the photoreal pass. It
     * used to be built inside the hologram drawer only, so the photoreal stage
     * had no geometry at all and the person never appeared.
     * Returns the world height of the figure (0 = nothing to draw).
     */
    private fun ensurePersonQuad(): Float {
        if (personSourceAspect <= 0.05f) return 0f
        val srcAspect = personSourceAspect.coerceIn(0.30f, 2.40f)
        // A tightly cropped full body is tall and narrow; a head-and-shoulders
        // crop is wide. Fit BOTH inside the stage so the figure never becomes a
        // stretched banner, and keep its feet on the projection base.
        val quadH = minOf(TARGET_HEIGHT, PERSON_MAX_WIDTH / srcAspect)
        if (personQuadBuffer == null ||
            personQuadAspect != srcAspect ||
            personQuadHeight != quadH
        ) {
            val quadW = quadH * srcAspect
            // A subdivided mesh is what makes the MiDaS depth visible as real
            // geometry: 36x52 cells ≈ 3.7k triangles, ~220 KB of vertex data,
            // built once per aspect change.
            val segmentsX = 36
            val segmentsY = 52
            val vertices = ArrayList<Float>(segmentsX * segmentsY * 6 * 5)
            for (cellY in 0 until segmentsY) {
                for (cellX in 0 until segmentsX) {
                    val x0 = -quadW / 2f + quadW * cellX / segmentsX
                    val x1 = -quadW / 2f + quadW * (cellX + 1) / segmentsX
                    val y0 = quadH * cellY / segmentsY
                    val y1 = quadH * (cellY + 1) / segmentsY
                    val u0 = cellX.toFloat() / segmentsX
                    val u1 = (cellX + 1).toFloat() / segmentsX
                    // Texture v is flipped: v = 0 at the top of the image.
                    val v0 = 1f - cellY.toFloat() / segmentsY
                    val v1 = 1f - (cellY + 1).toFloat() / segmentsY
                    vertices.add(x0); vertices.add(y0); vertices.add(0f); vertices.add(u0); vertices.add(v0)
                    vertices.add(x1); vertices.add(y0); vertices.add(0f); vertices.add(u1); vertices.add(v0)
                    vertices.add(x0); vertices.add(y1); vertices.add(0f); vertices.add(u0); vertices.add(v1)
                    vertices.add(x1); vertices.add(y0); vertices.add(0f); vertices.add(u1); vertices.add(v0)
                    vertices.add(x1); vertices.add(y1); vertices.add(0f); vertices.add(u1); vertices.add(v1)
                    vertices.add(x0); vertices.add(y1); vertices.add(0f); vertices.add(u0); vertices.add(v1)
                }
            }
            val array = FloatArray(vertices.size)
            for (index in vertices.indices) array[index] = vertices[index]
            personQuadBuffer = floatBufferOf(array)
            personGridVertexCount = array.size / 5
            personGridSegmentsX = segmentsX
            personGridSegmentsY = segmentsY
            personQuadAspect = srcAspect
            personQuadHeight = quadH
        }

        return quadH
    }

    private fun drawPersonQuad() {
        if (personTexture <= 0 || personProgram <= 0) return
        val bmp = personBitmap ?: return
        val bmpW = bmp.width
        val bmpH = bmp.height
        if (bmpW <= 0 || bmpH <= 0) return

        val quadH = ensurePersonQuad()
        if (quadH <= 0f) return

        GLES20.glUseProgram(personProgram)
        personQuadBuffer?.let { buf ->
            val posLoc = attribute(personProgram, "aPos")
            buf.position(0)
            GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 20, buf)
            GLES20.glEnableVertexAttribArray(posLoc)
            val uvLoc = attribute(personProgram, "aUV")
            buf.position(3)
            GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 20, buf)
            GLES20.glEnableVertexAttribArray(uvLoc)
        }
        GLES20.glUniformMatrix4fv(uniform(personProgram, "uMVP"), 1, false, viewProjection, 0)
        GLES20.glUniform1f(uniform(personProgram, "uTime"), timeSeconds)
        GLES20.glUniform1f(uniform(personProgram, "uTimeV"), timeSeconds)
        GLES20.glUniform1f(uniform(personProgram, "uSpeaking"), speakingLevel)
        GLES20.glUniform1f(uniform(personProgram, "uEmergence"), emergenceProgress())
        GLES20.glUniform3f(uniform(personProgram, "uTint"), glowColor[0], glowColor[1], glowColor[2])
        GLES20.glUniform2f(uniform(personProgram, "uTexel"), 1f / bmpW, 1f / bmpH)
        GLES20.glUniform1f(uniform(personProgram, "uQuadH"), quadH)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, personTexture)
        GLES20.glUniform1i(uniform(personProgram, "uTex"), 0)

        // A2: depth texture on unit 1. uDepthOn is 1 only when a real depth map
        // has been uploaded AND the GPU can displace vertices with it.
        val depthActive = depthTexture > 0 &&
            personDepthBitmap != null &&
            vertexTextureUnits > 0 &&
            depthUploadedWidth > 0
        GLES20.glUniform1f(uniform(personProgram, "uDepthOn"), if (depthActive) 1f else 0f)
        GLES20.glUniform1f(uniform(personProgram, "uDepthStrength"), 0.22f)
        GLES20.glUniform1i(uniform(personProgram, "uDepthTex"), 1)
        if (depthTexture > 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
        }
        depthRenderMode = when {
            !depthActive -> "off"
            else -> "mesh"
        }

        // 1) floor reflection under the projection base
        drawPersonPass(sliceZ = 0f, alphaScale = 0.55f, taper = 0.10f, lean = 0f, reflect = true)
        // 2) back ghost slice — the volume behind the body
        drawPersonPass(sliceZ = -0.09f, alphaScale = 0.34f, taper = 0.13f, lean = 0.16f, reflect = false)
        // 3) front ghost slice — light scattered towards the viewer
        drawPersonPass(sliceZ = 0.08f, alphaScale = 0.30f, taper = 0.07f, lean = 0.08f, reflect = false)
        // 4) core pass — the peer's actual frame, sharpest and brightest
        drawPersonPass(sliceZ = 0f, alphaScale = 1.0f, taper = 0.10f, lean = 0.12f, reflect = false)
    }

    private fun drawPersonPass(
        sliceZ: Float,
        alphaScale: Float,
        taper: Float,
        lean: Float,
        reflect: Boolean,
    ) {
        GLES20.glUniform1f(uniform(personProgram, "uSliceZ"), sliceZ)
        GLES20.glUniform1f(uniform(personProgram, "uAlphaScale"), alphaScale)
        GLES20.glUniform1f(uniform(personProgram, "uTaper"), taper)
        GLES20.glUniform1f(uniform(personProgram, "uLean"), lean)
        GLES20.glUniform1f(uniform(personProgram, "uReflect"), if (reflect) 1f else 0f)
        // Live head yaw of the peer drives the parallax shear (degrees -> -1..1).
        GLES20.glUniform1f(uniform(personProgram, "uYaw"), (headYaw / 35f).coerceIn(-1f, 1f))
        // Ghost slices get a shallower depth so they still read as light haze.
        GLES20.glUniform1f(uniform(personProgram, "uDepthStrength"), if (alphaScale >= 1f) 0.22f else 0.09f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, personGridVertexCount)
        // Leave the active texture unit predictable for the next layer.
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    // ------------------------------------------------------------------
    // Layer draws
    // ------------------------------------------------------------------

    private fun drawBackground() {
        if (bgProgram <= 0) return
        GLES20.glUseProgram(bgProgram)
        bindQuad(bgProgram, "aPos", bgQuadBuffer, 2)
        // Behind a real person the room is a neutral wall, not a nebula:
        // coloured light behind a cut-out is exactly what makes it look fake.
        val top = if (photorealFrame) studioWallTop else bgColorTop
        val bottom = if (photorealFrame) studioWallBottom else bgColorBottom
        GLES20.glUniform3f(uniform(bgProgram, "uTop"), top[0], top[1], top[2])
        GLES20.glUniform3f(uniform(bgProgram, "uBottom"), bottom[0], bottom[1], bottom[2])
        GLES20.glUniform3f(uniform(bgProgram, "uGlow"), glowColor[0] * 0.25f, glowColor[1] * 0.25f, glowColor[2] * 0.25f)
        GLES20.glUniform1f(uniform(bgProgram, "uTime"), timeSeconds)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
    }

    private fun drawGlow(buffer: FloatBuffer?, vertexCount: Int, color: FloatArray, alpha: Float, mvpMatrix: FloatArray) {
        val buf = buffer ?: return
        if (glowProgram <= 0) return
        GLES20.glUseProgram(glowProgram)
        val posLoc = attribute(glowProgram, "aPos")
        val alphaLoc = attribute(glowProgram, "aAlpha")
        buf.position(0)
        GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 16, buf)
        GLES20.glEnableVertexAttribArray(posLoc)
        buf.position(3)
        GLES20.glVertexAttribPointer(alphaLoc, 1, GLES20.GL_FLOAT, false, 16, buf)
        GLES20.glEnableVertexAttribArray(alphaLoc)
        GLES20.glUniformMatrix4fv(uniform(glowProgram, "uMVP"), 1, false, mvpMatrix, 0)
        GLES20.glUniform3f(uniform(glowProgram, "uColor"), color[0], color[1], color[2])
        GLES20.glUniform1f(uniform(glowProgram, "uAlpha"), alpha)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
    }

    private fun drawParticles() {
        val seeds = particleSeedBuffer ?: return
        val sizes = particleSizeBuffer ?: return
        if (particleProgram <= 0) return
        GLES20.glUseProgram(particleProgram)
        val seedLoc = attribute(particleProgram, "aSeed")
        val sizeLoc = attribute(particleProgram, "aSize")
        seeds.position(0)
        GLES20.glVertexAttribPointer(seedLoc, 4, GLES20.GL_FLOAT, false, 0, seeds)
        GLES20.glEnableVertexAttribArray(seedLoc)
        sizes.position(0)
        GLES20.glVertexAttribPointer(sizeLoc, 1, GLES20.GL_FLOAT, false, 0, sizes)
        GLES20.glEnableVertexAttribArray(sizeLoc)
        Matrix.multiplyMM(mvp, 0, viewProjection, 0, modelRotate, 0)
        GLES20.glUniformMatrix4fv(uniform(particleProgram, "uMVP"), 1, false, mvp, 0)
        GLES20.glUniform1f(uniform(particleProgram, "uTime"), timeSeconds)
        GLES20.glUniform1f(uniform(particleProgram, "uHeight"), TARGET_HEIGHT)
        GLES20.glUniform1f(uniform(particleProgram, "uTopRadius"), 0.3f)
        GLES20.glUniform3f(uniform(particleProgram, "uColor"), glowColor[0], glowColor[1], glowColor[2])
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, PARTICLE_COUNT)
    }

    private fun drawModel() {
        val buf = modelBuffer ?: return
        val animatedModel = activeModel?.takeIf { it.rig != null }
        if (animatedModel != null && modelVertexData.isNotEmpty()) {
            GlbParser.writePoseInterleaved(
                animatedModel,
                timeSeconds,
                speakingLevel,
                headYaw,
                headRoll,
                modelVertexData,
                peerRigRotations,
            )
            buf.clear()
            buf.put(modelVertexData)
            buf.position(0)
        }
        GLES20.glUseProgram(hologramProgram)

        // Rigged meshes receive facial presence on their head joint in the CPU
        // pose. Keep the whole-body fallback response only for unrigged GLBs.
        val isRigged = activeModel?.rig != null
        Matrix.setIdentityM(modelRotate, 0)
        Matrix.rotateM(
            modelRotate,
            0,
            Math.toDegrees(yaw.toDouble()).toFloat() + if (isRigged) 0f else headYaw,
            0f,
            1f,
            0f,
        )
        if (!isRigged && kotlin.math.abs(headRoll) > 0.2f) {
            Matrix.rotateM(modelRotate, 0, headRoll, 0f, 0f, 1f)
        }
        Matrix.multiplyMM(model, 0, modelRotate, 0, modelFix, 0)
        Matrix.multiplyMM(modelView, 0, view, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, projection, 0, modelView, 0)
        // Normal matrix: upper-left 3x3 of modelView (rigid + uniform scale).
        normalMat[0] = modelView[0]; normalMat[1] = modelView[1]; normalMat[2] = modelView[2]
        normalMat[3] = modelView[4]; normalMat[4] = modelView[5]; normalMat[5] = modelView[6]
        normalMat[6] = modelView[8]; normalMat[7] = modelView[9]; normalMat[8] = modelView[10]

        val posLoc = attribute(hologramProgram, "aPos")
        val norLoc = attribute(hologramProgram, "aNormal")
        val colorLoc = attribute(hologramProgram, "aColor")
        buf.position(0)
        GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 40, buf)
        GLES20.glEnableVertexAttribArray(posLoc)
        buf.position(3)
        GLES20.glVertexAttribPointer(norLoc, 3, GLES20.GL_FLOAT, false, 40, buf)
        GLES20.glEnableVertexAttribArray(norLoc)
        buf.position(6)
        GLES20.glVertexAttribPointer(colorLoc, 4, GLES20.GL_FLOAT, false, 40, buf)
        GLES20.glEnableVertexAttribArray(colorLoc)

        GLES20.glUniformMatrix4fv(uniform(hologramProgram, "uMVP"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uniform(hologramProgram, "uMV"), 1, false, modelView, 0)
        GLES20.glUniformMatrix3fv(uniform(hologramProgram, "uNormalMat"), 1, false, normalMat, 0)
        GLES20.glUniform1f(uniform(hologramProgram, "uMinY"), 0f)
        GLES20.glUniform1f(uniform(hologramProgram, "uInvHeight"), 1f / TARGET_HEIGHT)
        GLES20.glUniform3f(uniform(hologramProgram, "uColorLow"), colorLow[0], colorLow[1], colorLow[2])
        GLES20.glUniform3f(uniform(hologramProgram, "uColorHigh"), colorHigh[0], colorHigh[1], colorHigh[2])
        GLES20.glUniform3f(uniform(hologramProgram, "uRimColor"), rimColor[0], rimColor[1], rimColor[2])
        GLES20.glUniform1f(uniform(hologramProgram, "uTime"), timeSeconds)
        GLES20.glUniform1f(uniform(hologramProgram, "uScanDensity"), 14f)
        GLES20.glUniform1f(uniform(hologramProgram, "uPulse"), (speakingLevel + smileLevel * 0.6f).coerceIn(0f, 1f))
        GLES20.glUniform1f(uniform(hologramProgram, "uSpeaking"), speakingLevel)
        GLES20.glUniform1f(uniform(hologramProgram, "uAlpha"), 1f)

        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)

        if (realisticMode && solidProgram > 0) {
            // Solid body: real depth testing + two-sided shading. Culling is
            // disabled because a mesh generated at runtime can contain faces
            // whose winding is not the one the GPU expects; with the depth
            // buffer the visible surface is still the nearest one.
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
            GLES20.glDepthMask(true)
            // Opaque pass: no additive blending, no depth mask tricks — the
            // body reads as skin/cloth under a key light instead of glow.
            val keyPos = attribute(solidProgram, "aPos")
            val keyNor = attribute(solidProgram, "aNormal")
            val keyCol = attribute(solidProgram, "aColor")
            GLES20.glUseProgram(solidProgram)
            buf.position(0)
            GLES20.glVertexAttribPointer(keyPos, 3, GLES20.GL_FLOAT, false, 40, buf)
            GLES20.glEnableVertexAttribArray(keyPos)
            buf.position(3)
            GLES20.glVertexAttribPointer(keyNor, 3, GLES20.GL_FLOAT, false, 40, buf)
            GLES20.glEnableVertexAttribArray(keyNor)
            buf.position(6)
            GLES20.glVertexAttribPointer(keyCol, 4, GLES20.GL_FLOAT, false, 40, buf)
            GLES20.glEnableVertexAttribArray(keyCol)
            GLES20.glUniformMatrix4fv(uniform(solidProgram, "uMVP"), 1, false, mvp, 0)
            GLES20.glUniformMatrix3fv(uniform(solidProgram, "uNormalMat"), 1, false, normalMat, 0)
            // Key light from the front-left of the viewer, matching the cone.
            GLES20.glUniform3f(uniform(solidProgram, "uKeyDir"), 0.35f, 0.62f, 0.70f)
            GLES20.glUniform1f(uniform(solidProgram, "uAmbient"), 0.34f)
            GLES20.glUniform1f(uniform(solidProgram, "uWarm"), 0.06f + 0.10f * smileLevel)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, modelVertexCount)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glDepthMask(false)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glUseProgram(hologramProgram)
        } else {
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, modelVertexCount)
        }
        GLES20.glDisable(GLES20.GL_CULL_FACE)
    }

    /**
     * Upload the scanned mesh, its indices and its base-colour texture.
     * Everything that can fail (bitmap decode, GL upload) is contained: on
     * failure the stage keeps drawing the procedural body instead of going
     * blank, and the reason is logged.
     */
    private fun applyScan(scan: GlbParser.ScanMesh?) {
        scanMesh = null
        if (scanIndexCount > 0) {
            scanIndexCount = 0
        }
        if (scan == null) return
        try {
            val vertexCount = scan.vertexCount
            val data = FloatArray(vertexCount * 8)
            var i = 0
            while (i < vertexCount) {
                data[i * 8] = scan.positions[i * 3]
                data[i * 8 + 1] = scan.positions[i * 3 + 1]
                data[i * 8 + 2] = scan.positions[i * 3 + 2]
                data[i * 8 + 3] = scan.normals[i * 3]
                data[i * 8 + 4] = scan.normals[i * 3 + 1]
                data[i * 8 + 5] = scan.normals[i * 3 + 2]
                data[i * 8 + 6] = scan.uvs[i * 2]
                data[i * 8 + 7] = scan.uvs[i * 2 + 1]
                i++
            }
            scanVertexBuffer = floatBufferOf(data)
            // GLES2 only guarantees 16-bit indices; the lite scan is emitted
            // below 65 535 vertices on purpose.
            val indices = ShortArray(scan.indices.size) { scan.indices[it].toShort() }
            val shortBuffer = ByteBuffer
                .allocateDirect(indices.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
            shortBuffer.put(indices)
            shortBuffer.position(0)
            scanIndexBuffer = shortBuffer
            scanIndexCount = indices.size

            val height = scan.height
            val scale = if (height > 1e-4f) TARGET_HEIGHT / height else 1f
            val translate = FloatArray(16)
            Matrix.setIdentityM(translate, 0)
            translate[12] = -(scan.bounds.maxX + scan.bounds.minX) * 0.5f
            translate[13] = -scan.minY
            translate[14] = -(scan.bounds.maxZ + scan.bounds.minZ) * 0.5f
            val scaleMat = FloatArray(16)
            Matrix.setIdentityM(scaleMat, 0)
            scaleMat[0] = scale; scaleMat[5] = scale; scaleMat[10] = scale
            Matrix.multiplyMM(scanFix, 0, scaleMat, 0, translate, 0)

            // Exact anatomical landmarks in the scan's own (metre) units:
            // neck at ~83.4%, waist at ~55%, mouth slit at ~87.9% of stature.
            val depth = (scan.bounds.maxZ - scan.bounds.minZ).coerceAtLeast(0.15f)
            scanHeadStart = scan.minY + height * 0.834f
            scanWaistY = scan.minY + height * 0.550f
            scanJawPivotY = scan.minY + height * 0.879f
            scanJawZ = scan.bounds.minZ + depth * 0.63f
            scanJawFrontZ = scan.bounds.minZ + depth * 0.70f

            scanTexture = uploadScanTexture(scan.baseColorImage)
            scanMesh = scan
            Timber.i(
                "Scan on stage: %d vertices, %d triangles, texture=%s",
                vertexCount, scan.triangleCount, scanTexture != 0,
            )
        } catch (error: Throwable) {
            Timber.e(error, "Scan upload failed — keeping the procedural body")
            scanMesh = null
            realisticMode = false
        }
    }

    /** Decode the base-colour JPEG/PNG (bounded) and upload it as a texture. */
    private fun uploadScanTexture(bytes: ByteArray?): Int {
        if (bytes == null || bytes.isEmpty()) return 0
        return try {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            while (largest / sample > 2048) sample *= 2
            val options = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?: return 0
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            if (ids[0] == 0) {
                bitmap.recycle()
                return 0
            }
            val isPot = (bitmap.width > 0 && (bitmap.width and (bitmap.width - 1)) == 0) &&
                (bitmap.height > 0 && (bitmap.height and (bitmap.height - 1)) == 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
            GLES20.glTexParameteri(
                GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MIN_FILTER,
                if (isPot) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR,
            )
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            val wrap = if (isPot) GLES20.GL_REPEAT else GLES20.GL_CLAMP_TO_EDGE
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
            android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            if (isPot) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            val error = GLES20.glGetError()
            bitmap.recycle()
            if (error != GLES20.GL_NO_ERROR) {
                Timber.w("Texture upload GL error 0x%x", error)
            }
            ids[0]
        } catch (error: Throwable) {
            Timber.e(error, "Scan texture decode failed")
            0
        }
    }

    /** Soft floor contact shadow directly under the scanned human's shoes. */
    private fun drawScanShadow() {
        if (shadowProgram <= 0) return
        val buf = shadowBuffer ?: buildShadowQuad().also { shadowBuffer = it }
        GLES20.glUseProgram(shadowProgram)
        val posLoc = attribute(shadowProgram, "aPos")
        buf.position(0)
        GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 20, buf)
        GLES20.glEnableVertexAttribArray(posLoc)
        val uvLoc = attribute(shadowProgram, "aUV")
        buf.position(3)
        GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 20, buf)
        GLES20.glEnableVertexAttribArray(uvLoc)
        Matrix.setIdentityM(modelRotate, 0)
        Matrix.translateM(modelRotate, 0, 0f, 0.004f, 0f)
        Matrix.scaleM(modelRotate, 0, 0.56f, 1f, 0.34f)
        Matrix.multiplyMM(mvp, 0, viewProjection, 0, modelRotate, 0)
        GLES20.glUniformMatrix4fv(uniform(shadowProgram, "uMVP"), 1, false, mvp, 0)
        GLES20.glUniform1f(uniform(shadowProgram, "uAlpha"), 0.50f)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
    }

    /** Draw the scanned person: textured, studio-lit, with full-body & speech motion. */
    private fun drawScan() {
        if (scanMesh == null) return
        val vb = scanVertexBuffer ?: return
        val ib = scanIndexBuffer ?: return
        if (scanIndexCount <= 0) return

        GLES20.glUseProgram(scanProgram)
        // Camera already orbits by `yaw`; keep the model stationary in world space
        // so the companion faces the user directly and touch-orbit feels natural.
        Matrix.multiplyMM(modelView, 0, view, 0, scanFix, 0)
        Matrix.multiplyMM(mvp, 0, projection, 0, modelView, 0)
        normalMat[0] = modelView[0]; normalMat[1] = modelView[1]; normalMat[2] = modelView[2]
        normalMat[3] = modelView[4]; normalMat[4] = modelView[5]; normalMat[5] = modelView[6]
        normalMat[6] = modelView[8]; normalMat[7] = modelView[9]; normalMat[8] = modelView[10]

        val posLoc = attribute(scanProgram, "aPos")
        val norLoc = attribute(scanProgram, "aNormal")
        val uvLoc = attribute(scanProgram, "aUV")
        vb.position(0)
        GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 32, vb)
        GLES20.glEnableVertexAttribArray(posLoc)
        vb.position(3)
        GLES20.glVertexAttribPointer(norLoc, 3, GLES20.GL_FLOAT, false, 32, vb)
        GLES20.glEnableVertexAttribArray(norLoc)
        vb.position(6)
        GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 32, vb)
        GLES20.glEnableVertexAttribArray(uvLoc)

        GLES20.glUniformMatrix4fv(uniform(scanProgram, "uMVP"), 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uniform(scanProgram, "uMV"), 1, false, modelView, 0)
        GLES20.glUniformMatrix3fv(uniform(scanProgram, "uNormalMat"), 1, false, normalMat, 0)

        val headYawRad = Math.toRadians(headYaw.toDouble()).toFloat()
        val headPitchRad = Math.toRadians(headPitch.toDouble()).toFloat()
        val headRollRad = Math.toRadians(headRoll.toDouble()).toFloat()
        val torsoPitchRad = Math.toRadians(torsoPitch.toDouble()).toFloat()
        val torsoYawRad = Math.toRadians(torsoYaw.toDouble()).toFloat()
        // Whichever is stronger: the real TTS audio envelope or tracked mouth open.
        val jaw = maxOf(speakingLevel.coerceIn(0f, 1f), peerMouthOpen)
        val jawRad = jaw * 0.24f

        GLES20.glUniform1f(uniform(scanProgram, "uHeadStart"), scanHeadStart)
        GLES20.glUniform1f(uniform(scanProgram, "uWaistY"), scanWaistY)
        GLES20.glUniform1f(uniform(scanProgram, "uHeadYaw"), headYawRad)
        GLES20.glUniform1f(uniform(scanProgram, "uHeadPitch"), headPitchRad)
        GLES20.glUniform1f(uniform(scanProgram, "uHeadRoll"), headRollRad)
        GLES20.glUniform1f(uniform(scanProgram, "uTorsoPitch"), torsoPitchRad)
        GLES20.glUniform1f(uniform(scanProgram, "uTorsoYaw"), torsoYawRad)
        GLES20.glUniform1f(uniform(scanProgram, "uLeftArmLift"), leftArmLift)
        GLES20.glUniform1f(uniform(scanProgram, "uRightArmLift"), rightArmLift)
        GLES20.glUniform1f(uniform(scanProgram, "uLeftElbowBend"), leftElbowBend)
        GLES20.glUniform1f(uniform(scanProgram, "uRightElbowBend"), rightElbowBend)
        GLES20.glUniform1f(uniform(scanProgram, "uBreath"), kotlin.math.sin(breathPhase))
        GLES20.glUniform1f(uniform(scanProgram, "uSmile"), smoothSmile)
        GLES20.glUniform1f(uniform(scanProgram, "uJawY"), scanJawPivotY)
        GLES20.glUniform1f(uniform(scanProgram, "uJawZ"), scanJawZ)
        GLES20.glUniform1f(uniform(scanProgram, "uJawOpen"), jawRad)
        GLES20.glUniform1f(uniform(scanProgram, "uJawFront"), scanJawFrontZ)
        GLES20.glUniform3f(uniform(scanProgram, "uKeyDir"), 0.34f, 0.56f, 0.76f)
        GLES20.glUniform1f(uniform(scanProgram, "uAmbient"), 0.36f)
        GLES20.glUniform1f(uniform(scanProgram, "uWarm"), 0.04f + 0.05f * smoothSmile)

        if (scanTexture != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, scanTexture)
            GLES20.glUniform1i(uniform(scanProgram, "uTex"), 0)
        }
        GLES20.glUniform1f(uniform(scanProgram, "uHasTex"), if (scanTexture != 0) 1f else 0f)

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        ib.position(0)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, scanIndexCount, GLES20.GL_UNSIGNED_SHORT, ib)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glUseProgram(hologramProgram)
    }


    // ------------------------------------------------------------------
    // PHOTOREAL presence (the real person, natural colours)
    // ------------------------------------------------------------------

    /**
     * Draw the peer's REAL cut-out the way a person stands in a room:
     * natural colours, a soft anti-halo edge, real depth shading and a contact
     * shadow on the floor. No tint, no scanlines, no ghost slices — the user is
     * talking to a person, not watching a projection effect.
     */
    private fun drawPersonPhotoreal() {
        if (personRealProgram <= 0 || personTexture <= 0) return
        val bmp = personBitmap ?: return
        if (bmp.isRecycled) return
        // The geometry used to be built only by the hologram pass, so the
        // photoreal stage drew nothing at all. Build it here too.
        if (ensurePersonQuad() <= 0f) return
        val buf = personQuadBuffer ?: return

        GLES20.glUseProgram(personRealProgram)
        val posLoc = attribute(personRealProgram, "aPos")
        buf.position(0)
        GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 20, buf)
        GLES20.glEnableVertexAttribArray(posLoc)
        val uvLoc = attribute(personRealProgram, "aUV")
        buf.position(3)
        GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 20, buf)
        GLES20.glEnableVertexAttribArray(uvLoc)

        GLES20.glUniformMatrix4fv(uniform(personRealProgram, "uMVP"), 1, false, viewProjection, 0)
        GLES20.glUniform1f(uniform(personRealProgram, "uTimeV"), timeSeconds)
        GLES20.glUniform1f(uniform(personRealProgram, "uEmergence"), emergenceProgress())
        GLES20.glUniform1f(uniform(personRealProgram, "uQuadH"), personQuadHeight)
        // The real tracked head yaw turns the body a little — measured motion,
        // not a decorative wobble.
        GLES20.glUniform1f(uniform(personRealProgram, "uYaw"), (headYaw / 45f).coerceIn(-1f, 1f))
        GLES20.glUniform1f(uniform(personRealProgram, "uLean"), 0.06f)
        GLES20.glUniform2f(
            uniform(personRealProgram, "uTexel"),
            1f / bmp.width.coerceAtLeast(1),
            1f / bmp.height.coerceAtLeast(1),
        )
        val depthActive = depthTexture > 0 && personDepthBitmap != null && vertexTextureUnits > 0
        GLES20.glUniform1f(uniform(personRealProgram, "uDepthOn"), if (depthActive) 1f else 0f)
        GLES20.glUniform1f(uniform(personRealProgram, "uDepthStrength"), 0.10f)
        GLES20.glUniform1i(uniform(personRealProgram, "uDepthTex"), 1)
        GLES20.glUniform1i(uniform(personRealProgram, "uTex"), 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, personTexture)
        if (depthTexture > 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture)
        }

        // Normal alpha blending: the body must occlude the room behind it, not
        // add light to it (that additive pass is what turned people blue).
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, personGridVertexCount)
        // Restore the additive blend the hologram layers expect.
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        depthRenderMode = if (depthActive) "mesh" else "off"
    }

    /** Soft contact shadow on the floor under the real person's feet. */
    private fun drawPersonShadow() {
        if (shadowProgram <= 0) return
        val buf = shadowBuffer ?: buildShadowQuad().also { shadowBuffer = it }
        val width = (personQuadHeight * personSourceAspect).coerceIn(0.25f, 1.6f) * 0.62f
        GLES20.glUseProgram(shadowProgram)
        val posLoc = attribute(shadowProgram, "aPos")
        buf.position(0)
        GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 20, buf)
        GLES20.glEnableVertexAttribArray(posLoc)
        val uvLoc = attribute(shadowProgram, "aUV")
        buf.position(3)
        GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 20, buf)
        GLES20.glEnableVertexAttribArray(uvLoc)
        Matrix.setIdentityM(modelRotate, 0)
        Matrix.translateM(modelRotate, 0, 0f, 0.004f, 0f)
        Matrix.scaleM(modelRotate, 0, width * 2.2f, 1f, width * 0.9f)
        Matrix.multiplyMM(mvp, 0, viewProjection, 0, modelRotate, 0)
        GLES20.glUniformMatrix4fv(uniform(shadowProgram, "uMVP"), 1, false, mvp, 0)
        GLES20.glUniform1f(uniform(shadowProgram, "uAlpha"), 0.42f * emergenceProgress())
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
    }

    /** Unit quad on the floor (XZ plane), UV 0..1. */
    private fun buildShadowQuad(): FloatBuffer {
        val v = floatArrayOf(
            -1f, 0f, -1f, 0f, 0f,
            1f, 0f, -1f, 1f, 0f,
            -1f, 0f, 1f, 0f, 1f,
            1f, 0f, -1f, 1f, 0f,
            1f, 0f, 1f, 1f, 1f,
            -1f, 0f, 1f, 0f, 1f,
        )
        return floatBufferOf(v)
    }

    /** Upload the parsed/fallback mesh (GL thread only) and precompute the fit matrix. */
    private fun applyModel(parsed: GlbParser.Model) {
        val total = parsed.primitives.sumOf { it.positions.size / 3 }
        if (total <= 0) return
        activeModel = parsed
        modelVertexCount = total
        modelVertexData = FloatArray(total * 10)
        GlbParser.writePoseInterleaved(parsed, timeSeconds, 0f, 0f, 0f, modelVertexData)
        modelBuffer = floatBufferOf(modelVertexData)

        val height = parsed.height
        modelScale = if (height > 1e-4f) TARGET_HEIGHT / height else 1f
        // fix = scale * translate: p' = s * (p - pivot) -> feet at y=0.
        val translate = FloatArray(16)
        Matrix.setIdentityM(translate, 0)
        translate[12] = -parsed.centerX
        translate[13] = -parsed.minY
        translate[14] = -parsed.centerZ
        val scale = FloatArray(16)
        Matrix.setIdentityM(scale, 0)
        scale[0] = modelScale; scale[5] = modelScale; scale[10] = modelScale
        Matrix.multiplyMM(modelFix, 0, scale, 0, translate, 0)
    }

    // ------------------------------------------------------------------
    // Procedural geometry (base ring / cone / particles)
    // ------------------------------------------------------------------

    /** Ring layout: interleave [pos(3), alpha(1)] per vertex, 2 triangles per segment. */
    /**
     * Perspective floor: 12 radial spokes + 4 concentric rings on the base
     * plane, alpha fading with radius — the "projection pad" the hologram
     * stands on. Format matches the glow program: [pos(3), alpha(1)].
     */
    private fun buildFloorGrid(): FloatArray {
        val verts = ArrayList<Float>(1024)
        val y = 0.002f
        fun tri(
            ax: Float, az: Float, aa: Float,
            bx: Float, bz: Float, ba: Float,
            cx: Float, cz: Float, ca: Float,
        ) {
            verts.add(ax); verts.add(y); verts.add(az); verts.add(aa)
            verts.add(bx); verts.add(y); verts.add(bz); verts.add(ba)
            verts.add(cx); verts.add(y); verts.add(cz); verts.add(ca)
        }
        // Radial spokes
        val spokes = 12
        val rIn = 0.30f
        val rOut = 1.75f
        val halfW = 0.009f
        for (i in 0 until spokes) {
            val a = (i.toFloat() / spokes) * 2f * Math.PI.toFloat()
            val cx = cos(a)
            val cz = sin(a)
            // perpendicular offset for the spoke width
            val px = -cz * halfW
            val pz = cx * halfW
            val i0x = cx * rIn + px; val i0z = cz * rIn + pz
            val i1x = cx * rIn - px; val i1z = cz * rIn - pz
            val o0x = cx * rOut + px; val o0z = cz * rOut + pz
            val o1x = cx * rOut - px; val o1z = cz * rOut - pz
            tri(i0x, i0z, 0.42f, o0x, o0z, 0.0f, o1x, o1z, 0.0f)
            tri(i0x, i0z, 0.42f, o1x, o1z, 0.0f, i1x, i1z, 0.42f)
        }
        // Concentric rings
        val segments = 64
        val rings = floatArrayOf(0.62f, 0.98f, 1.34f, 1.70f)
        for (r in rings) {
            val a = (0.55f * (1f - r / 2.2f)).coerceIn(0f, 1f)
            val w = 0.010f
            for (sIdx in 0 until segments) {
                val a0 = (sIdx.toFloat() / segments) * 2f * Math.PI.toFloat()
                val a1 = ((sIdx + 1).toFloat() / segments) * 2f * Math.PI.toFloat()
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                tri((r - w) * c0, (r - w) * s0, a, (r + w) * c0, (r + w) * s0, a, (r + w) * c1, (r + w) * s1, a)
                tri((r - w) * c0, (r - w) * s0, a, (r + w) * c1, (r + w) * s1, a, (r - w) * c1, (r - w) * s1, a)
            }
        }
        return verts.toFloatArray()
    }

    private fun buildRing(segments: Int): FloatArray {
        val verts = ArrayList<Float>(segments * 6 * 4)
        val rInner = 0.30f
        val rOuter = 0.56f
        val y = 0.004f
        for (s in 0 until segments) {
            val a0 = (s.toFloat() / segments) * 2f * Math.PI.toFloat()
            val a1 = ((s + 1).toFloat() / segments) * 2f * Math.PI.toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val i0 = floatArrayOf(rInner * c0, y, rInner * s0, 1.0f)
            val i1 = floatArrayOf(rInner * c1, y, rInner * s1, 1.0f)
            val o0 = floatArrayOf(rOuter * c0, y, rOuter * s0, 0.0f)
            val o1 = floatArrayOf(rOuter * c1, y, rOuter * s1, 0.0f)
            // Two triangles: (i0, o0, o1) and (i0, o1, i1)
            listOf(i0, o0, o1, i0, o1, i1).forEach { v ->
                verts.add(v[0]); verts.add(v[1]); verts.add(v[2]); verts.add(v[3])
            }
        }
        return verts.toFloatArray()
    }

    /** Cone layout: [pos(3), alpha(1)], alpha fades from base to top. */
    private fun buildCone(segments: Int): FloatArray {
        val verts = ArrayList<Float>(segments * 6 * 4)
        val rBottom = 0.52f
        val rTop = 0.16f
        val yBottom = 0.0f
        val yTop = TARGET_HEIGHT
        for (s in 0 until segments) {
            val a0 = (s.toFloat() / segments) * 2f * Math.PI.toFloat()
            val a1 = ((s + 1).toFloat() / segments) * 2f * Math.PI.toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val b0 = floatArrayOf(rBottom * c0, yBottom, rBottom * s0, 0.16f)
            val b1 = floatArrayOf(rBottom * c1, yBottom, rBottom * s1, 0.16f)
            val t0 = floatArrayOf(rTop * c0, yTop, rTop * s0, 0.30f)
            val t1 = floatArrayOf(rTop * c1, yTop, rTop * s1, 0.30f)
            listOf(b0, t0, t1, b0, t1, b1).forEach { v ->
                verts.add(v[0]); verts.add(v[1]); verts.add(v[2]); verts.add(v[3])
            }
        }
        return verts.toFloatArray()
    }

    /** Particle seeds: [angle, radius, speed, phase] + point sizes. */
    private fun buildParticles(count: Int): Pair<FloatArray, FloatArray> {
        val seeds = FloatArray(count * 4)
        val sizes = FloatArray(count)
        val rand = java.util.Random(20261) // deterministic scene
        for (i in 0 until count) {
            seeds[i * 4] = rand.nextFloat() * 2f * Math.PI.toFloat()
            seeds[i * 4 + 1] = 0.08f + rand.nextFloat() * 0.34f
            seeds[i * 4 + 2] = 0.05f + rand.nextFloat() * 0.12f
            seeds[i * 4 + 3] = rand.nextFloat()
            sizes[i] = 6f + rand.nextFloat() * 10f
        }
        return Pair(seeds, sizes)
    }

    // ------------------------------------------------------------------
    // GL helpers
    // ------------------------------------------------------------------

    private fun floatBufferOf(array: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(array.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(array); position(0) }

    /** Links a program, logging (never throwing) when the driver refuses it. */
    private fun tryLink(label: String, vertexSource: String, fragmentSource: String): Int = try {
        linkProgram(vertexSource, fragmentSource)
    } catch (error: Throwable) {
        android.util.Log.e("HologramRenderer", "Shader program '$label' rejected: ${error.message}")
        if (glFailure == null) glFailure = "$label: ${error.message?.take(120)}"
        -1
    }

    private fun linkProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw IllegalStateException("Program link failed: $log")
        }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Shader compile failed: $log")
        }
        return shader
    }

    private fun uniform(program: Int, name: String): Int = GLES20.glGetUniformLocation(program, name)
    private fun attribute(program: Int, name: String): Int = GLES20.glGetAttribLocation(program, name)

    private fun bindQuad(program: Int, attrName: String, buffer: FloatBuffer?, components: Int) {
        val buf = buffer ?: return
        val loc = attribute(program, attrName)
        buf.position(0)
        GLES20.glVertexAttribPointer(loc, components, GLES20.GL_FLOAT, false, 0, buf)
        GLES20.glEnableVertexAttribArray(loc)
    }

    // ------------------------------------------------------------------
    // Shaders (GLSL ES 1.00)
    // ------------------------------------------------------------------

    private val PERSON_REAL_VERTEX = """
        uniform mat4 uMVP;
        uniform highp float uTimeV;
        uniform highp float uEmergence;
        uniform float uYaw;
        uniform float uLean;
        uniform float uQuadH;
        uniform float uDepthStrength;
        uniform highp float uDepthOn;
        uniform highp sampler2D uDepthTex;
        attribute vec3 aPos;
        attribute vec2 aUV;
        varying highp vec2 vUV;
        varying highp float vH;
        void main() {
            float h = clamp(aPos.y / uQuadH, 0.0, 1.0);
            vH = h;
            vec3 p = aPos;
            // A standing body turns from the hips: the real tracked head yaw
            // shears the upper body only slightly.
            p.x += uYaw * (h - 0.45) * 0.09;
            p.z -= h * uLean;
            // Real depth (MiDaS on the device) gives a subtle volume; kept low
            // so the face is never distorted.
            if (uDepthOn > 0.5) {
                float d = texture2D(uDepthTex, aUV).r;
                p.z += (d - 0.5) * uDepthStrength;
            }
            // Arrives with a short rise instead of popping in.
            p.y += (1.0 - uEmergence) * -0.30 * (1.0 - h);
            vUV = aUV;
            gl_Position = uMVP * vec4(p, 1.0);
        }
    """

    private val PERSON_REAL_FRAGMENT = """
        precision mediump float;
        varying highp vec2 vUV;
        varying highp float vH;
        uniform sampler2D uTex;
        uniform vec2 uTexel;
        uniform highp float uDepthStrength;
        uniform highp float uDepthOn;
        uniform highp sampler2D uDepthTex;
        void main() {
            vec4 c = texture2D(uTex, vUV);
            if (c.a < 0.06) discard;
            // Soft edge from the neighbouring mask values: kills the hard
            // staircase the segmenter leaves on hair and shoulders.
            float aL = texture2D(uTex, vUV + vec2(-uTexel.x * 1.5, 0.0)).a;
            float aR = texture2D(uTex, vUV + vec2( uTexel.x * 1.5, 0.0)).a;
            float aU = texture2D(uTex, vUV + vec2(0.0,  uTexel.y * 1.5)).a;
            float aD = texture2D(uTex, vUV + vec2(0.0, -uTexel.y * 1.5)).a;
            float ring = (aL + aR + aU + aD) * 0.25;
            float alpha = clamp(min(c.a, ring + 0.22), 0.0, 1.0);
            vec3 rgb = c.rgb;
            // Edge pixels carry the old background colour; pull them slightly
            // towards their own luminance so no bright fringe is left behind.
            float edge = 1.0 - smoothstep(0.0, 0.45, ring);
            float lum = dot(rgb, vec3(0.299, 0.587, 0.114));
            rgb = mix(rgb, vec3(lum), edge * 0.35);
            // Consistent room light: near the top a touch brighter, depth adds
            // shading. No tint, no scanlines, no flicker.
            rgb *= mix(0.94, 1.06, vH);
            if (uDepthOn > 0.5) {
                float d = texture2D(uDepthTex, vUV).r;
                rgb *= mix(0.88, 1.08, d);
            }
            gl_FragColor = vec4(rgb, alpha);
        }
    """

    private val SHADOW_VERTEX = """
        uniform mat4 uMVP;
        attribute vec3 aPos;
        attribute vec2 aUV;
        varying highp vec2 vUV;
        void main() {
            vUV = aUV;
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """

    private val SHADOW_FRAGMENT = """
        precision mediump float;
        varying highp vec2 vUV;
        uniform float uAlpha;
        void main() {
            float r = length(vUV - vec2(0.5)) * 2.0;
            float a = (1.0 - smoothstep(0.15, 1.0, r)) * uAlpha;
            gl_FragColor = vec4(0.0, 0.0, 0.0, a);
        }
    """

    private val PERSON_VERTEX = """
        uniform mat4 uMVP;
        // NOTE: deliberately NOT named uTime — the fragment stage declares
        // uTime as mediump, and GLSL ES requires identical precision for a
        // uniform shared by two stages. Keeping the vertex copy separate (and
        // highp) makes the program link on every driver, including strict ones.
        uniform highp float uTimeV;
        // A2: real depth. Vertex texture fetch displaces the mesh; when the GPU
        // has no vertex texture units uDepthOn is 0 and the mesh stays flat
        // (the fragment stage then applies the depth as parallax shading).
        // PRECISION RULE (the bug behind "Variable uDepthOn has unmatched
        // precision qualifier in different shaders"): a uniform/varying that
        // appears in BOTH stages must carry the SAME precision in both. Vertex
        // stage defaults to highp, fragment to mediump, so every shared symbol
        // is spelled out here and in PERSON_FRAGMENT.
        uniform highp sampler2D uDepthTex;
        uniform highp float uDepthOn;
        uniform float uDepthStrength;
        uniform highp float uEmergence;
        uniform float uTaper;   // projection-cone taper: feet wider than the head
        uniform float uYaw;     // peer head yaw (-1..1) -> horizontal parallax
        uniform float uLean;    // head pushed away from the lens, feet on the base
        uniform float uSliceZ;  // per-slice depth offset (volumetric layering)
        uniform highp float uReflect; // 1 = mirrored floor reflection
        uniform float uQuadH;   // world height of the cut-out quad
        attribute vec3 aPos;
        attribute vec2 aUV;
        varying highp vec2 vUV;
        varying highp float vH;
        varying highp float vDepth;
        void main() {
            float h = clamp(aPos.y / uQuadH, 0.0, 1.0);
            vH = h;
            vec3 p = aPos;
            // 1) Projection taper: a hologram thrown up by the base is wider at
            //    the feet and narrows towards the head -> reads as a light cone.
            p.x *= mix(1.0 + uTaper, 1.0 - uTaper * 0.45, h);
            // 2) The peer's real head yaw shears the upper body, so the volume
            //    visibly turns with them instead of staying a flat sticker.
            p.x += uYaw * (h - 0.45) * 0.32;
            // 3) Depth: head leans away from the camera, feet stay on the base.
            p.z -= h * uLean;
            p.z += uSliceZ;
            // 4) REAL depth: push every vertex towards the camera by the MiDaS
            //    depth of that exact texel (1 = nearest). This is measured
            //    geometry, not a decorative shear.
            float depthValue = 0.5;
            if (uDepthOn > 0.5) { depthValue = texture2D(uDepthTex, aUV).r; }
            p.z += (depthValue - 0.5) * uDepthStrength * uDepthOn;
            // 5) Idle float so the figure never looks pasted on the glass.
            p.y += sin(uTimeV * 1.6) * 0.006;
            // 6) Rise out of the phone screen when the first cut-out arrives.
            p.y += (1.0 - uEmergence) * -0.85 * (1.0 - h);
            if (uReflect > 0.5) { p.y = -p.y; }
            vUV = vec2(aUV.x, mix(aUV.y, 1.0 - aUV.y, uReflect));
            vDepth = uSliceZ;
            gl_Position = uMVP * vec4(p, 1.0);
        }
    """

    /**
     * Person vertex shader WITHOUT vertex texture fetch — identical look, used
     * on GPUs that report zero vertex texture units (then the depth map only
     * shades the fragment, it does not displace geometry). This variant is what
     * keeps the whole stage alive on strict low-end drivers.
     */
    private val PERSON_VERTEX_FLAT = """
        uniform mat4 uMVP;
        uniform highp float uTimeV;
        uniform highp float uEmergence;
        uniform float uTaper;
        uniform float uYaw;
        uniform float uLean;
        uniform float uSliceZ;
        uniform highp float uReflect;
        uniform float uQuadH;
        attribute vec3 aPos;
        attribute vec2 aUV;
        varying highp vec2 vUV;
        varying highp float vH;
        varying highp float vDepth;
        void main() {
            float h = clamp(aPos.y / uQuadH, 0.0, 1.0);
            vH = h;
            vec3 p = aPos;
            p.x *= mix(1.0 + uTaper, 1.0 - uTaper * 0.45, h);
            p.x += uYaw * (h - 0.45) * 0.32;
            p.z -= h * uLean;
            p.z += uSliceZ;
            p.y += sin(uTimeV * 1.6) * 0.006;
            p.y += (1.0 - uEmergence) * -0.85 * (1.0 - h);
            if (uReflect > 0.5) { p.y = -p.y; }
            vUV = vec2(aUV.x, mix(aUV.y, 1.0 - aUV.y, uReflect));
            vDepth = uSliceZ;
            gl_Position = uMVP * vec4(p, 1.0);
        }
    """

    private val PERSON_FRAGMENT = """
        precision mediump float;
        // Shared with the vertex stage -> must match its precision exactly.
        varying highp vec2 vUV;
        varying highp float vH;
        varying highp float vDepth;
        uniform sampler2D uTex;
        uniform vec2 uTexel;
        uniform float uTime;
        uniform float uSpeaking;
        uniform highp float uEmergence;
        uniform vec3 uTint;
        uniform float uAlphaScale;
        uniform highp float uReflect;
        uniform highp sampler2D uDepthTex;
        uniform highp float uDepthOn;
        void main() {
            // Chromatic aberration: a real hologram splits colour at the edges.
            vec2 ca = (vUV - vec2(0.5)) * (0.0035 + 0.0075 * vH);
            vec4 cr = texture2D(uTex, vUV + ca);
            vec4 cg = texture2D(uTex, vUV);
            vec4 cb = texture2D(uTex, vUV - ca);
            float a = max(max(cr.a, cg.a), cb.a);
            if (a < 0.02) discard;
            vec3 rgb = vec3(cr.r, cg.g, cb.b);

            // Keep the peer's REAL appearance: lift the real luminance and add
            // only a light hologram wash, instead of tinting the whole body.
            float lum = dot(rgb, vec3(0.299, 0.587, 0.114));
            rgb = mix(rgb, vec3(lum), 0.12) * (1.0 + 0.18 * smoothstep(0.55, 1.0, lum));
            vec3 col = rgb * 0.90 + uTint * 0.14;

            // Neighbour alpha -> silhouette rim glow + cylindrical roundness:
            // the interior of a body is closer to the lens than its outline.
            float aL = texture2D(uTex, vUV + vec2(-uTexel.x * 2.5, 0.0)).a;
            float aR = texture2D(uTex, vUV + vec2( uTexel.x * 2.5, 0.0)).a;
            float aU = texture2D(uTex, vUV + vec2(0.0,  uTexel.y * 2.5)).a;
            float aD = texture2D(uTex, vUV + vec2(0.0, -uTexel.y * 2.5)).a;
            float shell = (aL + aR + aU + aD) * 0.25;
            float rim = clamp((a - shell) * 4.0, 0.0, 1.0);
            float round3d = smoothstep(0.0, 0.85, shell);
            col *= mix(0.52, 1.10, round3d);
            col += uTint * rim * (2.4 + uSpeaking * 1.6);

            // Hologram texture: scanlines + travelling interference + flicker.
            float scan = 0.80 + 0.20 * sin(vH * 190.0 - uTime * 9.0);
            float bands = 0.95 + 0.05 * sin(vH * 26.0 + uTime * 0.9);
            float sweep = 1.0 - 0.35 * (1.0 - smoothstep(0.0, 0.09, abs(fract(vH * 0.75 - uTime * 0.14) - 0.5)));
            float flicker = 0.94 + 0.04 * sin(uTime * 31.0) + 0.02 * sin(uTime * 7.3);
            col *= scan * bands * flicker * sweep;

            // A2: the same depth map shades the surface — farther pixels fall
            // into shadow, nearer ones catch more light, which is what makes
            // the displaced geometry actually read as volume.
            if (uDepthOn > 0.5) {
                float depthShade = texture2D(uDepthTex, vUV).r;
                col *= mix(0.78, 1.14, depthShade);
            }

            // Ghost slices are dimmer the further they sit from the core plane.
            float depthFade = mix(0.62, 1.0, smoothstep(-0.10, 0.02, vDepth));
            float alpha = a * flicker * uEmergence * uAlphaScale * depthFade;
            if (uReflect > 0.5) {
                // Floor reflection: brightest at the feet, fading down the base.
                alpha *= 0.32 * (1.0 - vH * 0.92);
                col *= 0.85;
            }
            gl_FragColor = vec4(col, alpha);
        }
    """

    private val BG_VERTEX = """
        attribute vec2 aPos;
        varying highp vec2 vUv;
        void main() {
            vUv = aPos * 0.5 + vec2(0.5);
            gl_Position = vec4(aPos, 0.0, 1.0);
        }
    """

    private val BG_FRAGMENT = """
        precision mediump float;
        varying highp vec2 vUv;
        uniform vec3 uTop;
        uniform vec3 uBottom;
        uniform vec3 uGlow;
        uniform float uTime;
        void main() {
            vec3 col = mix(uBottom, uTop, vUv.y);
            vec2 d = vUv - vec2(0.5, 0.40);
            float glow = exp(-dot(d, d) * 6.5);
            col += uGlow * glow * 0.42;
            float sweep = 0.030 * sin(vUv.y * 6.0 - uTime * 0.35);
            col += uGlow * sweep;
            float vig = 1.0 - 0.40 * length(vUv - vec2(0.5));
            gl_FragColor = vec4(col * vig, 1.0);
        }
    """

    private val GLOW_VERTEX = """
        attribute vec3 aPos;
        attribute float aAlpha;
        uniform mat4 uMVP;
        varying highp float vAlpha;
        void main() {
            vAlpha = aAlpha;
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """

    private val GLOW_FRAGMENT = """
        precision mediump float;
        varying highp float vAlpha;
        uniform vec3 uColor;
        uniform float uAlpha;
        void main() {
            gl_FragColor = vec4(uColor, vAlpha * uAlpha);
        }
    """

    private val PARTICLE_VERTEX = """
        attribute vec4 aSeed;
        attribute float aSize;
        uniform mat4 uMVP;
        uniform float uTime;
        uniform float uHeight;
        uniform float uTopRadius;
        varying highp float vFade;
        void main() {
            float t = fract(aSeed.w + uTime * aSeed.z);
            float shrink = mix(1.0, uTopRadius, t);
            vec3 p = vec3(
                cos(aSeed.x + t * 3.0) * aSeed.y * shrink,
                t * uHeight,
                sin(aSeed.x + t * 3.0) * aSeed.y * shrink
            );
            vFade = (1.0 - t) * (0.4 + 0.6 * t);
            gl_PointSize = aSize;
            gl_Position = uMVP * vec4(p, 1.0);
        }
    """

    private val PARTICLE_FRAGMENT = """
        precision mediump float;
        varying highp float vFade;
        uniform vec3 uColor;
        void main() {
            float d = length(gl_PointCoord - vec2(0.5));
            float a = smoothstep(0.5, 0.05, d) * vFade;
            gl_FragColor = vec4(uColor, a * 0.65);
        }
    """

    private val SCAN_VERTEX = """
        attribute vec3 aPos;
        attribute vec3 aNormal;
        attribute vec2 aUV;
        uniform mat4 uMVP;
        uniform mat4 uMV;
        uniform mat3 uNormalMat;
        uniform float uHeadStart;
        uniform float uWaistY;
        uniform float uHeadYaw;
        uniform float uHeadPitch;
        uniform float uHeadRoll;
        uniform float uTorsoPitch;
        uniform float uTorsoYaw;
        uniform float uLeftArmLift;
        uniform float uRightArmLift;
        uniform float uLeftElbowBend;
        uniform float uRightElbowBend;
        uniform float uBreath;
        uniform float uSmile;
        uniform float uJawY;
        uniform float uJawZ;
        uniform float uJawOpen;
        uniform float uJawFront;
        varying highp vec2 vUV;
        varying highp vec3 vNormal;
        varying highp vec3 vViewPos;
        varying highp float vObjY;
        void main() {
            // The scan is a real human in object space (metres, feet at y=0, facing +Z).
            // All masks are evaluated on the undeformed pose (aPos) and applied distal-to-proximal
            // (jaw -> forearms -> shoulders -> breathing -> head -> upper torso) so every joint
            // articulates smoothly with zero tearing.
            vec3 p = aPos;
            vec3 n = aNormal;

            // 1) Audio-driven jaw & subtle smile (strictly clamped to lower lip / chin).
            float jawYMask = smoothstep(uJawY + 0.006, uJawY - 0.022, aPos.y)
                           * smoothstep(uJawY - 0.078, uJawY - 0.042, aPos.y);
            float jawXMask = 1.0 - smoothstep(0.032, 0.068, abs(aPos.x));
            float jawZMask = smoothstep(uJawFront - 0.015, uJawFront + 0.025, aPos.z);
            float jawMask = jawYMask * jawXMask * jawZMask;
            if (jawMask > 0.001 && uJawOpen > 0.0005) {
                float aJaw = uJawOpen * jawMask;
                float cj = cos(aJaw);
                float sj = sin(aJaw);
                float jy = p.y - uJawY;
                float jz = p.z - uJawZ;
                p.y = uJawY + jy * cj - jz * sj;
                p.z = uJawZ + jy * sj + jz * cj;
            }
            if (uSmile > 0.01) {
                float cheekMask = smoothstep(uJawY - 0.015, uJawY + 0.020, aPos.y)
                                * smoothstep(uJawY + 0.065, uJawY + 0.030, aPos.y)
                                * smoothstep(0.018, 0.042, abs(aPos.x))
                                * (1.0 - smoothstep(0.055, 0.082, abs(aPos.x)))
                                * smoothstep(uJawFront - 0.010, uJawFront + 0.020, aPos.z);
                p.y += 0.0045 * uSmile * cheekMask;
                p.z += 0.0030 * uSmile * cheekMask;
            }

            // 2) Relaxed arms (out of stiff A-pose) + expressive conversational arm/forearm gestures.
            // Diagonal separator keeps the torso & jeans hips 100% untouched at every height.
            float sx = (aPos.x >= 0.0) ? 1.0 : -1.0;
            float absX = abs(aPos.x);
            float sepX = 0.185 + max(0.0, 1.36 - aPos.y) * 0.36;
            float armMask = smoothstep(sepX - 0.025, sepX + 0.045, absX)
                          * smoothstep(1.49, 1.37, aPos.y)
                          * smoothstep(0.60, 0.70, aPos.y);
            if (armMask > 0.001) {
                float armLift = (sx > 0.0) ? uLeftArmLift : uRightArmLift;
                float elbowBend = (sx > 0.0) ? uLeftElbowBend : uRightElbowBend;

                // Pure rigid-axis forearm bend forward around the elbow joint (no X-shear).
                vec2 shXY = vec2(sx * 0.195, 1.395);
                float armDist = length(aPos.xy - shXY);
                float forearmMask = armMask * smoothstep(0.22, 0.42, armDist);
                if (forearmMask > 0.001) {
                    float elRad = (0.08 + elbowBend * 0.36) * forearmMask;
                    float ce = cos(elRad);
                    float se = sin(elRad);
                    float ey = p.y - 1.135;
                    float ez = p.z + 0.020;
                    p.y = 1.135 + ey * ce + ez * se;
                    p.z = -0.020 - ey * se + ez * ce;
                    float ney = n.y;
                    float nez = n.z;
                    n.y = ney * ce + nez * se;
                    n.z = -ney * se + nez * ce;
                }

                // Shoulder relaxation inward from A-pose, modulated by conversational lift.
                float relaxRad = (0.28 - armLift * 0.16) * armMask;
                float cr = cos(relaxRad);
                float sr = sin(relaxRad);
                float dx = p.x - sx * 0.195;
                float dy = p.y - 1.395;
                p.x = sx * 0.195 + dx * cr + sx * dy * sr;
                p.y = 1.395 - sx * dx * sr + dy * cr;
                float ndx = n.x;
                float ndy = n.y;
                n.x = ndx * cr + sx * ndy * sr;
                n.y = -sx * ndx * sr + ndy * cr;

                // Smooth forward arm swing from the shoulder during conversation.
                float fwdRad = (0.04 + armLift * 0.24) * armMask;
                float cf = cos(fwdRad);
                float sf = sin(fwdRad);
                float fy = p.y - 1.395;
                float fz = p.z + 0.015;
                p.y = 1.395 + fy * cf + fz * sf;
                p.z = -0.015 - fy * sf + fz * cf;
                float nfy = n.y;
                float nfz = n.z;
                n.y = nfy * cf + nfz * sf;
                n.z = -nfy * sf + nfz * cf;
            }

            // 3) Natural continuous breathing (chest expansion + subtle shoulder lift).
            float chestMask = smoothstep(1.06, 1.32, aPos.y)
                            * smoothstep(1.50, 1.38, aPos.y)
                            * (1.0 - armMask * 0.65);
            p.z += 0.0045 * uBreath * chestMask;
            float shBreathMask = smoothstep(1.16, 1.41, aPos.y) * smoothstep(1.56, 1.43, aPos.y);
            p.y += 0.0028 * uBreath * shBreathMask;

            // 4) Full 3-axis head motion (nod pitch + curious roll + gaze yaw) around neck pivot.
            float headMask = smoothstep(uHeadStart - 0.030, uHeadStart + 0.055, aPos.y);
            if (headMask > 0.001) {
                vec3 hp = vec3(p.x, p.y - uHeadStart, p.z);
                // Pitch (nod: + tilts chin down toward +Z)
                float ap = uHeadPitch * headMask;
                float cp = cos(ap);
                float sp = sin(ap);
                float py1 = hp.y * cp - hp.z * sp;
                float pz1 = hp.y * sp + hp.z * cp;
                hp.y = py1; hp.z = pz1;
                float npy = n.y * cp - n.z * sp;
                float npz = n.y * sp + n.z * cp;
                n.y = npy; n.z = npz;
                // Roll (tilt ear toward shoulder)
                float ar = uHeadRoll * headMask;
                float cr2 = cos(ar);
                float sr2 = sin(ar);
                float rx1 = hp.x * cr2 + hp.y * sr2;
                float ry1 = -hp.x * sr2 + hp.y * cr2;
                hp.x = rx1; hp.y = ry1;
                float nrx = n.x * cr2 + n.y * sr2;
                float nry = -n.x * sr2 + n.y * cr2;
                n.x = nrx; n.y = nry;
                // Yaw (turn head left/right)
                float ay = uHeadYaw * headMask;
                float cy = cos(ay);
                float sy = sin(ay);
                float yx1 = hp.x * cy - hp.z * sy;
                float yz1 = hp.x * sy + hp.z * cy;
                hp.x = yx1; hp.z = yz1;
                float nyx = n.x * cy - n.z * sy;
                float nyz = n.x * sy + n.z * cy;
                n.x = nyx; n.z = nyz;
                p = vec3(hp.x, hp.y + uHeadStart, hp.z);
            }

            // 5) Upper-torso conversational lean & subtle turn around the waist.
            float torsoMask = smoothstep(uWaistY - 0.08, uWaistY + 0.30, aPos.y);
            if (torsoMask > 0.001) {
                vec3 tp = vec3(p.x, p.y - uWaistY, p.z);
                float atp = uTorsoPitch * torsoMask;
                float ctp = cos(atp);
                float stp = sin(atp);
                float tpy = tp.y * ctp - tp.z * stp;
                float tpz = tp.y * stp + tp.z * ctp;
                tp.y = tpy; tp.z = tpz;
                float ntpy = n.y * ctp - n.z * stp;
                float ntpz = n.y * stp + n.z * ctp;
                n.y = ntpy; n.z = ntpz;

                float aty = uTorsoYaw * torsoMask;
                float cty = cos(aty);
                float sty = sin(aty);
                float tyx = tp.x * cty - tp.z * sty;
                float tyz = tp.x * sty + tp.z * cty;
                tp.x = tyx; tp.z = tyz;
                float ntyx = n.x * cty - n.z * sty;
                float ntyz = n.x * sty + n.z * cty;
                n.x = ntyx; n.z = ntyz;

                p = vec3(tp.x, tp.y + uWaistY, tp.z);
            }

            vUV = aUV;
            vNormal = uNormalMat * n;
            vViewPos = (uMV * vec4(p, 1.0)).xyz;
            vObjY = aPos.y;
            gl_Position = uMVP * vec4(p, 1.0);
        }
    """

    private val SCAN_FRAGMENT = """
        precision mediump float;
        varying highp vec2 vUV;
        varying highp vec3 vNormal;
        varying highp vec3 vViewPos;
        varying highp float vObjY;
        uniform sampler2D uTex;
        uniform float uHasTex;
        uniform vec3 uKeyDir;
        uniform float uAmbient;
        uniform float uWarm;
        void main() {
            vec3 n = normalize(vNormal);
            vec3 v = normalize(-vViewPos);
            // Flip back-facing normals cleanly so double-sided geometry stays smoothly lit.
            if (dot(n, v) < 0.0) n = -n;

            vec3 keyDir = normalize(uKeyDir);
            vec3 fillDir = normalize(vec3(-0.48, 0.22, 0.85));

            // Soft wrap-around studio key light (flattering on real skin, no harsh black seams).
            float keyWrap = clamp((dot(n, keyDir) + 0.24) / 1.24, 0.0, 1.0);
            float fillWrap = clamp((dot(n, fillDir) + 0.20) / 1.20, 0.0, 1.0) * 0.30;

            // Gentle studio hair/shoulder rim light for crisp 3D depth separation.
            float fresnel = pow(1.0 - clamp(dot(n, v), 0.0, 1.0), 3.0);
            float rimMask = smoothstep(0.65, 1.55, vObjY);
            vec3 rim = vec3(0.88, 0.92, 1.0) * (fresnel * 0.22 * rimMask);

            // Subtle natural skin/fabric sheen (never glossy plastic).
            vec3 h = normalize(keyDir + v);
            float spec = pow(max(dot(n, h), 0.0), 28.0) * 0.065;

            // Subtle floor contact darkening near shoes.
            float footAO = 0.84 + 0.16 * smoothstep(0.0, 0.18, vObjY);

            vec4 texel = (uHasTex > 0.5) ? texture2D(uTex, vUV) : vec4(0.78, 0.66, 0.56, 1.0);
            vec3 keyTint = vec3(1.0 + uWarm, 1.0 + uWarm * 0.45, 1.0 - uWarm * 0.35);
            vec3 light = (vec3(uAmbient) + keyTint * (0.64 * keyWrap) + vec3(0.92, 0.96, 1.02) * fillWrap) * footAO;
            vec3 col = texel.rgb * light + vec3(spec) * keyTint + rim;
            gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
        }
    """

    private val SOLID_VERTEX = """
        attribute vec3 aPos;
        attribute vec3 aNormal;
        attribute vec4 aColor;
        uniform mat4 uMVP;
        uniform mat3 uNormalMat;
        varying highp vec3 vNormal;
        varying highp vec4 vColor;
        void main() {
            vNormal = uNormalMat * aNormal;
            vColor = aColor;
            gl_Position = uMVP * vec4(aPos, 1.0);
        }
    """

    private val SOLID_FRAGMENT = """
        precision mediump float;
        varying highp vec3 vNormal;
        varying highp vec4 vColor;
        uniform vec3 uKeyDir;
        uniform float uAmbient;
        uniform float uWarm;
        void main() {
            vec3 n = normalize(vNormal);
            vec3 key = normalize(uKeyDir);
            // Two-sided: |dot| keeps a wrongly-wound face lit instead of black.
            float lambert = abs(dot(n, key));
            float fill = abs(dot(n, normalize(vec3(-0.35, 0.25, 0.90)))) * 0.28;
            float spec = pow(lambert, 18.0) * 0.10;
            vec3 base = vColor.rgb;
            vec3 lit = base * (uAmbient + 0.78 * lambert + fill) + vec3(spec);
            // Subtle skin-friendly warm tint where the key light hits.
            lit += vec3(uWarm, uWarm * 0.7, uWarm * 0.4) * lambert;
            gl_FragColor = vec4(clamp(lit, 0.0, 1.0), 1.0);
        }
    """

    private val HOLOGRAM_FRAGMENT = """
        precision mediump float;
        varying highp vec3 vNormal;
        varying highp vec3 vViewPos;
        varying highp float vH;
        varying highp vec4 vColor;
        uniform vec3 uColorLow;
        uniform vec3 uColorHigh;
        uniform vec3 uRimColor;
        uniform float uTime;
        uniform float uScanDensity;
        uniform float uPulse;
        uniform float uSpeaking;
        uniform float uAlpha;
        void main() {
            vec3 n = normalize(vNormal);
            vec3 v = normalize(-vViewPos);
            vec3 keyDir = normalize(vec3(0.32, 0.78, 0.54));
            vec3 fillDir = normalize(vec3(-0.48, 0.35, 0.65));
            float keyDiff = max(dot(n, keyDir), 0.0);
            float fillDiff = max(dot(n, fillDir), 0.0);
            float hemi = 0.5 + 0.5 * n.y;
            float fres = pow(1.0 - max(dot(n, v), 0.0), 2.5);

            // Preserve authentic natural human skin, hair & clothing tones on head and torso
            vec3 warmKey = vec3(1.00, 0.97, 0.94) * (0.62 * keyDiff);
            vec3 softFill = vec3(0.86, 0.92, 1.00) * (0.24 * fillDiff + 0.14 * hemi);
            vec3 naturalLit = vColor.rgb * (vec3(0.28) + warmKey + softFill);

            // Holographic emergence glow ONLY at the lower base rising out of the phone surface
            float baseBand = 1.0 - smoothstep(0.0, 0.24, vH);
            float microCircuit = 0.86 + 0.14 * sin(vH * max(uScanDensity, 60.0) - uTime * (3.2 + uSpeaking * 2.0));
            vec3 emergenceBase = mix(uColorLow, uColorHigh, clamp(vH * 4.0, 0.0, 1.0));
            vec3 rimGlow = uRimColor * (fres * (0.12 + 0.42 * baseBand + 0.14 * uPulse + 0.10 * uSpeaking));
            vec3 col = mix(naturalLit, emergenceBase * microCircuit, baseBand * 0.62) + rimGlow;

            float baseFade = smoothstep(0.0, 0.08, vH);
            float alpha = clamp(uAlpha * mix(0.40 + 0.60 * baseFade, 1.0, smoothstep(0.10, 0.26, vH)), 0.0, 1.0);
            gl_FragColor = vec4(col, alpha);
        }
    """
}
