package com.holocall.app.webrtc

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import timber.log.Timber
import kotlin.math.sqrt

/**
 * Live microphone amplitude meter (Phase B1 lip-sync).
 *
 * Records short PCM windows from the mic and reports a normalized loudness
 * level (0..1) roughly 15x per second. HOLOCALL streams this level over the
 * signaling channel so the PEER's hologram mouth moves with the speaker's
 * real voice — no audio analysis needed on the receiving side.
 *
 * Lifecycle: start() after RECORD_AUDIO is granted; stop() in onDestroy.
 */
class MicLevelMeter(
    context: Context,
    private val onLevel: (Float) -> Unit,
) {
    private val hasPermission: Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private var record: AudioRecord? = null
    private var thread: Thread? = null

    @Volatile
    private var running = false

    fun start() {
        if (running) return
        if (!hasPermission) {
            Timber.w("MicLevelMeter: RECORD_AUDIO not granted — lip-sync disabled")
            return
        }
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return
        val audio = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        } catch (t: Throwable) {
            Timber.w(t, "MicLevelMeter: AudioRecord init failed")
            return
        }
        if (audio.state != AudioRecord.STATE_INITIALIZED) {
            audio.release()
            return
        }
        record = audio
        running = true
        thread = Thread {
            val buf = ShortArray(512)
            try {
                audio.startRecording()
                while (running) {
                    val n = audio.read(buf, 0, buf.size)
                    if (n > 0) {
                        var sum = 0.0
                        for (i in 0 until n) {
                            val s = buf[i] / 32768.0
                            sum += s * s
                        }
                        // RMS -> normalized level with a noise gate.
                        val rms = sqrt(sum / n).toFloat()
                        var level = rms * 6f
                        if (level < 0.06f) level = 0f
                        onLevel(level.coerceIn(0f, 1f))
                    }
                    Thread.sleep(60) // ~15 updates/sec
                }
                audio.stop()
            } catch (_: InterruptedException) {
                // stopping
            } catch (t: Throwable) {
                Timber.w(t, "MicLevelMeter loop failed")
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        try {
            thread?.join(250)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        thread = null
        record?.release()
        record = null
    }
}
