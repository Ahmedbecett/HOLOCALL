package com.holocall.ai.voice

import android.content.Context
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Speech output for the AI companion (SYSTEM A) with REAL audio-driven lip sync.
 *
 * Why synthesize-to-file instead of `TextToSpeech.speak()`:
 *  - `speak()` gives no audio samples, so any "lip movement" would be a fake
 *    animation. The rules for this feature forbid that.
 *  - Synthesizing to a WAV lets us compute the actual RMS envelope (40 ms hops)
 *    and drive the avatar's mouth from the real audio while it plays.
 *
 * Guarantees:
 *  - If synthesis (or the device voice) fails, we degrade to plain speech with
 *    the mouth closed and report [lipSyncActive] = false — never a fake wiggle.
 *  - Everything happens on a private cache file that is deleted after playback.
 */
class AiSpeechEngine(private val context: Context) {

    /** Real audio level 0..1 (smoothed, main thread). Drives the lip sync. */
    var onAmplitude: ((Float) -> Unit)? = null

    /** True while the companion is audibly speaking. */
    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    /** Human-readable status for the UI (voice missing, offline TTS, ...). */
    var onStatus: ((String) -> Unit)? = null

    /** True when the current utterance has a real envelope (not a fake animation). */
    var lipSyncActive: Boolean = false
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tts: TextToSpeech? = null
    private var player: MediaPlayer? = null
    private var envelopeJob: Job? = null
    private var releasing = false
    private val generation = AtomicLong(0L)

    private data class Pending(val file: File, val languageTag: String, val gen: Long)

    private val pendingById = ConcurrentHashMap<String, Pending>()

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            val pending = utteranceId?.let { pendingById.remove(it) } ?: return
            scope.launch {
                if (releasing || pending.gen != generation.get()) {
                    runCatching { pending.file.delete() }
                    return@launch
                }
                // Plain-`speak()` fallback has no file: nothing to play, just settle.
                if (!pending.file.exists()) {
                    lipSyncActive = false
                    onSpeakingChanged?.invoke(false)
                    return@launch
                }
                playFile(pending)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            val pending = utteranceId?.let { pendingById.remove(it) }
            scope.launch {
                pending?.let { runCatching { it.file.delete() } }
                if (releasing || (pending != null && pending.gen != generation.get())) return@launch
                onStatus?.invoke("تعذّر توليد الصوت على هذا الجهاز")
                onSpeakingChanged?.invoke(false)
            }
        }

