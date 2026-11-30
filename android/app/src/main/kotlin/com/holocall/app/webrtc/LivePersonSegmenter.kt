package com.holocall.app.webrtc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.ImageSegmenter
import com.google.mediapipe.tasks.vision.core.ImageSegmenterOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Phase C — Holographic Presence: live background removal of the REMOTE
 * speaker's video with Google MediaPipe Image Segmenter (Apache-2.0).
 *
 * Model: SelfieSegmenter Landscape (144x256, float16) bundled from assets —
 * no network, no Play Services, fully on-device and free.
 *
 * Pipeline (mirrors FaceTrackingSink):
 *
 *   remote WebRTC frames (VideoSink)
 *     -> I420 planes copied synchronously on the callback thread
 *     -> (executor) NV21 -> JPEG -> Bitmap -> rotate -> scale to 256x144
 *     -> ImageSegmenter.segmentForVideo (RunningMode.VIDEO, GPU -> CPU)
 *     -> person confidence mask -> RGBA cut-out (background alpha = 0)
 *     -> onPerson(cutout, sourceAspect)  // fed into the hologram stage
 *
 * The [sourceAspect] is the rotated frame's true W/H — the renderer sizes
 * the hologram quad with it so a portrait video is never squashed.
 *
 * Robustness: GPU delegate falls back to CPU, init failure disables the
 * feature silently (the 3D avatar keeps rendering), empty masks keep the
 * previous cut-out, and per-frame errors are logged, never thrown. The
 * credentials/perf cost is bounded by the ~10 fps sampling cap.
 */
