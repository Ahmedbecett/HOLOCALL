package com.holocall.app.depth

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * A2 — REAL DEPTH (SYSTEM B): MiDaS Small depth model, hosted on the project's
 * own GitHub release and fetched **once** onto the device.
 *
 * Nothing here is uploaded: the model is downloaded, verified against the exact
 * SHA-256 published with the release asset, and then every inference happens
 * fully on the phone.
 */
object DepthModelSpec {
    /** Release tag that holds the model asset. */
    const val RELEASE_TAG = "v1.0.0"

    const val FILE_NAME = "midas_small_256_fp16.tflite"

    /** Direct download URL of the published asset. */
    const val DOWNLOAD_URL =
        "https://github.com/Ahmedbecett/HOLOCALL/releases/download/v1.0.0/midas_small_256_fp16.tflite"

    /** Published asset size — used as a cheap integrity pre-check. */
    const val EXPECTED_SIZE = 33_507_904L

    /** Published asset digest — the file is rejected if it does not match. */
    const val SHA256 = "bec9bce704789e504ec306196fcb0aabe90fd25c2b9d7db382339741950890ca"

    /** Human-readable size for the UI. */
    const val DISPLAY_SIZE = "32 MB"
}

sealed interface DepthModelState {
    data object Idle : DepthModelState

