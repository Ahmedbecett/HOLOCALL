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

/**
 * Phase B2 — live facial presence.
 *
 * Sits on the LOCAL WebRTC video track (CPU I420 frames from the Camera1
 * capturer), samples ~8 fps, detects the local user's head yaw / roll /
 * smile with ML Kit (bundled model, no Play Services needed) and reports
 * it so the PEER's hologram mirrors the real person:
 *
 *   camera frames -> I420 -> NV21 -> JPEG -> Bitmap -> ML Kit
 *                 -> (eulerY, eulerZ, smilingProbability)
 *
 * The mouth itself stays voice-driven (MicLevelMeter, Phase B1) which is
 * tighter than per-frame lips analysis on a call budget.
 *
 * Everything degrades gracefully: any failure simply means no presence
 * updates are sent — the call and hologram keep working.
 */
class FaceTrackingSink(
    private val onPresence: (yaw: Float, roll: Float, smile: Float) -> Unit,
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

    @Volatile
    private var closed = false

    override fun onFrame(frame: VideoFrame) {
        if (closed) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSampleMs < 110) return // ~8 fps is plenty
        val buffer = frame.buffer as? JavaI420Buffer ?: return // texture frames unsupported
        lastSampleMs = now

        val w = buffer.width
        val h = buffer.height
        val yStride = buffer.strideY
        val uStride = buffer.strideU
        val vStride = buffer.strideV
        val chromaW = (w + 1) / 2
        val chromaH = (h + 1) / 2

        val y = ByteArray(yStride * h)
        val u = ByteArray(uStride * chromaH)
        val v = ByteArray(vStride * chromaH)
        buffer.dataY.rewind(); buffer.dataY.get(y)
        buffer.dataU.rewind(); buffer.dataU.get(u)
        buffer.dataV.rewind(); buffer.dataV.get(v)
        val rotation = frame.rotation

        executor.execute {
            if (closed) return@execute
            try {
                val nv21 = i420ToNv21(y, u, v, w, h, yStride, uStride, vStride, chromaW, chromaH)
                val jpeg = ByteArrayOutputStream().use { out ->
                    YuvImage(nv21, ImageFormat.NV21, w, h, null)
                        .compressToJpeg(Rect(0, 0, w, h), 85, out)
                    out.toByteArray()
                }
                val raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return@execute
                val rotated = rotate(raw, rotation)
                if (closed) { return@execute }
                // NOTE: bitmaps are handed to ML Kit and left to the GC —
                // recycling before process() completes would race the detector.
                detector.process(InputImage.fromBitmap(rotated, 0))
                    .addOnSuccessListener { faces ->
                        val face = faces.firstOrNull() ?: return@addOnSuccessListener
                        val yaw = (face.eulerY ?: 0).toFloat().coerceIn(-35f, 35f)
                        val roll = (face.eulerZ ?: 0).toFloat().coerceIn(-35f, 35f)
                        val smile = face.smilingProbability.coerceIn(0f, 1f)
                        onPresence(yaw, roll, smile)
                    }
                    .addOnFailureListener { Timber.w("FaceTracking: ${it.message}") }
            } catch (t: Throwable) {
                Timber.w(t, "FaceTracking frame failed")
            }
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