class LivePersonSegmenter(
    context: Context,
    private val onPerson: (cutout: Bitmap, sourceAspect: Float) -> Unit,
) {
    private var segmenter: ImageSegmenter? = null
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "holocall-personseg").apply { isDaemon = true }
    }

    @Volatile
    private var closed = false

    @Volatile
    private var lastSampleMs = 0L

    @Volatile
    private var lastVideoTsMs = 0L

    /** Attach this sink to the remote speaker's [org.webrtc.VideoTrack]. */
    val videoSink: VideoSink = VideoSink { frame -> onFrame(frame) }

    init {
        segmenter = try {
            ImageSegmenter.createFromOptions(context, buildOptions(Delegate.GPU))
        } catch (t: Throwable) {
            Timber.w(t, "LivePerson: GPU delegate init failed — CPU fallback")
            try {
                ImageSegmenter.createFromOptions(context, buildOptions(Delegate.CPU))
            } catch (t2: Throwable) {
                Timber.w(t2, "LivePerson: segmenter init failed — live presence disabled")
                null
            }
        }
        if (segmenter != null) Timber.i("LivePerson: segmenter ready (selfie_segmenter_landscape, VIDEO mode)")
    }

    private fun buildOptions(delegate: Delegate): ImageSegmenterOptions =
        ImageSegmenterOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath(MODEL_ASSET)
                    .setDelegate(delegate)
                    .build(),
            )
            .setRunningMode(RunningMode.VIDEO)
            .setOutputConfidenceMask(true)
            .setOutputCategoryMask(false)
            .build()

    private fun onFrame(frame: VideoFrame) {
        if (closed || segmenter == null) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSampleMs < SAMPLE_INTERVAL_MS) return // ~10 fps cap
        val tsMs = frame.timestampNs / 1_000_000L
        if (tsMs <= lastVideoTsMs) return // VIDEO mode: strictly increasing
        val i420 = try {
            frame.buffer.toI420()
        } catch (t: Throwable) {
            Timber.w(t, "LivePerson: toI420 failed")
            return
        } ?: return
        lastSampleMs = now
        lastVideoTsMs = tsMs

        // We own the converted buffer when it came from a texture frame.
        val owned = frame.buffer !is JavaI420Buffer
        val w = i420.width
        val h = i420.height
        val rotation = frame.rotation
        val yStride = i420.strideY
        val uStride = i420.strideU
        val vStride = i420.strideV
        val chromaW = (w + 1) / 2
        val chromaH = (h + 1) / 2
        val y = ByteArray(yStride * h)
        val u = ByteArray(uStride * chromaH)
        val v = ByteArray(vStride * chromaH)
        i420.dataY.rewind(); i420.dataY.get(y)
        i420.dataU.rewind(); i420.dataU.get(u)
        i420.dataV.rewind(); i420.dataV.get(v)
        if (owned) i420.release()

        executor.execute {
            if (closed) return@execute
            try {
                val rotated = decodeRotated(y, u, v, w, h, yStride, uStride, vStride, chromaW, chromaH, rotation)
                    ?: return@execute
                val srcAspect = rotated.width.toFloat() / rotated.height.toFloat()
                val scaled = Bitmap.createScaledBitmap(rotated, WORK_W, WORK_H, true)
                val cutout = segmentToCutout(scaled, tsMs) ?: return@execute
                onPerson(cutout, srcAspect)
            } catch (t: Throwable) {
                Timber.w(t, "LivePerson frame failed")
            }
        }
    }

    /** I420 planes -> NV21 -> JPEG -> Bitmap -> rotation applied. */
    private fun decodeRotated(
        y: ByteArray, u: ByteArray, v: ByteArray,
        w: Int, h: Int,
        yStride: Int, uStride: Int, vStride: Int,
        chromaW: Int, chromaH: Int,
        rotation: Int,
    ): Bitmap? {
        val nv21 = i420ToNv21(y, u, v, w, h, chromaW, chromaH, yStride, uStride, vStride)
        val jpeg = ByteArrayOutputStream().use { out ->
            YuvImage(nv21, ImageFormat.NV21, w, h, null)
                .compressToJpeg(Rect(0, 0, w, h), 85, out)
            out.toByteArray()
        }
        val raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return null
        if (rotation == 0) return raw
        val m = Matrix().apply { postRotate(rotation.toFloat()) }
        return try {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        } catch (_: Throwable) {
            raw
        }
    }

    /** I420 (planar) -> NV21 (Y + interleaved VU). */
    private fun i420ToNv21(
        y: ByteArray, u: ByteArray, v: ByteArray,
        w: Int, h: Int,
        chromaW: Int, chromaH: Int,
        yStride: Int, uStride: Int, vStride: Int,
    ): ByteArray {
        val out = ByteArray(w * h + chromaW * chromaH * 2)
        System.arraycopy(y, 0, out, 0, w * h)
        var pos = w * h
        for (row in 0 until chromaH) {
            for (col in 0 until chromaW) {
                out[pos++] = v[row * vStride + col]
                out[pos++] = u[row * uStride + col]
            }
        }
        return out
    }

    /** Run the segmenter and compose the person cut-out (alpha = confidence). */
    private fun segmentToCutout(scaled: Bitmap, tsMs: Long): Bitmap? {
        val seg = segmenter ?: return null
        val mpImage = BitmapImageBuilder(scaled).build()
        val result = try {
            seg.segmentForVideo(mpImage, tsMs)
        } catch (t: Throwable) {
            Timber.w(t, "LivePerson: segmentForVideo failed")
            return null
        }
        val masks = result.confidenceMask()
        if (masks.isNullOrEmpty()) return null
        // Landscape selfie model: single output (person). 2-output models
        // (e.g. the general variant) use channel 1 for the person.
        val personMask = if (masks.size > 1) masks[1] else masks[0]
        val mw = personMask.width
        val mh = personMask.height
        if (mw <= 0 || mh <= 0) return null
        val bb = personMask.byteBuffer
        bb.rewind()
        val isFloat = bb.remaining() == mw * mh * 4
        val floats = if (isFloat) bb.asFloatBuffer() else null

        val frame = if (scaled.width == mw && scaled.height == mh) scaled
        else Bitmap.createScaledBitmap(scaled, mw, mh, true)
        val pixels = IntArray(mw * mh)
        frame.getPixels(pixels, 0, mw, 0, 0, mw, mh)

        var personPixels = 0
        for (i in pixels.indices) {
            val conf: Float = if (isFloat) {
                (floats?.get(i) ?: 0f).coerceIn(0f, 1f)
            } else {
                (bb.get(i).toInt() and 0xFF) / 255f
            }
            val alpha = (conf * 255f).toInt()
            if (alpha > 60) personPixels++
            pixels[i] = (alpha shl 24) or (pixels[i] and 0x00FFFFFF)
        }
        // Nobody in frame — keep the previous cut-out on the stage.
        if (personPixels < (mw * mh) * 0.005f) return null

        val out = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, mw, 0, 0, mw, mh)
        return out
    }

    fun close() {
        closed = true
        executor.shutdownNow()
        try {
            segmenter?.close()
        } catch (_: Throwable) {
        }
        segmenter = null
    }

    companion object {
        private const val MODEL_ASSET = "models/selfie_segmenter_landscape.tflite"
        private const val SAMPLE_INTERVAL_MS = 100L // ~10 fps
        private const val WORK_W = 256 // SelfieSegmenter Landscape input
        private const val WORK_H = 144
    }
}
