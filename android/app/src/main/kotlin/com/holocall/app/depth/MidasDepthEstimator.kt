package com.holocall.app.depth

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.nnapi.NnApiDelegate
import timber.log.Timber
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A2 — REAL DEPTH: MiDaS Small (TFLite) running fully on the device.
 *
 * The model is fed a square RGB frame normalised with the ImageNet statistics
 * MiDaS was trained on, and returns an **inverse relative depth** map: brighter
 * = closer to the camera.
 *
 * Everything is shape-agnostic on purpose: the input/output tensor shapes are
 * read from the interpreter at load time (the published asset is expected to be
 * 1×256×256×3 in / 1×256×256 out, but NHWC ↔ NCHW and fp16 outputs are handled
 * too), so a re-exported model keeps working without touching the call site.
 *
 * Performance notes (weak phones are the target):
 * - one Interpreter instance, reused for the whole call,
 * - XNNPACK + a bounded thread count (max 4),
 * - NNAPI is attempted first and silently falls back to CPU,
 * - the caller throttles inference (~2 fps) and reuses the output bitmap.
 */
class MidasDepthEstimator(private val maxThreads: Int = 4) {

    /** What the interpreter told us about the model. */
    data class ModelInfo(
        val inputShape: List<Int>,
        val outputShape: List<Int>,
        val inputType: String,
        val outputType: String,
        val backend: String,
        val threads: Int,
        val inputWidth: Int,
        val inputHeight: Int,
        val channelsFirst: Boolean,
    )

    /** One depth estimate: normalised values 0..1 (1 = nearest) + a preview bitmap. */
    data class DepthMap(
        val width: Int,
        val height: Int,
        val values: FloatArray,
        val min: Float,
        val max: Float,
        val mean: Float,
        val variance: Float,
        val preview: Bitmap,
        val inferenceMs: Long,
    )

    private var interpreter: Interpreter? = null
    private var nnApi: NnApiDelegate? = null
    private var inputBuffer: ByteBuffer? = null
    private var outputBuffer: ByteBuffer? = null

    var info: ModelInfo? = null
        private set

    val isReady: Boolean get() = interpreter != null && info != null

