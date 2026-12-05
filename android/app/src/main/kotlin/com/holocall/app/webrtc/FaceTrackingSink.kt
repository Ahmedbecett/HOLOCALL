package com.holocall.app.webrtc

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Phase B2 — live facial presence.
 *
 * Sits on the LOCAL WebRTC video track (CPU I420 frames from the Camera1
 * capturer), samples ~4 fps, detects the local user's head yaw / pitch / roll,
 * eye openness and smile with ML Kit (bundled model, no Play Services needed)
 * and reports subtle facial motion for the PEER's hologram:
 *
 * camera frames -> I420 -> NV21 -> JPEG -> Bitmap -> ML Kit
 *                 -> (eulerY, eulerX, eulerZ, eye openness, smile)
 *
 * Work is capped at ~4 samples/second and has a single-frame in-flight guard,
 * so slower phones drop stale samples instead of building a memory/CPU queue.
 *
 * The mouth itself stays voice-driven (WebRTC local audio stats, Phase B1) which is
 * tighter than per-frame lips analysis on a call budget.
 *
 * Everything degrades gracefully: any failure simply means no presence
 * updates are sent — the call and hologram keep working.
 */
class FaceTrackingSink(
    private val onPresence: (
        yaw: Float, roll: Float, smile: Float,
        pitch: Float, leftEyeOpen: Float, rightEyeOpen: Float,
    ) -> Unit,
) : VideoSink {

    private val detector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.25f)
                .build(),
        )
    }

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "holocall-facetrack").apply { isDaemon = true }
    }

    @Volatile
    private var lastSampleMs = 0L

    /** Drop frames while a previous ML Kit inference is still running. */
    private val processing = AtomicBoolean(false)

    @Volatile
    private var closed = false

    override fun onFrame(frame: VideoFrame) {
        if (closed) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSampleMs < 250) return // ~4 fps is enough for subtle presence cues.
        val buffer = frame.buffer as? JavaI420Buffer ?: return // texture frames unsupported
        if (!processing.compareAndSet(false, true)) return // never build an inference backlog
        val w = buffer.width
        val h = buffer.height
        val yStride = buffer.strideY
        val uStride = buffer.strideU
        val vStride = buffer.strideV
        val chromaW = (w + 1) / 2
        val chromaH = (h + 1) / 2
        val planes = try {
            val y = ByteArray(yStride * h)
            val u = ByteArray(uStride * chromaH)
            val v = ByteArray(vStride * chromaH)
            val yData = buffer.dataY.duplicate().apply { rewind() }
            val uData = buffer.dataU.duplicate().apply { rewind() }
            val vData = buffer.dataV.duplicate().apply { rewind() }
            yData.get(y)
            uData.get(u)
            vData.get(v)
            Triple(y, u, v)
        } catch (t: Throwable) {
            processing.set(false)
            Timber.w(t, "FaceTracking: I420 plane copy failed")
            return
        }
        lastSampleMs = now
        val (y, u, v) = planes
        val rotation = frame.rotation

        try {
            executor.execute {
                if (closed) {
                    processing.set(false)
                    return@execute
                }
                var bitmapToRecycle: Bitmap? = null
                try {
                    val nv21 = i420ToNv21(y, u, v, w, h, yStride, uStride, vStride, chromaW, chromaH)
                    val jpeg = ByteArrayOutputStream().use { out ->
                        YuvImage(nv21, ImageFormat.NV21, w, h, null)
                            .compressToJpeg(Rect(0, 0, w, h), 75, out)
                        out.toByteArray()
                    }
                    val options = BitmapFactory.Options().apply { inSampleSize = 2 }
                    val rawBitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
                    if (rawBitmap == null || closed) {
                        rawBitmap?.recycle()
                        processing.set(false)
                        return@execute
                    }
                    bitmapToRecycle = rawBitmap
                    val inputBitmap = rotate(rawBitmap, rotation)
                    if (inputBitmap !== rawBitmap) rawBitmap.recycle()
                    bitmapToRecycle = inputBitmap

                    // Keep one ML Kit frame in flight; slow devices drop samples rather than accumulating work.
                    detector.process(InputImage.fromBitmap(inputBitmap, 0))
                        .addOnSuccessListener { faces ->
                            val face = faces.firstOrNull() ?: return@addOnSuccessListener
                            val yaw = face.headEulerAngleY.coerceIn(-35f, 35f)
                            val roll = face.headEulerAngleZ.coerceIn(-35f, 35f)
                            val smile = (face.smilingProbability ?: 0f).coerceIn(0f, 1f)
                            val pitch = face.headEulerAngleX.coerceIn(-25f, 25f)
                            val leftEyeOpen = (face.leftEyeOpenProbability ?: 1f).coerceIn(0f, 1f)
                            val rightEyeOpen = (face.rightEyeOpenProbability ?: 1f).coerceIn(0f, 1f)
                            onPresence(yaw, roll, smile, pitch, leftEyeOpen, rightEyeOpen)
                        }
                        .addOnFailureListener { Timber.w("FaceTracking: ${it.message}") }
                        .addOnCompleteListener {
                            processing.set(false)
                            inputBitmap.takeIf { !it.isRecycled }?.recycle()
                        }
                    bitmapToRecycle = null // the ML Kit completion callback owns this bitmap now
                } catch (t: Throwable) {
                    processing.set(false)
                    bitmapToRecycle?.takeIf { !it.isRecycled }?.recycle()
                    Timber.w(t, "FaceTracking frame failed")
                }
            }
        } catch (t: Throwable) {
            processing.set(false)
            Timber.w(t, "FaceTracking executor unavailable")
        }
    }

    fun close() {
        closed = true
        executor.shutdownNow()
        try {
            detector.close()
        } catch (_: Throwable) {
        }
    }

    private fun rotate(src: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return src
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return try {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        } catch (_: Throwable) {
            src
        }
    }

    /** Interleave planar I420 (with strides) into packed NV21. */
    private fun i420ToNv21(
        y: ByteArray, u: ByteArray, v: ByteArray,
        w: Int, h: Int,
        yStride: Int, uStride: Int, vStride: Int,
        chromaW: Int, chromaH: Int,
    ): ByteArray {
        val out = ByteArray(w * h + 2 * chromaW * chromaH)
        var o = 0
        for (row in 0 until h) {
            System.arraycopy(y, row * yStride, out, o, w)
            o += w
        }
        for (row in 0 until chromaH) {
            val uvRow = row * vStride
            val uuRow = row * uStride
            for (col in 0 until chromaW) {
                out[o++] = v[uvRow + col]         // V first for NV21
                out[o++] = u[uuRow + col]         // then U
            }
        }
        return out
    }
}
