package com.holocall.ai.presentation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.ai.voice.AiListenEngine
import com.holocall.ai.voice.AiSpeechEngine
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.network.data.model.AiCompanionChatRequest
import com.holocall.network.data.model.AiCompanionPersona
import com.holocall.network.data.model.AiCompanionTurn
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

/** One bubble in the AI companion transcript (SYSTEM A — never a real contact). */
data class AiChatLine(
    val id: Long,
    /** "user" or "assistant". */
    val role: String,
    val text: String,
)

data class AiCompanionUiState(
    val personas: List<AiCompanionPersona> = emptyList(),
    val personaId: String = "nova",
    val configured: Boolean = false,
    val loadingPersonas: Boolean = true,
    val lines: List<AiChatLine> = emptyList(),
    val sending: Boolean = false,
    val error: String? = null,
    val listening: Boolean = false,
    val partialText: String = "",
    val speaking: Boolean = false,
    /** Real audio level 0..1 — drives the 3D mouth, not a canned animation. */
    val amplitude: Float = 0f,
    val lipSyncActive: Boolean = true,
    /** Semantic intent of the current question/answer — drives intelligent body language. */
    val activeIntent: ConversationIntent = ConversationIntent.GREETING_QUESTION,
    /** Incremented on each new utterance or phase cue so gesture envelopes restart cleanly. */
    val motionCueId: Long = 0L,
    val lastLatencyMs: Long = 0,
) {
    val persona: AiCompanionPersona?
        get() = personas.firstOrNull { it.id == personaId } ?: personas.firstOrNull()
}

/**
 * SYSTEM A — HOLOCALL AI 3D companion.
 *
 * Independent from the messaging/call stack: it talks to `ai/companion/...`
 * (Gemini, stateless, no DB rows) and to the device TTS/STT engines. It never
 * touches contacts, conversations, moments or call state, so the AI persona can
 * never be mistaken for a real person.
 */
