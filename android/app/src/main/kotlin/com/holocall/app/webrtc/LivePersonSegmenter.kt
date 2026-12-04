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
 * The callback receives the person's cut-out ALREADY CROPPED to its bounding
 * box plus that box's aspect ratio in the original (un-stretched) frame, so
 * the renderer can stand the figure exactly on the projection base with the
 * real body proportions.
 *
 * Robustness: GPU delegate falls back to CPU, init failure disables the
 * feature silently (the 3D avatar keeps rendering), empty masks keep the
 * previous cut-out, and per-frame errors are logged, never thrown. The
 * CPU/GPU cost is bounded by a ~5 fps cap and one in-flight inference; slow
 * phones skip stale video frames instead of accumulating work and latency.
 */
class LivePersonSegmenter(
    context: Context,
    private val onPerson: (cutout: Bitmap, sourceAspect: Float, depth: Bitmap?) -> Unit,
    /**
     * A2 — real depth: called (throttled) with the latest cut-out; returns a
     * grayscale depth map produced on-device by MiDaS, or null when the model
     * is not available yet. Runs on the segmentation thread, never on the
     * WebRTC capture thread.
     */
    private val depthProvider: ((Bitmap) -> Bitmap?)? = null,
) {
    /** Depth is far heavier than segmentation, so it runs at ~2 fps. */
    private var lastDepthAtMs = 0L

    @Volatile
    private var lastDepth: Bitmap? = null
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

    /** Reused pixel buffer for the HD cut-out (see segmentToCutout). */
    private var sourcePixels = IntArray(0)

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
                        // The MODEL runs at 256x144, but the CUT-OUT is built from
                        // a much larger frame: a 256x144 face blown up to a phone
                        // screen is a blurry mask, not a person. The mask is
                        // upsampled onto the HD frame instead.
                        val work = Bitmap.createScaledBitmap(rotated, WORK_W, WORK_H, true)
                        val hd = hdFrame(rotated)
                        try {
                            val cut = segmentToCutout(work, hd, tsMs) ?: return@execute
                            val cutout = cut.first
                            try {
                                // A2: refresh the real depth map at ~2 fps and
                                // hand it to the hologram stage together with
                                // the cut-out it belongs to.
                                val provider = depthProvider
                                if (provider != null && tsMs - lastDepthAtMs >= DEPTH_INTERVAL_MS) {
                                    lastDepthAtMs = tsMs
                                    val depth = try {
                                        provider(cutout)
                                    } catch (t: Throwable) {
                                        Timber.w(t, "Depth provider failed")
                                        null
                                    }
                                    if (depth != null) lastDepth = depth
                                }
                                if (!closed) onPerson(cutout, cut.second, lastDepth) else cutout.recycle()
                            } catch (t: Throwable) {
                                cutout.recycle()
                                throw t
                            }
                        } finally {
                            if (work !== rotated && !work.isRecycled) work.recycle()
                            if (hd !== rotated && !hd.isRecycled) hd.recycle()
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

    /**
     * Run the segmenter and compose the person cut-out (alpha = confidence).
     *
     * Returns the cut-out CROPPED to the person's bounding box, plus the
     * aspect ratio that box has in the ORIGINAL (un-stretched) frame, because
     * the work buffer is a 256x144 stretch of the video frame:
     *
     *   aspect = cropW / cropH  (the crop is cut from the REAL frame)
     *
     * Cropping is what makes the hologram read as a standing person: the feet
     * of the figure land exactly on the quad's bottom edge (the projection
     * base) instead of floating in the middle of a full 16:9 frame.
     */
    /**
     * Apply the model's person mask to a HIGH-RESOLUTION frame.
     *
     * The old implementation cropped the 256x144 work bitmap, so the peer's
     * face arrived at the stage with ~160 pixels of height: exactly the
     * "smudged person" look this feature must not have. The mask stays small
     * (it is a mask), the pixels come from [hd].
     */
    private fun segmentToCutout(
        work: Bitmap,
        hd: Bitmap,
        tsMs: Long,
    ): Pair<Bitmap, Float>? {
        val seg = segmenter ?: return null
        val mpImage = BitmapImageBuilder(work).build()
        val result = try {
            seg.segmentForVideo(mpImage, tsMs)
        } catch (t: Throwable) {
            Timber.w(t, "LivePerson: segmentForVideo failed")
            return null
        }
        val masks = result.confidenceMasks().orElse(null)
        if (masks.isNullOrEmpty()) return null
        val personMask = if (masks.size > 1) masks[1] else masks[0]
        val floats = ByteBufferExtractor.extract(personMask).asFloatBuffer()
        val mw = work.width
        val mh = work.height
        if (floats.capacity() != mw * mh || mw <= 0 || mh <= 0) return null

        // Copy the mask out once (the extractor buffer is only valid for this
        // result) and find the person's bounding box in mask space.
        val mask = FloatArray(mw * mh)
        var minX = mw
        var minY = mh
        var maxX = -1
        var maxY = -1
        for (i in 0 until mask.size) {
            val conf = floats.get(i).coerceIn(0f, 1f)
            mask[i] = conf
            if (conf > 0.25f) {
                val x = i % mw
                val y = i / mw
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        // Nobody in frame — keep the previous cut-out on the stage.
        if (maxX < minX || maxY < minY) return null

        val hw = hd.width
        val hh = hd.height
        if (hw <= 0 || hh <= 0) return null
        val scaleX = hw.toFloat() / mw.toFloat()
        val scaleY = hh.toFloat() / mh.toFloat()

        // Pad the box in HD space so the silhouette edge is never clipped.
        val pad = ((2f * scaleX).toInt()).coerceAtLeast(2)
        val left = ((minX * scaleX).toInt() - pad).coerceAtLeast(0)
        val top = ((minY * scaleY).toInt() - pad).coerceAtLeast(0)
        val right = ((maxX * scaleX).toInt() + 1 + pad).coerceAtMost(hw)
        val bottom = ((maxY * scaleY).toInt() + 1 + pad).coerceAtMost(hh)
        val cw = right - left
        val ch = bottom - top
        if (cw < 8 || ch < 8) return null

        // Alpha = bilinear-upsampled person confidence, applied to the REAL
        // pixels of this frame (original resolution, original colours).
        // The pixel array is reused: at 720p a fresh IntArray is 1.2 MB per
        // frame, i.e. 6 MB/s of garbage at the 5 fps cap.
        if (sourcePixels.size < hw * hh) sourcePixels = IntArray(hw * hh)
        val source = sourcePixels
        hd.getPixels(source, 0, hw, 0, 0, hw, hh)
        val out = IntArray(cw * ch)
        val fx = mw - 1
        val fy = mh - 1
        var index = 0
        for (y in top until bottom) {
            val v = (y + 0.5f) / scaleY
            val y0 = v.toInt().coerceIn(0, fy)
            val y1 = (y0 + 1).coerceAtMost(fy)
            val wy = (v - y0).coerceIn(0f, 1f)
            for (x in left until right) {
                val u = (x + 0.5f) / scaleX
                val x0 = u.toInt().coerceIn(0, fx)
                val x1 = (x0 + 1).coerceAtMost(fx)
                val wx = (u - x0).coerceIn(0f, 1f)
                val topRow = y0 * mw
                val bottomRow = y1 * mw
                val a00 = mask[topRow + x0]
                val a10 = mask[topRow + x1]
                val a01 = mask[bottomRow + x0]
                val a11 = mask[bottomRow + x1]
                val conf = (a00 * (1f - wx) + a10 * wx) * (1f - wy) +
                    (a01 * (1f - wx) + a11 * wx) * wy
                val alpha = (conf.coerceIn(0f, 1f) * 255f).toInt()
                val pixel = source[y * hw + x]
                out[index++] = (alpha shl 24) or (pixel and 0x00FFFFFF)
            }
        }

        val cutout = try {
            Bitmap.createBitmap(out, 0, cw, cw, ch, Bitmap.Config.ARGB_8888)
        } catch (t: Throwable) {
            Timber.w(t, "LivePerson: cut-out bitmap failed")
            return null
        }
        // The HD crop keeps the source's true proportions.
        val aspect = cw.toFloat() / ch.toFloat()
        return Pair(cutout, aspect.coerceIn(0.30f, 2.40f))
    }

    /**
     * The frame the cut-out pixels come from: the original, bounded so a 4K
     * capture cannot allocate tens of megabytes per frame.
     */
    private fun hdFrame(rotated: Bitmap): Bitmap {
        val longest = maxOf(rotated.width, rotated.height)
        if (longest <= CUTOUT_MAX_SIDE) return rotated
        val factor = CUTOUT_MAX_SIDE.toFloat() / longest
        val w = (rotated.width * factor).toInt().coerceAtLeast(2)
        val h = (rotated.height * factor).toInt().coerceAtLeast(2)
        return Bitmap.createScaledBitmap(rotated, w, h, true)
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
        /** Longest side of the frame the cut-out pixels are taken from. */
        private const val CUTOUT_MAX_SIDE = 720
    }
}

/** A2 — depth inference cadence for the live person (~2 fps). */
private const val DEPTH_INTERVAL_MS = 500L
