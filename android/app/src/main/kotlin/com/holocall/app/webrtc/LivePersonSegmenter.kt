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
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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
 * CPU/GPU cost is bounded by a ~5 fps cap and one in-flight inference; slow
 * phones skip stale video frames instead of accumulating work and latency.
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

    /** Only one decoded/segmented frame may be queued or running at a time. */
    private val processing = AtomicBoolean(false)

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

    private fun buildOptions(delegate: Delegate): ImageSegmenter.ImageSegmenterOptions =
        ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath(MODEL_ASSET)
                    .setDelegate(delegate)
                    .build(),
            )
            .setRunningMode(RunningMode.VIDEO)
            .setOutputConfidenceMasks(true)
            .setOutputCategoryMask(false)
            .build()

    private fun onFrame(frame: VideoFrame) {
        if (closed || segmenter == null) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSampleMs < SAMPLE_INTERVAL_MS) return // ~5 fps cap
        val tsMs = frame.timestampNs / 1_000_000L
        if (tsMs <= lastVideoTsMs) return // VIDEO mode: strictly increasing
        if (!processing.compareAndSet(false, true)) return // drop frames while segmentation is busy
        val i420 = try {
            frame.buffer.toI420()
        } catch (t: Throwable) {
            processing.set(false)
            Timber.w(t, "LivePerson: toI420 failed")
            return
        }
        if (i420 == null) {
            processing.set(false)
            return
        }
        lastSampleMs = now
        lastVideoTsMs = tsMs

        val w = i420.width
        val h = i420.height
        val rotation = frame.rotation
        val yStride = i420.strideY
        val uStride = i420.strideU
        val vStride = i420.strideV
        val chromaW = (w + 1) / 2
        val chromaH = (h + 1) / 2
        val planes = try {
            val y = ByteArray(yStride * h)
            val u = ByteArray(uStride * chromaH)
            val v = ByteArray(vStride * chromaH)
            val yData = i420.dataY.duplicate().apply { rewind() }
            val uData = i420.dataU.duplicate().apply { rewind() }
            val vData = i420.dataV.duplicate().apply { rewind() }
            yData.get(y)
            uData.get(u)
            vData.get(v)
            Triple(y, u, v)
        } catch (t: Throwable) {
            processing.set(false)
            Timber.w(t, "LivePerson: I420 plane copy failed")
            return
        } finally {
            // toI420() returns a reference the caller must release, including direct I420 buffers.
            i420.release()
        }
        val (y, u, v) = planes

        try {
            executor.execute {
                if (closed) {
                    processing.set(false)
                    return@execute
                }
                try {
                    val rotated = decodeRotated(y, u, v, w, h, yStride, uStride, vStride, chromaW, chromaH, rotation)
                        ?: return@execute
                    try {
                        val srcAspect = rotated.width.toFloat() / rotated.height.toFloat()
                        val scaled = Bitmap.createScaledBitmap(rotated, WORK_W, WORK_H, true)
                        try {
                            val cutout = segmentToCutout(scaled, tsMs) ?: return@execute
                            try {
                                if (!closed) onPerson(cutout, srcAspect) else cutout.recycle()
                            } catch (t: Throwable) {
                                cutout.recycle()
                                throw t
                            }
                        } finally {
                            if (scaled !== rotated && !scaled.isRecycled) scaled.recycle()
                        }
                    } finally {
                        if (!rotated.isRecycled) rotated.recycle()
                    }
                } catch (t: Throwable) {
                    Timber.w(t, "LivePerson frame failed")
                } finally {
                    processing.set(false)
                }
            }
        } catch (t: Throwable) {
            processing.set(false)
            Timber.w(t, "LivePerson segmentation executor unavailable")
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
                .compressToJpeg(Rect(0, 0, w, h), 75, out)
            out.toByteArray()
        }
        val raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return null
        if (rotation == 0) return raw
        val m = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = try {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        } catch (_: Throwable) {
            raw
        }
        if (rotated !== raw && !raw.isRecycled) raw.recycle()
        return rotated
    }

    /** I420 (planar) -> NV21 (Y + interleaved VU). */
    private fun i420ToNv21(
        y: ByteArray, u: ByteArray, v: ByteArray,
        w: Int, h: Int,
        chromaW: Int, chromaH: Int,
        yStride: Int, uStride: Int, vStride: Int,
    ): ByteArray {
        val out = ByteArray(w * h + chromaW * chromaH * 2)
        var pos = 0
        for (row in 0 until h) {
            System.arraycopy(y, row * yStride, out, pos, w)
            pos += w
        }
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
        val masks = result.confidenceMasks().orElse(null)
        if (masks.isNullOrEmpty()) return null
        // Official selfie-segmenter semantics: a SINGLE mask is the person's
        // foreground confidence; multi-mask models use [background, person]
        // so channel 1 is the person.
        val personMask = if (masks.size > 1) masks[1] else masks[0]
        val floats = ByteBufferExtractor.extract(personMask).asFloatBuffer()
        val mw = scaled.width
        val mh = scaled.height
        if (floats.capacity() != mw * mh || mw <= 0 || mh <= 0) return null

        val frame = scaled
        val pixels = IntArray(mw * mh)
        frame.getPixels(pixels, 0, mw, 0, 0, mw, mh)

        var personPixels = 0
        for (i in pixels.indices) {
            val conf: Float = floats.get(i).coerceIn(0f, 1f)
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
        private const val SAMPLE_INTERVAL_MS = 200L // ~5 fps; slow devices drop extra frames
        private const val WORK_W = 256 // SelfieSegmenter Landscape input
        private const val WORK_H = 144
    }
}