@HiltViewModel
class AiCompanionViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _state = MutableStateFlow(AiCompanionUiState())
    val state: StateFlow<AiCompanionUiState> = _state.asStateFlow()

    private val speech = AiSpeechEngine(appContext)
    private val listen = AiListenEngine(appContext)
    private var nextLineId = 1L

    init {
        speech.onAmplitude = { level -> _state.update { it.copy(amplitude = level) } }
        speech.onSpeakingChanged = { speaking ->
            _state.update {
                it.copy(
                    speaking = speaking,
                    lipSyncActive = if (speaking) speech.lipSyncActive else it.lipSyncActive,
                    motionCueId = if (speaking) it.motionCueId + 1 else it.motionCueId,
                )
            }
        }
        speech.onStatus = { message -> _state.update { it.copy(error = message) } }

        listen.onListeningChanged = { listening ->
            _state.update {
                it.copy(
                    listening = listening,
                    partialText = if (listening) it.partialText else "",
                    motionCueId = it.motionCueId + 1,
                )
            }
        }
        listen.onPartial = { partial ->
            val intent = AiMotionDirector.classifyIntent(partial)
            _state.update { it.copy(partialText = partial, activeIntent = intent) }
        }
        listen.onFinal = { text ->
            _state.update { it.copy(listening = false, partialText = "") }
            send(text)
        }
        listen.onError = { message -> _state.update { it.copy(listening = false, error = message) } }

        loadPersonas()
    }

    override fun onCleared() {
        speech.release()
        listen.release()
        super.onCleared()
    }

    // ------------------------------------------------------------------
    // Personas
    // ------------------------------------------------------------------

    fun loadPersonas() {
        viewModelScope.launch {
            _state.update { it.copy(loadingPersonas = true, error = null) }
            when (val result = safeApiCall { apiClient.getCompanionPersonas() }) {
                is Result.Success -> {
                    val body = result.data.body()
                    val personas = body?.personas.orEmpty()
                    if (result.data.isSuccessful && personas.isNotEmpty()) {
                        _state.update { current ->
                            current.copy(
                                personas = personas,
                                configured = body?.configured ?: false,
                                personaId = personas.first().id,
                                loadingPersonas = false,
                            )
                        }
                        greet(withVoice = true)
                    } else {
                        _state.update {
                            it.copy(
                                loadingPersonas = false,
                                configured = false,
                                error = "الشخصيات غير متاحة الآن (${result.data.code()})",
                            )
                        }
                    }
                }

                is Result.Error -> _state.update {
                    it.copy(
                        loadingPersonas = false,
                        error = "تعذّر تحميل الشخصيات: ${result.message ?: "تحقّق من الاتصال"}",
                    )
                }

                is Result.Loading -> Unit
            }
        }
    }

    fun selectPersona(personaId: String) {
        if (personaId == _state.value.personaId) return
        speech.stop()
        _state.update { it.copy(personaId = personaId, lines = emptyList(), error = null) }
        greet(withVoice = true)
    }

    private fun greet(withVoice: Boolean) {
        val persona = _state.value.persona ?: return
        if (persona.greeting.isBlank()) return
        val intent = AiMotionDirector.classifyIntent(persona.greeting)
        appendLine("assistant", persona.greeting)
        _state.update { it.copy(activeIntent = intent, motionCueId = it.motionCueId + 1) }
        if (withVoice) speech.speak(persona.greeting, persona.language, persona.voice)
    }

    // ------------------------------------------------------------------
    // Conversation
    // ------------------------------------------------------------------

    fun send(text: String) {
        val trimmed = text.trim()
        val current = _state.value
        if (trimmed.isEmpty() || current.sending) return
        if (current.personas.isEmpty()) {
            _state.update { it.copy(error = "لا توجد شخصية محمّلة بعد") }
            return
        }
        speech.stop()
        val userIntent = AiMotionDirector.classifyIntent(trimmed)
        appendLine("user", trimmed)
        _state.update {
            it.copy(
                sending = true,
                error = null,
                activeIntent = userIntent,
                motionCueId = it.motionCueId + 1,
            )
        }

        viewModelScope.launch {
            val persona = _state.value.persona
            val request = AiCompanionChatRequest(
                personaId = _state.value.personaId,
                messages = history(),
                language = persona?.language ?: Locale.getDefault().language,
            )
            when (val result = chatWithRetry(request)) {
                is Result.Success -> {
                    val body = result.data.body()
                    val ok = result.data.isSuccessful && body != null && body.reply.isNotBlank()
                    if (ok && body != null) {
                        val replyIntent = AiMotionDirector.classifyIntent(body.reply)
                        appendLine("assistant", body.reply)
                        _state.update {
                            it.copy(
                                sending = false,
                                lastLatencyMs = body.latencyMs,
                                activeIntent = replyIntent,
                                motionCueId = it.motionCueId + 1,
                            )
                        }
                        speech.speak(body.reply, persona?.language ?: "ar", persona?.voice ?: "feminine")
                    } else {
                        _state.update {
                            it.copy(
                                sending = false,
                                error = failureMessage(result.data),
                            )
                        }
                    }
                }

                is Result.Error -> {
                    Timber.w(result.exception, "AI companion request failed")
                    _state.update {
                        it.copy(sending = false, error = "تعذّر الوصول للخادم: ${result.message ?: "شبكة"}")
                    }
                }

                is Result.Loading -> Unit
            }
        }
    }

    fun retryLast() {
        val lastUser = _state.value.lines.lastOrNull { it.role == "user" } ?: return
        _state.update { it.copy(lines = it.lines.filterNot { line -> line.id == lastUser.id }) }
        send(lastUser.text)
    }

    /**
     * One chat turn with bounded retries. The 503s this screen used to show
     * were often a cold or throttled serverless function: retrying twice with
     * a short backoff recovers without the user tapping again.
     */
    private suspend fun chatWithRetry(
        request: AiCompanionChatRequest,
    ): com.holocall.common.util.Result<retrofit2.Response<com.holocall.network.data.model.AiCompanionChatResponse>> {
        var attempt = 0
        while (true) {
            val result = safeApiCall { apiClient.companionChat(request) }
            val retriable = when (result) {
                is com.holocall.common.util.Result.Success ->
                    result.data.code() in setOf(502, 503, 504)
                is com.holocall.common.util.Result.Error -> true
                else -> false
            }
            if (!retriable || attempt >= 2) return result
            attempt++
            Timber.w("AI companion: attempt %d failed, retrying", attempt)
            kotlinx.coroutines.delay(700L * attempt)
        }
    }

    /**
     * Turns the server's structured error into an accurate sentence.
     * Previously EVERY 503 was reported as "GEMINI_API_KEY missing", which was
     * wrong whenever the key existed but the provider refused the call.
     */
    private fun failureMessage(response: retrofit2.Response<*>): String {
        val raw = runCatching { response.errorBody()?.string() }.getOrNull().orEmpty()
        val detail = runCatching {
            val root = org.json.JSONObject(raw)
            // Nest wraps object responses in `message`, so reading only the
            // root used to discard the actual Gemini status and reason.
            val body = root.optJSONObject("message") ?: root
            body.optString("reason", "") to body.optInt("providerStatus", response.code())
        }.getOrDefault("" to response.code())
        val reason = detail.first
        val providerStatus = detail.second
        return when {
            reason == "ai_not_configured" ->
                "المساعد الذكي غير مفعّل على الخادم. يلزم إعداد مفتاح الخدمة."
            response.code() == 401 -> "انتهت الجلسة — سجّل الدخول مجددًا"
            response.code() == 429 || providerStatus == 429 ->
                "حصة الذكاء الاصطناعي مستنفدة حاليًا (HTTP 429). يلزم رفع الحصة أو تبديل المفتاح."
            providerStatus == 400 || providerStatus == 403 ->
                "مزوّد الذكاء الاصطناعي رفض المفتاح أو صلاحياته (HTTP $providerStatus)."
            providerStatus == 404 ->
                "نموذج الذكاء الاصطناعي غير متاح لهذا المفتاح (HTTP 404)."
            reason == "ai_upstream_error" || response.code() in setOf(502, 503, 504) ->
                "مزوّد الذكاء الاصطناعي لم يُكمل الطلب (HTTP $providerStatus). أعد المحاولة لاحقًا."
            else -> "تعذّر الحصول على الرد (HTTP ${response.code()}). أعد المحاولة."
        }
    }

    /** Last 12 turns, oldest first — matches the backend cap. */
    private fun history(): List<AiCompanionTurn> =
        _state.value.lines
            .takeLast(12)
            .map { AiCompanionTurn(role = if (it.role == "assistant") "assistant" else "user", text = it.text) }

    private fun appendLine(role: String, text: String) {
        val line = AiChatLine(id = nextLineId++, role = role, text = text)
        _state.update { it.copy(lines = (it.lines + line).takeLast(60)) }
    }

    // ------------------------------------------------------------------
    // Voice
    // ------------------------------------------------------------------

    fun isVoiceInputAvailable(): Boolean = listen.isAvailable()

    fun startListening() {
        speech.stop()
        val persona = _state.value.persona
        val tag = persona?.language ?: Locale.getDefault().language
        _state.update { it.copy(error = null, partialText = "") }
        listen.start(tag)
    }

    fun stopListening() = listen.stop()

    fun replayLastReply() {
        val last = _state.value.lines.lastOrNull { it.role == "assistant" } ?: return
        val persona = _state.value.persona
        val intent = AiMotionDirector.classifyIntent(last.text)
        _state.update { it.copy(activeIntent = intent, motionCueId = it.motionCueId + 1) }
        speech.speak(last.text, persona?.language ?: "ar", persona?.voice ?: "feminine")
    }

    fun stopSpeaking() = speech.stop()

    fun dismissError() = _state.update { it.copy(error = null) }
}