        override fun onError(utteranceId: String?, errorCode: Int) = onError(utteranceId)
    }

    /** Speak [text]; returns immediately. Amplitude is streamed through [onAmplitude]. */
    fun speak(text: String, languageTag: String, voiceHint: String = "feminine") {
        val raw = text.trim()
        if (raw.isEmpty() || releasing) return
        val resolvedLang = SpeechTextNormalizer.detectLanguageTag(raw, languageTag)
        val spoken = SpeechTextNormalizer.normalizeForSpeech(raw, resolvedLang)
        if (spoken.isEmpty()) return

        stop()
        val myGen = generation.incrementAndGet()
        val ready = tts
        if (ready == null) {
            initTts { ok ->
                if (releasing || myGen != generation.get()) return@initTts
                if (ok) speakNormalized(spoken, resolvedLang, voiceHint, myGen)
                else failToPlainText(spoken, resolvedLang, myGen)
            }
            return
        }
        speakNormalized(spoken, resolvedLang, voiceHint, myGen)
    }

    private fun speakNormalized(spoken: String, languageTag: String, voiceHint: String, gen: Long) {
        val ready = tts ?: return
        if (releasing || gen != generation.get()) return

        val locale = safeLocale(languageTag)
        val languageResult = runCatching { ready.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
            languageResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            onStatus?.invoke("صوت هذه اللغة غير مثبّت على الجهاز — سيُستخدم الصوت الافتراضي")
            runCatching { ready.setLanguage(Locale.getDefault()) }
        }
        pickVoice(ready, locale, voiceHint)
        runCatching {
            ready.setSpeechRate(0.98f)
            ready.setPitch(1.0f)
        }

        val file = File(context.cacheDir, "ai_tts_${System.currentTimeMillis()}_$gen.wav")
        val utteranceId = "ai-tts-$gen"
        pendingById[utteranceId] = Pending(file, languageTag, gen)
        val result = runCatching {
            ready.synthesizeToFile(spoken, Bundle(), file, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)
        if (result != TextToSpeech.SUCCESS) {
            pendingById.remove(utteranceId)
            failToPlainText(spoken, languageTag, gen)
        }
    }

    fun stop() {
        generation.incrementAndGet()
        envelopeJob?.cancel()
        envelopeJob = null
        runCatching { tts?.stop() }
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        pendingById.values.forEach { runCatching { it.file.delete() } }
        pendingById.clear()
        lipSyncActive = false
        onAmplitude?.invoke(0f)
        onSpeakingChanged?.invoke(false)
    }

    fun release() {
        releasing = true
        stop()
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        scope.cancel()
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private fun initTts(onReady: (Boolean) -> Unit) {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (releasing) return@TextToSpeech
            val ok = status == TextToSpeech.SUCCESS
            if (ok) {
                runCatching { tts?.setOnUtteranceProgressListener(listener) }
            } else {
                Timber.w("AI TTS init failed (status=$status)")
                scope.launch { onStatus?.invoke("خدمة النطق غير متاحة على هذا الجهاز") }
            }
            scope.launch { onReady(ok) }
        }
    }

    /** No WAV support: speak directly, no lip sync — honest degradation. */
    private fun failToPlainText(text: String, languageTag: String, gen: Long) {
        val ready = tts ?: return
        if (releasing || gen != generation.get()) return
        lipSyncActive = false
        onSpeakingChanged?.invoke(true)
        val utteranceId = "ai-plain-$gen"
        pendingById[utteranceId] = Pending(File(context.cacheDir, "unused_$gen"), languageTag, gen)
        // onDone removes the pending entry; there is no file to play for this path.
        runCatching { ready.setOnUtteranceProgressListener(listener) }
        ready.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
        scope.launch {
            delay(400)
            while (ready.isSpeaking && isActive && gen == generation.get()) delay(120)
            pendingById.remove(utteranceId)
            if (gen == generation.get()) onSpeakingChanged?.invoke(false)
        }
    }

    private fun playFile(pending: Pending) {
        val envelope = AiWavEnvelope.load(pending.file)
        val mp = MediaPlayer()
        val started = runCatching {
            mp.setDataSource(pending.file.absolutePath)
            mp.prepare()
            mp.start()
        }.isSuccess
        if (!started) {
            runCatching { mp.release() }
            runCatching { pending.file.delete() }
            lipSyncActive = false
            onStatus?.invoke("تعذّر تشغيل الصوت")
            onSpeakingChanged?.invoke(false)
            return
        }
        player = mp
        lipSyncActive = envelope != null
        onSpeakingChanged?.invoke(true)
        envelopeJob = scope.launch {
            var smoothed = 0f
            while (isActive) {
                val playing = runCatching { mp.isPlaying }.getOrDefault(false)
                if (!playing) break
                val raw = envelope?.let { it.levelAt(mp.currentPosition) } ?: 0f
                // Fast attack / slow release: the jaw opens instantly and closes softly.
                smoothed = if (raw > smoothed) {
                    smoothed + (raw - smoothed) * 0.65f
                } else {
                    smoothed + (raw - smoothed) * 0.20f
                }
                onAmplitude?.invoke(smoothed.coerceIn(0f, 1f))
                delay(33)
            }
            onAmplitude?.invoke(0f)
            onSpeakingChanged?.invoke(false)
            runCatching { mp.release() }
            if (player === mp) player = null
            runCatching { pending.file.delete() }
        }
    }

    private fun safeLocale(tag: String): Locale =
        runCatching { Locale.forLanguageTag(tag.ifBlank { "ar" }) }.getOrDefault(Locale.getDefault())

    /** Prefer an offline voice of the right language and the requested gender hint. */
    private fun pickVoice(tts: TextToSpeech, locale: Locale, hint: String) {
        val voices = runCatching { tts.voices?.toList() }.getOrNull() ?: return
        val forLocale = voices.filter { it.locale.language == locale.language }
        if (forLocale.isEmpty()) return
        val wantFemale = hint.equals("feminine", ignoreCase = true)
        val scored: List<Pair<Voice, Int>> = forLocale.map { voice ->
            var score = 0
            if (!voice.isNetworkConnectionRequired) score += 4
            val name = voice.name.lowercase(Locale.US)
            if (wantFemale && (name.contains("female") || name.contains("#female"))) score += 3
            if (!wantFemale && name.contains("male") && !name.contains("female")) score += 3
            if (voice.quality >= Voice.QUALITY_HIGH) score += 2
            voice to score
        }
        scored.maxByOrNull { it.second }?.first?.let { best ->
            runCatching { tts.voice = best }
        }
    }
}

