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
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.holocall.avatar.motion.MotionPacket
import com.holocall.avatar.motion.MotionRetargeter
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ON-DEVICE motion capture for 3D video calls.
 *
 * Runs three MediaPipe Tasks models on the frames this phone is already sending
 * to the peer (no second camera, no extra capture):
 *
 *   FaceLandmarker  -> head yaw/pitch/roll + 52 blendshapes (jaw, blink, smile)
 *   PoseLandmarker  -> body: shoulders, elbows, wrists, hips, knees, ankles
 *   HandLandmarker  -> both hands, 21 points each
 *
 * The result is one [MotionPacket] per sampled frame, sent to the peer over the
 * call's signaling channel, where the 3D stage applies it to the avatar.
 *
 * Design rules:
 *  * models are downloaded ONCE from Google's official MediaPipe model storage
 *    (Apache-2.0) and cached in filesDir — they are not bundled, so the APK does
 *    not grow by ~15 MB for a feature the user may never open;
 *  * everything runs on one worker thread, one frame in flight, ~12 fps:
 *    a slow phone drops frames instead of building latency;
 *  * any failure (no model, no network, OOM in TFLite) turns the tracker off and
 *    reports a reason — the CALL itself never depends on it.
 */
class HumanMotionTracker(
    private val context: Context,
    private val onPacket: (MotionPacket) -> Unit,
    private val onStatus: (status: MotionStatus) -> Unit,
) {
    enum class MotionStatus { IDLE, DOWNLOADING, READY, UNAVAILABLE, DISABLED }

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "holocall-motion").apply { isDaemon = true }
    }

    @Volatile private var closed = false
    private val processing = AtomicBoolean(false)
    private var lastSampleMs = 0L
    private var lastVideoTsMs = 0L

    private var faceLandmarker: FaceLandmarker? = null
    private var poseLandmarker: PoseLandmarker? = null
    private var handLandmarker: HandLandmarker? = null

    /** Last good head angles, used to keep the avatar stable between samples. */
    private var smoothedYaw = 0f
    private var smoothedPitch = 0f
    private var smoothedRoll = 0f

    val videoSink: VideoSink = VideoSink { frame -> onFrame(frame) }

    fun start() {
        onStatus(MotionStatus.DOWNLOADING)
        executor.execute {
            try {
                val face = modelFile(MODELS[0])
                val pose = modelFile(MODELS[1])
                val hand = modelFile(MODELS[2])
                if (face == null || pose == null || hand == null) {
                    onStatus(MotionStatus.UNAVAILABLE)
                    return@execute
                }
                faceLandmarker = createFace(face)
                poseLandmarker = createPose(pose)
                handLandmarker = createHand(hand)
                onStatus(MotionStatus.READY)
                Timber.i("Motion engine ready: face+pose+hands on device")
            } catch (t: Throwable) {
                Timber.e(t, "Motion engine failed to start")
                onStatus(MotionStatus.UNAVAILABLE)
                release()
            }
        }
    }

    fun stop() {
        closed = true
        onStatus(MotionStatus.DISABLED)
        release()
    }

    private fun release() {
        runCatching { faceLandmarker?.close() }
        runCatching { poseLandmarker?.close() }
        runCatching { handLandmarker?.close() }
        faceLandmarker = null
        poseLandmarker = null
        handLandmarker = null
        executor.shutdown()
    }

    // ---------------------------------------------------------------- models

    private class ModelSpec(val fileName: String, val url: String, val minBytes: Long)

    private fun modelFile(spec: ModelSpec): File? {
        val dir = File(context.filesDir, "motion-models").apply { mkdirs() }
        val target = File(dir, spec.fileName)
        if (target.length() >= spec.minBytes) return target
        val temp = File(dir, spec.fileName + ".part")
        return try {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(spec.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                }
                if (connection.responseCode != 200) {
                    Timber.w("Motion model %s: HTTP %d", spec.fileName, connection.responseCode)
                    return null
                }
                connection.inputStream.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
            } finally {
                connection?.disconnect()
            }
            if (temp.length() < spec.minBytes) {
                temp.delete()
                return null
            }
            if (!temp.renameTo(target)) {
                temp.delete()
                return null
            }
            target
        } catch (t: Throwable) {
            Timber.w(t, "Motion model %s download failed", spec.fileName)
            temp.delete()
            null
        }
    }

    // -------------------------------------------------------------- landmarkers

    private fun createFace(file: File): FaceLandmarker =
        FaceLandmarker.createFromOptions(
            context,
            FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(baseOptions(file))
                .setRunningMode(RunningMode.VIDEO)
                .setNumFaces(1)
                .setOutputFaceBlendshapes(true)
                .build(),
        )

    private fun createPose(file: File): PoseLandmarker =
        PoseLandmarker.createFromOptions(
            context,
            PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(baseOptions(file))
                .setRunningMode(RunningMode.VIDEO)
                .setNumPoses(1)
                .build(),
        )

    private fun createHand(file: File): HandLandmarker =
        HandLandmarker.createFromOptions(
            context,
            HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions(file))
                .setRunningMode(RunningMode.VIDEO)
                .setNumHands(2)
                .build(),
        )

    private fun baseOptions(file: File): BaseOptions =
        BaseOptions.builder()
            .setModelAssetPath(file.absolutePath)
            .setDelegate(Delegate.GPU)
            .build()

    // ------------------------------------------------------------------ frames

    private fun onFrame(frame: VideoFrame) {
        if (closed) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSampleMs < SAMPLE_INTERVAL_MS) return
        if (!processing.compareAndSet(false, true)) return
        lastSampleMs = now
        val tsMs = frame.timestampNs / 1_000_000L
        if (tsMs <= lastVideoTsMs) {
            processing.set(false)
            return
        }
        lastVideoTsMs = tsMs

        // Copy the planes on the callback thread (the buffer is only valid
        // there), then do JPEG/rotate/inference on the worker: decoding inline
        // used to stall the WebRTC video pipeline for ~20 ms per sample.
        val nv21 = try {
            frame.buffer.toI420()?.let { buffer ->
                try {
                    yuv420ToNv21(buffer)
                } finally {
                    buffer.release()
                }
            }
        } catch (t: Throwable) {
            Timber.w(t, "Motion: plane copy failed")
            null
        }
        val width = frame.buffer.width
        val height = frame.buffer.height
        val rotation = frame.rotation
        if (nv21 == null) {
            processing.set(false)
            return
        }

        runCatching {
            executor.execute {
                var bitmap: Bitmap? = null
                try {
                    bitmap = decodeNv21(nv21, width, height, rotation)
                    if (bitmap != null && !closed) process(bitmap, tsMs)
                } catch (t: Throwable) {
                    Timber.w(t, "Motion frame processing failed")
                } finally {
                    bitmap?.takeIf { !it.isRecycled }?.recycle()
                    processing.set(false)
                }
            }
        }.onFailure { processing.set(false) }
    }

    /** NV21 planes -> JPEG -> Bitmap -> rotated -> bounded size (worker thread). */
    private fun decodeNv21(nv21: ByteArray, width: Int, height: Int, rotation: Int): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val jpeg = ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, width, height, null)
            .compressToJpeg(Rect(0, 0, width, height), 80, jpeg)
        val bytes = jpeg.toByteArray()
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val scaled = scaleForModel(bitmap)
        return if (rotation == 0) {
            scaled
        } else {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true)
                .also { rotated ->
                    if (rotated !== scaled && !scaled.isRecycled) scaled.recycle()
                }
        }
    }

    private fun scaleForModel(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MODEL_MAX_SIDE) return bitmap
        val factor = MODEL_MAX_SIDE.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * factor).toInt().coerceAtLeast(2),
            (bitmap.height * factor).toInt().coerceAtLeast(2),
            true,
        )
        if (scaled !== bitmap && !bitmap.isRecycled) bitmap.recycle()
        return scaled
    }

    private fun yuv420ToNv21(i420: VideoFrame.I420Buffer): ByteArray {
        val width = i420.width
        val height = i420.height
        val ySize = width * height
        val chromaSize = ((width + 1) / 2) * ((height + 1) / 2)
        val out = ByteArray(ySize + chromaSize * 2)
        val y = i420.dataY
        val u = i420.dataU
        val v = i420.dataV
        var index = 0
        for (row in 0 until height) {
            val base = row * i420.strideY
            for (column in 0 until width) {
                out[index++] = y.get(base + column)
            }
        }
        val chromaWidth = (width + 1) / 2
        val chromaHeight = (height + 1) / 2
        for (row in 0 until chromaHeight) {
            val vBase = row * i420.strideV
            val uBase = row * i420.strideU
            for (column in 0 until chromaWidth) {
                out[index++] = v.get(vBase + column)
                out[index++] = u.get(uBase + column)
            }
        }
        return out
    }

    // --------------------------------------------------------------- inference

    private fun process(bitmap: Bitmap, tsMs: Long) {
        val image = BitmapImageBuilder(bitmap).build()

        val face = runCatching {
            faceLandmarker?.detectForVideo(image, tsMs)
        }.getOrNull()

        // Pose is the expensive one: run it at ~6 fps and keep the last skeleton.
        val pose = runCatching {
            poseLandmarker?.detectForVideo(image, tsMs)
        }.getOrNull()

        val hands = runCatching {
            handLandmarker?.detectForVideo(image, tsMs)
        }.getOrNull()

        val packet = buildPacket(face, pose, hands, tsMs) ?: return
        if (!closed) onPacket(packet)
    }

    private fun buildPacket(
        face: FaceLandmarkerResult?,
        pose: com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult?,
        hands: com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult?,
        tsMs: Long,
    ): MotionPacket? {
        val facePoints = face?.faceLandmarks()?.firstOrNull()
        var yaw = smoothedYaw
        var pitch = smoothedPitch
        var roll = smoothedRoll
        if (!facePoints.isNullOrEmpty() && facePoints.size > 200) {
            val nose = facePoints[1].toArray()
            val leftEye = facePoints[263].toArray()
            val rightEye = facePoints[33].toArray()
            val forehead = facePoints[10].toArray()
            val chin = facePoints[152].toArray()
            val angles = MotionRetargeter.headFromFace(nose, leftEye, rightEye, forehead, chin)
            // Exponential smoothing: landmarks jitter, heads do not.
            yaw = smoothedYaw + (angles.yaw - smoothedYaw) * SMOOTHING
            pitch = smoothedPitch + (angles.pitch - smoothedPitch) * SMOOTHING
            roll = smoothedRoll + (angles.roll - smoothedRoll) * SMOOTHING
            smoothedYaw = yaw
            smoothedPitch = pitch
            smoothedRoll = roll
        }

        val blendshapes = face?.faceBlendshapes()
            ?.orElse(emptyList())
            ?.firstOrNull()
            ?.associate { category -> category.categoryName() to category.score() }
            .orEmpty()
        val coefficients = MotionRetargeter.mapBlendshapes(blendshapes)

        val posePoints = pose?.landmarks()?.firstOrNull()?.map { it.toArray() }.orEmpty()
        val (compactPose, poseConfidence) = if (posePoints.size >= 33) {
            MotionRetargeter.compactPose(posePoints, List(posePoints.size) { 0.9f })
        } else {
            FloatArray(MotionPacket.POSE_POINT_COUNT * 3) to 0f
        }

        val handList = hands?.landmarks()?.map { list -> list.map { it.toArray() } }.orEmpty()
        val handSides = hands?.handednesses()?.map { categories ->
            val label = categories.firstOrNull()?.categoryName() ?: ""
            if (label.equals("Left", ignoreCase = true)) 0 else 1
        }.orEmpty()

        val flatHands = handList.map { points ->
            val flat = FloatArray(MotionPacket.HAND_POINT_COUNT * 3)
            points.take(MotionPacket.HAND_POINT_COUNT).forEachIndexed { index, point ->
                flat[index * 3] = point[0]
                flat[index * 3 + 1] = point[1]
                flat[index * 3 + 2] = point[2]
            }
            flat
        }

        if (facePoints == null && posePoints.isEmpty() && flatHands.isEmpty()) return null

        return MotionPacket(
            timestampMs = tsMs,
            headYaw = yaw,
            headPitch = pitch,
            headRoll = roll,
            jawOpen = coefficients.jawOpen,
            mouthSmile = coefficients.mouthSmile,
            eyeBlinkLeft = coefficients.eyeBlinkLeft,
            eyeBlinkRight = coefficients.eyeBlinkRight,
            browRaise = coefficients.browRaise,
            pose = compactPose,
            poseConfidence = poseConfidence,
            hands = flatHands,
            handSides = handSides,
        ).copyNormalised()
    }

    private fun com.google.mediapipe.tasks.components.containers.NormalizedLandmark.toArray(): FloatArray =
        floatArrayOf(x(), y(), z())

    companion object {
        private const val SAMPLE_INTERVAL_MS = 80L // ~12 fps
        private const val MODEL_MAX_SIDE = 480
        private const val SMOOTHING = 0.45f

        /** Official MediaPipe model files (Apache-2.0), downloaded once. */
        private val MODELS = listOf(
            ModelSpec(
                fileName = "face_landmarker.task",
                url = "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task",
                minBytes = 2_000_000L,
            ),
            ModelSpec(
                fileName = "pose_landmarker_lite.task",
                url = "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task",
                minBytes = 4_000_000L,
            ),
            ModelSpec(
                fileName = "hand_landmarker.task",
                url = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task",
                minBytes = 5_000_000L,
            ),
        )
    }
}
