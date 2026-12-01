package com.holocall.app.ar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.MotionEvent
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import timber.log.Timber
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2

/**
 * AR Holographic Presence stage (Phase C) - ARCore per Google's official
 * quickstart (https://developers.google.com/ar/develop/java/quickstart).
 *
 * What it REALLY does (honesty is a hard product constraint):
 *  - ARCore session with Plane Detection (horizontal + vertical) and an
 *    Anchor placed by tapping (Instant Placement enabled when the device
 *    accepts it in the config; classic hit-test otherwise).
 *  - Depth mode ENABLED on supporting devices for future occlusion. NOTE:
 *    occlusion rendering of the hologram behind real objects is NOT
 *    implemented yet - this stage does not claim it.
 *  - The MediaPipe SelfieSegmenter cut-out (live video of the peer, the
 *    background removed) is drawn as a camera-facing billboard quad at the
 *    anchor with a holographic shader - a VISUAL presence effect, NOT a
 *    real 3D human model.
 *  - Devices without ARCore never reach this view: the caller falls back
 *    to the 3D hologram stage.
 *
 * Free stack: com.google.ar:core (Apache-2.0) - no paid services.
 */
@SuppressLint("ViewConstructor")
class ArHologramView(
    context: Context,
    private val onReady: (Boolean) -> Unit,
) : GLSurfaceView(context) {

    private val renderer = ArRenderer(context, onReady)

    /** Latest segmented person cut-out (null = nothing drawn yet). */
    fun setLivePerson(bitmap: Bitmap?) = renderer.setLivePerson(bitmap)

    /** Honest AR status for the call HUD ("Tap a surface...", "Anchored"...). */
    var onStatus: ((String) -> Unit)? = null
        set(value) {
            field = value
            renderer.statusSink = value
        }

    init {
        setEGLContextClientVersion(2)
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) renderer.onTap(event.x, event.y)
        return true
    }

    fun dispose() = renderer.dispose()

    // ==================================================================
    // Renderer
    // ==================================================================

    private class ArRenderer(
        private val appContext: Context,
        private val onReady: (Boolean) -> Unit,
    ) : GLSurfaceView.Renderer {

        var statusSink: ((String) -> Unit)? = null

        // ---------------- shaders (GLSL ES 1.00) ----------------

        private val BG_VERTEX = """
            #extension GL_OES_EGL_image_external : require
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

        private val PERSON_VERTEX = """
            uniform mat4 uMVP;
            uniform float uEmergence;
            attribute vec3 aPos;
            attribute vec2 aUV;
            varying vec2 vUV;
            varying float vH;
            void main() {
                vUV = aUV;
                vH = clamp(aPos.y / 1.35, 0.0, 1.0);
                vec3 p = aPos;
                p.y += (1.0 - uEmergence) * -0.6 * (1.0 - vH);
                gl_Position = uMVP * vec4(p, 1.0);
            }
        """

        private val PERSON_FRAGMENT = """
            precision mediump float;
            varying vec2 vUV;
            varying float vH;
            uniform sampler2D uTex;
            uniform float uTime;
            uniform float uEmergence;
            void main() {
                vec4 tex = texture2D(uTex, vUV);
                if (tex.a < 0.02) discard;
                float scan = 0.75 + 0.25 * sin(vH * 120.0 - uTime * 6.0);
                float flicker = 0.92 + 0.08 * sin(uTime * 34.0);
                vec3 holographic = tex.rgb * 0.55 + vec3(0.22, 0.48, 1.0) * 0.45;
                vec3 col = holographic * scan * flicker;
                col += vec3(0.22, 0.48, 1.0) * (1.0 - uEmergence) * 0.8;
                col += vec3(0.22, 0.48, 1.0) * 0.22 * smoothstep(0.0, 0.10, vH) * (1.0 - smoothstep(0.85, 1.0, vH));
                float alpha = tex.a * (0.70 + 0.30 * flicker) * uEmergence;
                gl_FragColor = vec4(col * alpha, alpha);
            }
        """

        private var session: Session? = null
        private var sessionResumed = false
        private var surfaceTexture: SurfaceTexture? = null
        private var cameraTexture = -1
        private var bgProgram = -1
        private var personProgram = -1
        private var personTexture = -1
        private var instantPlacementEnabled = false

        private val texMatrix = FloatArray(16)
        private val projection = FloatArray(16)
        private val view = FloatArray(16)
        private val model = FloatArray(16)
        private val mvp = FloatArray(16)
        private val tmpVec = FloatArray(3)

        private var anchor: Anchor? = null

        @Volatile
        private var personBitmap: Bitmap? = null

        @Volatile
        private var personDirty = false

        @Volatile
        private var personFirstTsNanos = 0L

        @Volatile
        private var disposed = false

        fun setLivePerson(bitmap: Bitmap?) {
            if (bitmap === personBitmap) return
            personBitmap = bitmap
            personDirty = true
            if (bitmap != null && personFirstTsNanos == 0L) personFirstTsNanos = System.nanoTime()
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
                        statusSink?.invoke("HOLOGRAM ANCHORED")
                        return
                    }
                }
                statusSink?.invoke("SCAN A SURFACE, THEN TAP")
            } catch (t: Throwable) {
                Timber.w(t, "AR hit test failed")
                statusSink?.invoke("PLACEMENT FAILED")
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
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)

            bgProgram = linkProgram(BG_VERTEX, BG_FRAGMENT)
            personProgram = linkProgram(PERSON_VERTEX, PERSON_FRAGMENT)

            val tex = IntArray(1)
            GLES20.glGenTextures(1, tex, 0)
            cameraTexture = tex[0]
            surfaceTexture = SurfaceTexture(cameraTexture)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            if (disposed) return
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

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

            // --- real AR camera feed as the background ---
            try {
                if (frame.timestamp != 0L) {
                    surfaceTexture?.updateTexImage()
                    surfaceTexture?.getTransformMatrix(texMatrix)
                }
            } catch (t: Throwable) {
                Timber.w(t, "updateTexImage failed")
            }
            drawCamera()

            // --- hologram ---
            val camera = frame.camera
            if (camera.trackingState == TrackingState.TRACKING) {
                try {
                    camera.getProjectionMatrix(projection, 0, 0.05f, 30f)
                    camera.getViewMatrix(view, 0)
                    drawPersonBillboard(frame)
                } catch (t: Throwable) {
                    Timber.w(t, "AR draw person failed")
                }
            } else {
                statusSink?.invoke("MOVE THE PHONE TO TRACK THE SPACE")
            }
        }

        private fun drawPlaceholder() {
            GLES20.glClearColor(0.02f, 0.03f, 0.06f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }

        private fun drawCamera() {
            GLES20.glUseProgram(bgProgram)
            val quad = floatBufferOf(
                floatArrayOf(
                    -1f, -1f, 0f, 1f,
                    1f, -1f, 1f, 1f,
                    -1f, 1f, 0f, 0f,
                    -1f, 1f, 0f, 0f,
                    1f, -1f, 1f, 1f,
                    1f, 1f, 1f, 0f,
                ),
            )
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

        private fun drawPersonBillboard(frame: Frame) {
            val a = anchor
            if (a == null) {
                statusSink?.invoke("TAP A SURFACE TO PLACE THE HOLOGRAM")
                return
            }
            val bmp = personBitmap
            if (bmp == null || bmp.isRecycled) {
                statusSink?.invoke("AWAITING PEER VIDEO...")
                return
            }
            if (personDirty || personTexture == -1) {
                personDirty = false
                uploadPerson(bmp)
            }
            if (personTexture <= 0) return

            val pose = a.pose
            pose.getTranslation(tmpVec, 0)
            val px = tmpVec[0]; val py = tmpVec[1]; val pz = tmpVec[2]
            frame.camera.displayOrientedPose.getTranslation(tmpVec, 0)
            val yawDeg = Math.toDegrees(
                atan2(tmpVec[0] - px, tmpVec[2] - pz).toDouble(),
            ).toFloat()

            val aspect = (bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f))
            val quadH = 1.35f
            val quadW = (quadH * aspect).coerceIn(0.4f, 2.2f)
            val x0 = -quadW / 2f; val x1 = quadW / 2f
            val y0 = 0f; val y1 = quadH

            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, px, py, pz)
            Matrix.rotateM(model, 0, yawDeg, 0f, 1f, 0f)
            Matrix.multiplyMM(mvp, 0, projection, 0, view, 0)
            Matrix.multiplyMM(mvp, 0, mvp, 0, model, 0)

            val em = emergence()
            val verts = floatArrayOf(
                x0, y0, 0f, 0f, 1f,
                x1, y0, 0f, 1f, 1f,
                x0, y1, 0f, 0f, 0f,
                x0, y1, 0f, 0f, 0f,
                x1, y0, 0f, 1f, 1f,
                x1, y1, 0f, 1f, 0f,
            )
            GLES20.glUseProgram(personProgram)
            val quad = floatBufferOf(verts)
            val posLoc = GLES20.glGetAttribLocation(personProgram, "aPos")
            val uvLoc = GLES20.glGetAttribLocation(personProgram, "aUV")
            quad.position(0)
            GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, 20, quad)
            GLES20.glEnableVertexAttribArray(posLoc)
            quad.position(3)
            GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 20, quad)
            GLES20.glEnableVertexAttribArray(uvLoc)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(personProgram, "uMVP"), 1, false, mvp, 0)
            GLES20.glUniform1f(
                GLES20.glGetUniformLocation(personProgram, "uTime"),
                (System.nanoTime() / 1_000_000_000L).toFloat(),
            )
            GLES20.glUniform1f(GLES20.glGetUniformLocation(personProgram, "uEmergence"), em)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, personTexture)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(personProgram, "uTex"), 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        }

        private fun uploadPerson(bmp: Bitmap) {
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
                Timber.w(t, "AR person upload failed")
            }
        }

        private fun emergence(): Float {
            if (personFirstTsNanos == 0L) return 1f
            val p = ((System.nanoTime() - personFirstTsNanos) / 1.4e9f).coerceIn(0f, 1f)
            return p * p * (3f - 2f * p)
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