    /**
     * Loads the model and validates that the input/output tensors are the kind
     * this class can feed (4-D float input, 2-D/3-D/4-D output).
     */
    fun load(modelFile: File): ModelInfo? {
        close()
        if (!modelFile.isFile || modelFile.length() <= 0L) {
            Timber.e("Depth model file missing or empty: ${modelFile.absolutePath}")
            return null
        }
        val threads = maxThreads.coerceIn(1, Runtime.getRuntime().availableProcessors())
        var backend = "CPU (XNNPACK)"
        val options = Interpreter.Options().apply {
            setNumThreads(threads)
            setUseXNNPACK(true)
        }
        // NNAPI first: many Mali/Adreno drivers run the convolution stack much
        // faster than the CPU. Any failure at all keeps the CPU path.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            try {
                val delegate = NnApiDelegate(NnApiDelegate.Options().apply { setAllowFp16(true) })
                options.addDelegate(delegate)
                nnApi = delegate
                backend = "NNAPI"
            } catch (error: Throwable) {
                Timber.w(error, "NNAPI unavailable, using CPU")
                nnApi = null
            }
        }
        val loaded = try {
            Interpreter(modelFile, options)
        } catch (error: Throwable) {
            Timber.w(error, "Interpreter init failed with $backend")
            // A delegate may reject a model that the CPU kernel set handles.
            nnApi?.close()
            nnApi = null
            backend = "CPU (XNNPACK)"
            try {
                Interpreter(
                    modelFile,
                    Interpreter.Options().apply {
                        setNumThreads(threads)
                        setUseXNNPACK(true)
                    },
                )
            } catch (second: Throwable) {
                Timber.e(second, "Depth model could not be loaded at all")
                return null
            }
        }

        val inTensor = loaded.getInputTensor(0)
        val outTensor = loaded.getOutputTensor(0)
        val inShape = inTensor.shape().toList()
        val outShape = outTensor.shape().toList()
        if (inShape.size != 4) {
            Timber.e("Unsupported depth model input rank: $inShape")
            loaded.close()
            return null
        }
        val channelsFirst = !(inShape[3] == 3 || inShape[3] == 1)
        val height = if (channelsFirst) inShape[2] else inShape[1]
        val width = if (channelsFirst) inShape[3] else inShape[2]
        if (width <= 0 || height <= 0) {
            Timber.e("Unsupported depth model input shape: $inShape")
            loaded.close()
            return null
        }

        val elements = inShape.fold(1) { acc, value -> acc * maxOf(value, 1) }
        // One direct buffer reused for every frame — no per-frame allocation.
        inputBuffer = ByteBuffer.allocateDirect(elements * 4).order(ByteOrder.nativeOrder())
        // Some LiteRT builds do not expose a FLOAT16 enum constant, so the
        // tensor type is compared by name — same result, no compile coupling.
        val outputIsFp16 = outTensor.dataType().name.equals("FLOAT16", ignoreCase = true)
        outputBuffer = if (outputIsFp16) {
            ByteBuffer.allocateDirect(outShape.fold(1) { acc, v -> acc * maxOf(v, 1) } * 2)
                .order(ByteOrder.nativeOrder())
        } else {
            ByteBuffer.allocateDirect(outShape.fold(1) { acc, v -> acc * maxOf(v, 1) } * 4)
                .order(ByteOrder.nativeOrder())
        }
        interpreter = loaded
        info = ModelInfo(
            inputShape = inShape,
            outputShape = outShape,
            inputType = inTensor.dataType().name,
            outputType = outTensor.dataType().name,
            backend = backend,
            threads = threads,
            inputWidth = width,
            inputHeight = height,
            channelsFirst = channelsFirst,
        )
        Timber.i("Depth model loaded: in=$inShape out=$outShape backend=$backend threads=$threads")
        return info
    }

    /** Alias kept for the diagnostics screen. */
    fun describe(): ModelInfo? = info

    /**
     * Runs MiDaS on [source] (any size) and returns a normalised depth map.
     * Returns null when the model is not loaded or the run failed.
     */
    fun estimate(source: Bitmap, reusePreview: Bitmap? = null): DepthMap? {
        val interpreter = interpreter ?: return null
        val info = info ?: return null
        val input = inputBuffer ?: return null
        val output = outputBuffer ?: return null
        if (source.isRecycled) return null

        val scaled = try {
            if (source.width == info.inputWidth && source.height == info.inputHeight) {
                source
            } else {
                Bitmap.createScaledBitmap(source, info.inputWidth, info.inputHeight, true)
            }
        } catch (error: Throwable) {
            Timber.w(error, "Depth preprocessing failed")
            return null
        }

        return try {
            val started = SystemClock.elapsedRealtime()
            val pixels = IntArray(info.inputWidth * info.inputHeight)
            scaled.getPixels(pixels, 0, info.inputWidth, 0, 0, info.inputWidth, info.inputHeight)
            input.clear()
            val floats = input.asFloatBuffer()
            floats.clear()
            // MiDaS preprocessing: RGB in 0..1, ImageNet mean/std normalisation.
            if (info.channelsFirst) {
                val plane = info.inputWidth * info.inputHeight
                for (index in pixels.indices) {
                    val pixel = pixels[index]
                    floats.put(index, ((pixel shr 16 and 0xFF) / 255f - 0.485f) / 0.229f)
                    floats.put(plane + index, ((pixel shr 8 and 0xFF) / 255f - 0.456f) / 0.224f)
                    floats.put(2 * plane + index, ((pixel and 0xFF) / 255f - 0.406f) / 0.225f)
                }
            } else {
                var offset = 0
                for (index in pixels.indices) {
                    val pixel = pixels[index]
                    floats.put(offset++, ((pixel shr 16 and 0xFF) / 255f - 0.485f) / 0.229f)
                    floats.put(offset++, ((pixel shr 8 and 0xFF) / 255f - 0.456f) / 0.224f)
                    floats.put(offset++, ((pixel and 0xFF) / 255f - 0.406f) / 0.225f)
                }
            }
            input.rewind()
            output.rewind()

            interpreter.run(input, output)
            val elapsed = SystemClock.elapsedRealtime() - started

            val raw = readOutput(output, info)
            buildDepthMap(raw, info, elapsed, reusePreview)
        } catch (error: Throwable) {
            Timber.w(error, "Depth inference failed")
            null
        } finally {
            if (scaled !== source) scaled.recycle()
        }
    }

    private fun readOutput(buffer: ByteBuffer, info: ModelInfo): FloatArray {
        val count = info.outputShape.fold(1) { acc, v -> acc * maxOf(v, 1) }
        val values = FloatArray(count)
        buffer.rewind()
        if (info.outputType == "FLOAT16") {
            val shorts = ShortArray(count)
            buffer.asShortBuffer().get(shorts)
            for (index in shorts.indices) {
                values[index] = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    android.util.Half.toFloat(shorts[index])
                } else {
                    // Manual IEEE-754 half decode for API 24/25 devices.
                    val bits = shorts[index].toInt() and 0xFFFF
                    val sign = if (bits and 0x8000 != 0) -1f else 1f
                    val exponent = (bits shr 10) and 0x1F
                    val mantissa = bits and 0x3FF
                    when {
                        exponent == 0 -> sign * mantissa * 5.9604645e-8f
                        exponent == 0x1F -> if (mantissa == 0) sign * Float.POSITIVE_INFINITY else Float.NaN
                        else -> sign * (1f + mantissa / 1024f) * Math.pow(2.0, (exponent - 15).toDouble()).toFloat()
                    }
                }
            }
        } else {
            buffer.asFloatBuffer().get(values)
        }
        return values
    }

    private fun buildDepthMap(
        raw: FloatArray,
        info: ModelInfo,
        elapsedMs: Long,
        reusePreview: Bitmap?,
    ): DepthMap? {
        if (raw.isEmpty()) return null
        val width = info.inputWidth
        val height = info.inputHeight
        if (raw.size < width * height) return null

        var min = Float.MAX_VALUE
        var max = -Float.MAX_VALUE
        var sum = 0.0
        for (index in 0 until width * height) {
            val value = raw[index]
            if (!value.isFinite()) continue
            if (value < min) min = value
            if (value > max) max = value
            sum += value
        }
        if (!min.isFinite() || !max.isFinite() || max - min < 1e-6f) {
            Timber.w("Depth output is constant (min=$min max=$max) — model gave no usable depth")
            return null
        }
        val range = max - min
        val normalised = FloatArray(width * height)
        var varianceSum = 0.0
        val mean = (sum / (width * height)).toFloat()
        for (index in 0 until width * height) {
            val value = ((raw[index] - min) / range).coerceIn(0f, 1f)
            normalised[index] = value
            val delta = value - 0.5f
            varianceSum += delta * delta
        }
        val variance = (varianceSum / (width * height)).toFloat()

        // 8-bit grayscale preview: the renderer uploads this as a depth texture
        // and the diagnostics screen shows it to the user.
        val preview = if (reusePreview != null &&
            !reusePreview.isRecycled &&
            reusePreview.width == width &&
            reusePreview.height == height
        ) {
            reusePreview
        } else {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        val pixels = IntArray(width * height)
        for (index in pixels.indices) {
            val shade = (normalised[index] * 255f).toInt().coerceIn(0, 255)
            pixels[index] = (0xFF shl 24) or (shade shl 16) or (shade shl 8) or shade
        }
        preview.setPixels(pixels, 0, width, 0, 0, width, height)

        return DepthMap(
            width = width,
            height = height,
            values = normalised,
            min = min,
            max = max,
            mean = mean,
            variance = variance,
            preview = preview,
            inferenceMs = elapsedMs,
        )
    }

    fun close() {
        try {
            interpreter?.close()
        } catch (_: Throwable) {
        }
        try {
            nnApi?.close()
        } catch (_: Throwable) {
        }
        interpreter = null
        nnApi = null
        inputBuffer = null
        outputBuffer = null
        info = null
    }
}