    data class Downloading(
        val receivedBytes: Long,
        val totalBytes: Long,
        val attempt: Int,
    ) : DepthModelState {
        val progress: Float
            get() = if (totalBytes > 0L) {
                (receivedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
    }

    data class Verifying(val sizeBytes: Long) : DepthModelState

    data class Ready(val file: File, val sizeBytes: Long, val sha256: String) : DepthModelState

    data class Failed(val message: String, val attempt: Int) : DepthModelState
}

/**
 * Downloads, verifies and caches the depth model in the app's private storage.
 *
 * - resumes a half-finished download with an HTTP Range request,
 * - retries transient network failures (3 attempts, growing back-off),
 * - refuses to hand out a file whose size or SHA-256 does not match the
 *   published asset, so a corrupted/partial download can never reach the
 *   interpreter,
 * - is safe to call repeatedly: a verified cached model returns immediately.
 */
class DepthModelRepository(private val context: Context) {

    private val modelDir: File = File(context.filesDir, "models").apply { mkdirs() }
    private val modelFile: File = File(modelDir, DepthModelSpec.FILE_NAME)
    private val partFile: File = File(modelDir, DepthModelSpec.FILE_NAME + ".part")
    private val markerFile: File = File(modelDir, DepthModelSpec.FILE_NAME + ".sha256")

    private val _state = MutableStateFlow<DepthModelState>(DepthModelState.Idle)
    val state: StateFlow<DepthModelState> = _state.asStateFlow()

    /** Verified model already on disk? Never returns an unverified file. */
    fun cachedModel(): File? {
        if (!modelFile.isFile) return null
        if (modelFile.length() != DepthModelSpec.EXPECTED_SIZE) {
            Timber.w("Depth model size mismatch: ${modelFile.length()} != ${DepthModelSpec.EXPECTED_SIZE}")
            return null
        }
        val expected = markerFile.takeIf { it.isFile }?.readText()?.trim()
        if (expected != DepthModelSpec.SHA256) {
            // Marker missing (older install) — verify the real digest once.
            val digest = sha256(modelFile) ?: return null
            if (digest != DepthModelSpec.SHA256) {
                Timber.w("Depth model digest mismatch, deleting cached copy")
                modelFile.delete()
                return null
            }
            markerFile.writeText(digest)
        }
        return modelFile
    }

    /**
     * Returns a verified model file, downloading it if needed.
     * Emits progress through [state]; returns null when the download failed.
     */
    suspend fun ensureModel(
        force: Boolean = false,
        maxAttempts: Int = 3,
        allowMetered: Boolean = true,
    ): File? =
        withContext(Dispatchers.IO) {
            if (!force) {
                cachedModel()?.let { file ->
                    _state.value = DepthModelState.Ready(file, file.length(), DepthModelSpec.SHA256)
                    return@withContext file
                }
            } else {
                modelFile.delete()
                markerFile.delete()
            }
            // A 32 MB model must not be pulled over a metered connection
            // silently: in-call the download only happens on Wi-Fi / unmetered.
            if (!allowMetered && !isUnmetered()) {
                val message = "model not downloaded (Wi-Fi required)"
                _state.value = DepthModelState.Failed(message, 0)
                return@withContext null
            }

            var lastError = "download failed"
            for (attempt in 1..maxAttempts) {
                try {
                    val file = downloadOnce(attempt)
                    _state.value = DepthModelState.Ready(file, file.length(), DepthModelSpec.SHA256)
                    return@withContext file
                } catch (error: Throwable) {
                    lastError = error.message ?: error.javaClass.simpleName
                    Timber.w(error, "Depth model download attempt $attempt failed")
                    _state.value = DepthModelState.Failed(lastError, attempt)
                    if (attempt < maxAttempts) {
                        Thread.sleep(1_500L * attempt)
                    }
                }
            }
            null
        }

    private fun downloadOnce(attempt: Int): File {
        val existing = if (partFile.isFile) partFile.length() else 0L
        val connection = (URL(DepthModelSpec.DOWNLOAD_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "HOLOCALL-Android")
            if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code while downloading the depth model")
            val total = if (connection.contentLengthLong > 0) {
                if (code == HttpURLConnection.HTTP_PARTIAL) existing + connection.contentLengthLong
                else connection.contentLengthLong
            } else {
                DepthModelSpec.EXPECTED_SIZE
            }
            // The server ignored the Range header → restart from scratch.
            if (code == HttpURLConnection.HTTP_OK && existing > 0L) {
                partFile.delete()
            }
            var received = if (code == HttpURLConnection.HTTP_PARTIAL) existing else 0L
            _state.value = DepthModelState.Downloading(received, total, attempt)

            connection.inputStream.use { input ->
                java.io.FileOutputStream(partFile, /* append = */ received > 0L).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var lastReport = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        received += read
                        if (received - lastReport > 512 * 1024) {
                            lastReport = received
                            _state.value = DepthModelState.Downloading(received, total, attempt)
                        }
                    }
                    output.flush()
                }
            }

            _state.value = DepthModelState.Verifying(partFile.length())
            if (partFile.length() != DepthModelSpec.EXPECTED_SIZE) {
                throw IOException("Incomplete model: ${partFile.length()} of ${DepthModelSpec.EXPECTED_SIZE} bytes")
            }
            val digest = sha256(partFile) ?: throw IOException("Could not hash the downloaded model")
            if (digest != DepthModelSpec.SHA256) {
                partFile.delete()
                throw IOException("Model integrity check failed (SHA-256 mismatch)")
            }
            if (modelFile.exists()) modelFile.delete()
            if (!partFile.renameTo(modelFile)) {
                partFile.copyTo(modelFile, overwrite = true)
                partFile.delete()
            }
            markerFile.writeText(digest)
            Timber.i("Depth model ready (${modelFile.length()} bytes, sha256=$digest)")
            return modelFile
        } finally {
            connection.disconnect()
        }
    }

    fun clear() {
        modelFile.delete()
        partFile.delete()
        markerFile.delete()
        _state.value = DepthModelState.Idle
    }

    /** True when the active network is unmetered (Wi-Fi / Ethernet / unlimited). */
    fun isUnmetered(): Boolean {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? android.net.ConnectivityManager
            val network = manager?.activeNetwork
            val caps = network?.let { manager.getNetworkCapabilities(it) }
            caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        } catch (error: Throwable) {
            Timber.w(error, "Could not read the network metered state")
            false
        }
    }

    private fun sha256(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (error: Throwable) {
        Timber.w(error, "sha256 failed")
        null
    }
}
