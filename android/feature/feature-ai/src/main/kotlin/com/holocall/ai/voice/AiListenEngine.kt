package com.holocall.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import timber.log.Timber

/**
 * Voice input for the AI companion (SYSTEM A).
 *
 * Uses the platform recognizer, so the audio never leaves the phone to reach
 * our backend: only the resulting TEXT is sent to Gemini. That keeps bandwidth
 * and latency low and means no voice recording of the user is ever stored.
 *
 * Must be created/started on the main thread (platform requirement).
 */
class AiListenEngine(private val context: Context) {

    var onListeningChanged: ((Boolean) -> Unit)? = null
    var onPartial: ((String) -> Unit)? = null
    var onFinal: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    private var recognizer: SpeechRecognizer? = null

    fun isAvailable(): Boolean =
        runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    fun start(languageTag: String) {
        if (!isAvailable()) {
            onError?.invoke("التعرّف على الكلام غير متاح على هذا الجهاز")
            return
        }
        stop()
        val created = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (created == null) {
            onError?.invoke("تعذّر تشغيل الميكروفون")
            return
        }
        created.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    onListeningChanged?.invoke(true)
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    onListeningChanged?.invoke(false)
                }

                override fun onError(error: Int) {
                    onListeningChanged?.invoke(false)
                    onError?.invoke(describe(error))
                }

                override fun onResults(results: Bundle?) {
                    onListeningChanged?.invoke(false)
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (text.isBlank()) onError?.invoke("لم أسمع شيئًا — حاول مرة أخرى") else onFinal?.invoke(text)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { onPartial?.invoke(it) }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            },
        )
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        recognizer = created
        runCatching { created.startListening(intent) }.onFailure {
            Timber.w(it, "AI: startListening failed")
            onListeningChanged?.invoke(false)
            onError?.invoke("تعذّر بدء الاستماع")
        }
    }

    fun stop() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        onListeningChanged?.invoke(false)
    }

    fun release() = stop()

    private fun describe(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "خطأ في الميكروفون"
        SpeechRecognizer.ERROR_CLIENT -> "توقف الاستماع"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "إذن الميكروفون غير ممنوح"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "لا يوجد اتصال للتعرّف على الكلام"
        SpeechRecognizer.ERROR_NO_MATCH -> "لم أفهم الكلام — أعد المحاولة"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "المستمع مشغول"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم أسمع صوتًا"
        else -> "تعذّر التعرّف على الكلام ($error)"
    }
}