/**
 * Minimal RIFF/PCM16 parser that turns a WAV file into a 0..1 RMS envelope
 * (one value every [hopMs]). Used to drive the mouth from real audio.
 */
class AiWavEnvelope private constructor(
    private val hopMs: Int,
    private val levels: FloatArray,
) {
    fun levelAt(positionMs: Int): Float {
        if (levels.isEmpty()) return 0f
        val index = (positionMs / hopMs).coerceAtLeast(0)
        return if (index < levels.size) levels[index] else 0f
    }

    val size: Int get() = levels.size

    companion object {
        fun load(file: File): AiWavEnvelope? = try {
            if (!file.exists() || file.length() < 44L) {
                null
            } else {
                parse(file.readBytes())
            }
        } catch (t: Throwable) {
            Timber.w(t, "AI: WAV envelope parse failed")
            null
        }

        fun parse(bytes: ByteArray): AiWavEnvelope? {
            if (bytes.size < 44) return null
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
            var fmtOffset = -1
            var dataOffset = -1
            var cursor = 12
            while (cursor + 8 <= bytes.size) {
                val id = String(bytes, cursor, 4, Charsets.US_ASCII)
                val size = le32(bytes, cursor + 4)
                if (id == "fmt ") fmtOffset = cursor + 8
                if (id == "data") {
                    dataOffset = cursor + 8
                    break
                }
                cursor += 8 + size + (size and 1)
                if (size <= 0) break
            }
            if (fmtOffset < 0 || dataOffset < 0) return null
            val channels = le16(bytes, fmtOffset + 2).coerceAtLeast(1)
            val sampleRate = le32(bytes, fmtOffset + 4).coerceAtLeast(8000)
            val bitsPerSample = le16(bytes, fmtOffset + 14)
            if (bitsPerSample != 16) return null

            val hopMs = 40
            val samplesPerHop = (sampleRate * hopMs / 1000).coerceAtLeast(1)
            val frameBytes = 2 * channels
            val totalFrames = ((bytes.size - dataOffset) / frameBytes).coerceAtLeast(0)
            if (totalFrames <= 0) return null
            val hopCount = ((totalFrames + samplesPerHop - 1) / samplesPerHop).coerceAtLeast(1)
            val rms = FloatArray(hopCount)
            var peak = 1e-4f
            for (hop in 0 until hopCount) {
                var sum = 0.0
                var counted = 0
                val start = dataOffset + hop * samplesPerHop * frameBytes
                for (sample in 0 until samplesPerHop) {
                    val offset = start + sample * frameBytes
                    if (offset + 1 >= bytes.size) break
                    val value = ((bytes[offset].toInt() and 0xFF) or (bytes[offset + 1].toInt() shl 8)).toShort()
                    val normalized = value / 32768f
                    sum += (normalized * normalized).toDouble()
                    counted++
                }
                if (counted == 0) break
                val level = sqrt(sum / counted).toFloat()
                rms[hop] = level
                if (level > peak) peak = level
            }
            for (hop in rms.indices) {
                val normalized = (rms[hop] / peak).coerceIn(0f, 1f)
                // Perceptual curve: speech has a low RMS, this keeps the mouth alive.
                rms[hop] = normalized.toDouble().pow(0.55).toFloat()
            }
            return AiWavEnvelope(hopMs, rms)
        }

        private fun le16(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

        private fun le32(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }
}
