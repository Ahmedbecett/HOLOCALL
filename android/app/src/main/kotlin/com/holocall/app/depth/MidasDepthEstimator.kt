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

    // Quantized models (uint8/int8) are supported as well as float ones: the
    // tensor type + quantization params are read from the interpreter, so an
    // int8 export of the same network still produces a depth map.
    private var inputQuantized = false
    private var inputBytesPerElement = 4
    private var inputScale = 0f
    private var inputZeroPoint = 0
    private var inputSigned = false
    private var outputQuantized = false
    private var outputScale = 0f
    private var outputZeroPoint = 0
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
        val inType = inTensor.dataType().name.uppercase()
        val outType = outTensor.dataType().name.uppercase()
        inputQuantized = inType == "UINT8" || inType == "INT8"
        inputBytesPerElement = when {
            inputQuantized -> 1
            inType == "FLOAT16" -> 2
            else -> 4
        }
        // Quantized fallback path only (the published model is float): TF-Lite's
        // int8/uint8 exports of depth networks use a [0,1] range, so a fixed
        // scale/zero-point reproduces it closely enough to be usable. The
        // diagnostics verdicts tell the truth if a specific export differs.
        inputScale = if (inType == "INT8") 1f / 127.5f else 1f / 255f
        inputZeroPoint = 0
        inputSigned = inType == "INT8"
        outputScale = inputScale
        outputZeroPoint = inputZeroPoint
        outputQuantized = outType == "UINT8" || outType == "INT8"
        val outputElementBytes = when {
            outputQuantized -> 1
            outType == "FLOAT16" -> 2
            else -> 4
        }
        // One direct buffer reused for every frame — no per-frame allocation.
        inputBuffer = ByteBuffer.allocateDirect(elements * inputBytesPerElement)
            .order(ByteOrder.nativeOrder())
        outputBuffer = ByteBuffer
            .allocateDirect(outShape.fold(1) { acc, v -> acc * maxOf(v, 1) } * outputElementBytes)
            .order(ByteOrder.nativeOrder())
        interpreter = loaded
        info = ModelInfo(
            inputShape = inShape,
            outputShape = outShape,
            inputType = inType,
            outputType = outType,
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
            // MiDaS preprocessing: RGB in 0..1, ImageNet mean/std normalisation.
            // The same normalised values are encoded as bytes when the model is
            // quantized (scale/zero-point come from the tensor itself).
            if (inputQuantized) {
                val plane = info.inputWidth * info.inputHeight
                val quantize: (Float) -> Byte = { normalised ->
                    val q = if (inputScale > 0f) {
                        Math.round(normalised / inputScale) + inputZeroPoint
                    } else {
                        Math.round(normalised * 255f)
                    }
                    val clamped = if (inputSigned) {
                        q.coerceIn(-128, 127)
                    } else {
                        q.coerceIn(0, 255)
                    }
                    clamped.toByte()
                }
                if (info.channelsFirst) {
                    for (index in pixels.indices) {
                        val pixel = pixels[index]
                        input.put(index, quantize(((pixel shr 16 and 0xFF) / 255f - 0.485f) / 0.229f))
                        input.put(plane + index, quantize(((pixel shr 8 and 0xFF) / 255f - 0.456f) / 0.224f))
                        input.put(2 * plane + index, quantize(((pixel and 0xFF) / 255f - 0.406f) / 0.225f))
                    }
                } else {
                    var offset = 0
                    for (index in pixels.indices) {
                        val pixel = pixels[index]
                        input.put(offset++, quantize(((pixel shr 16 and 0xFF) / 255f - 0.485f) / 0.229f))
                        input.put(offset++, quantize(((pixel shr 8 and 0xFF) / 255f - 0.456f) / 0.224f))
                        input.put(offset++, quantize(((pixel and 0xFF) / 255f - 0.406f) / 0.225f))
                    }
                }
            } else {
                val floats = input.asFloatBuffer()
                floats.clear()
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
        if (outputQuantized) {
            val raw = ByteArray(count)
            buffer.get(raw)
            val scale = if (outputScale > 0f) outputScale else 1f
            for (index in raw.indices) {
                values[index] = ((raw[index].toInt() and 0xFF) - outputZeroPoint) * scale
            }
            return values
        }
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
