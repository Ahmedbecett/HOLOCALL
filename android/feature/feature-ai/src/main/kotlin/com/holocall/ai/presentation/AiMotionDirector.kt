package com.holocall.ai.presentation

import com.holocall.avatar.ScanMotion
import kotlin.math.exp
import kotlin.math.sin

/** Semantic intent detected from the active question or answer. */
enum class ConversationIntent {
    GREETING,
    GREETING_QUESTION,
    QUESTION,
    AFFIRMATIVE,
    NEGATIVE_EMPATHY,
    EXPLAINING,
}

/** High-level conversational state driving body language. */
enum class ConversationPhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
}

/**
 * Pure, deterministic conversational motion director for the 3D digital human.
 *
 * Translates conversation phase (listening / thinking / speaking / idle),
 * detected message semantics (greeting, question, agreement, empathy,
 * explanation), and real-time audio amplitude into smooth anatomical posture
 * targets ([ScanMotion]) — keeping every motion grounded in the actual
 * conversation rather than a canned idle loop.
 */
object AiMotionDirector {

    private val GREETING_CUES = listOf(
        "أهلًا", "أهلاً", "أهلا", "مرحبًا", "مرحباً", "مرحبا", "السلام",
        "صباح الخير", "مساء الخير", "حياك", "هلا",
        "hello", "hi ", "hey", "welcome", "good morning", "good evening",
        "bonjour", "salut", "bonsoir",
    )

    private val QUESTION_STARTERS = listOf(
        "كيف", "لماذا", "هل ", "ماذا", "أين", "متى", "كم ", "ما هو", "ما هي", "ماهو", "ماهي",
        "وش ", "ايش", "إيش", "ليش", "وين",
        "what ", "how ", "why ", "where ", "when ", "who ", "can you", "could you", "would you", "do you",
        "comment", "pourquoi", "est-ce", "qu'est",
    )

    private val AFFIRMATIVE_CUES = listOf(
        "نعم", "أكيد", "بالتأكيد", "طبعًا", "طبعا", "ممتاز", "صحيح", "رائع",
        "حسنًا", "حسناً", "حسنا", "تمام", "يسعدني", "بكل سرور", "أحسنت", "بالضبط",
        "yes", "sure", "certainly", "of course", "absolutely", "exactly", "great", "awesome", "gladly",
        "oui", "bien sûr", "exactement", "parfait",
    )

    private val NEGATIVE_EMPATHY_CUES = listOf(
        "لا أستطيع", "لا يمكن", "آسف", "اسف", "أعتذر", "عذرًا", "عذراً", "عذرا",
        "للأسف", "للاسف", "مشكلة", "تعذّر", "تعذر", "غير متاح",
        "sorry", "cannot", "can't", "unfortunately", "apologize", "unable", "afraid not",
        "désolé", "impossible", "malheureusement",
    )

    /**
     * Classifies the semantic tone of an utterance (Arabic, English, or French)
     * so head nods, tilts, shakes, and hand gestures match the meaning of what
     * is being asked or answered.
     */
    fun classifyIntent(text: String): ConversationIntent {
        val raw = text.trim()
        if (raw.isEmpty()) return ConversationIntent.EXPLAINING
        val lower = raw.lowercase()

        val hasGreeting = GREETING_CUES.any { cue ->
            if (cue.endsWith(" ")) lower.startsWith(cue) || lower.contains(" $cue")
            else lower.contains(cue)
        }
        val hasQuestion = raw.contains('?') ||
            raw.contains('؟') ||
            QUESTION_STARTERS.any { lower.startsWith(it) || lower.contains(" $it") }

        if (hasGreeting && hasQuestion) return ConversationIntent.GREETING_QUESTION
        if (hasGreeting) return ConversationIntent.GREETING
        if (NEGATIVE_EMPATHY_CUES.any { lower.contains(it) }) return ConversationIntent.NEGATIVE_EMPATHY
        if (hasQuestion) return ConversationIntent.QUESTION
        if (AFFIRMATIVE_CUES.any { lower.contains(it) }) return ConversationIntent.AFFIRMATIVE
        return ConversationIntent.EXPLAINING
    }

    /**
     * Evaluates the target [ScanMotion] for the current frame.
     *
     * @param timeSec             monotonic elapsed time in seconds
     * @param phaseElapsedSec     seconds since the current [phase] or utterance started
     * @param phase               active conversation phase
     * @param activeIntent        intent of the current answer (when speaking) or question (when listening/thinking)
     * @param speakingAmplitude   real TTS audio RMS envelope 0..1
     * @param userTyping          true while the user has non-blank draft text in the input bar
     */
    fun evaluate(
        timeSec: Float,
        phaseElapsedSec: Float,
        phase: ConversationPhase,
        activeIntent: ConversationIntent,
        speakingAmplitude: Float,
        userTyping: Boolean = false,
    ): ScanMotion {
        val amp = speakingAmplitude.coerceIn(0f, 1f)
        val dt = phaseElapsedSec.coerceAtLeast(0f)

        return when (phase) {
            ConversationPhase.LISTENING -> evaluateListening(timeSec, dt, activeIntent)
            ConversationPhase.THINKING -> evaluateThinking(timeSec, dt, activeIntent)
            ConversationPhase.SPEAKING -> evaluateSpeaking(timeSec, dt, activeIntent, amp)
            ConversationPhase.IDLE -> evaluateIdle(timeSec, userTyping)
        }
    }

    private fun evaluateIdle(t: Float, userTyping: Boolean): ScanMotion {
        // Alive, calm, grounded presence maintaining eye contact with the user.
        val attention = if (userTyping) 1f else 0f
        val gazeYaw = sin(t * 0.42f) * 3.2f + sin(t * 0.19f) * 1.6f
        val headPitch = 0.8f + sin(t * 0.55f) * 1.4f + attention * 2.2f
        val headRoll = sin(t * 0.36f + 0.9f) * 2.0f + attention * 2.5f
        val torsoPitch = 0.5f + attention * 2.4f + sin(t * 0.48f) * 0.5f
        val torsoYaw = sin(t * 0.28f) * 1.8f
        return ScanMotion(
            headYaw = gazeYaw,
            headPitch = headPitch,
            headRoll = headRoll,
            torsoPitch = torsoPitch,
            torsoYaw = torsoYaw,
            leftArmLift = 0.03f,
            rightArmLift = 0.03f,
            leftElbowBend = 0.08f,
            rightElbowBend = 0.08f,
            smile = 0.24f + attention * 0.10f,
            breathRate = 1.0f,
        )
    }

    private fun evaluateListening(t: Float, dt: Float, intent: ConversationIntent): ScanMotion {
        // Attentive lean-in, gentle active-listening nods, curious tilt on questions.
        val curious = if (intent == ConversationIntent.QUESTION) 1f else 0f
        val listenNod = maxOf(0f, sin(t * 1.9f)) * 4.5f
        return ScanMotion(
            headYaw = sin(t * 0.55f) * 2.8f,
            headPitch = 2.5f + listenNod - curious * 1.8f,
            headRoll = 4.2f + curious * 4.5f + sin(t * 0.7f) * 1.5f,
            torsoPitch = 3.5f + curious * 1.2f,
            torsoYaw = 1.2f + sin(t * 0.4f) * 1.2f,
            leftArmLift = 0.06f,
            rightArmLift = 0.10f,
            leftElbowBend = 0.12f,
            rightElbowBend = 0.18f,
            smile = 0.30f,
            breathRate = 1.06f,
        )
    }

    private fun evaluateThinking(t: Float, dt: Float, userIntent: ConversationIntent): ScanMotion {
        // Contemplative upward-side glance + subtle hand raise while formulating reply.
        val ramp = (dt / 0.55f).coerceIn(0f, 1f)
        val thoughtfulLift = ramp * (0.28f + 0.08f * sin(t * 1.3f))
        val isQuestion = userIntent == ConversationIntent.QUESTION
        return ScanMotion(
            headYaw = (-8.5f + sin(t * 0.65f) * 3.0f) * ramp,
            headPitch = (-5.2f + sin(t * 0.9f) * 1.6f) * ramp,
            headRoll = (-6.0f - (if (isQuestion) 2.5f else 0f)) * ramp,
            torsoPitch = 1.4f * ramp,
            torsoYaw = -3.2f * ramp,
            leftArmLift = 0.05f,
            rightArmLift = thoughtfulLift,
            leftElbowBend = 0.12f,
            rightElbowBend = ramp * (0.48f + 0.10f * sin(t * 1.3f)),
            smile = 0.12f,
            breathRate = 0.92f,
        )
    }

    private fun evaluateSpeaking(
        t: Float,
        dt: Float,
        intent: ConversationIntent,
        amp: Float,
    ): ScanMotion {
        // Voice energy scales expressive emphasis so gestures settle naturally on pauses.
        val speechEnergy = 0.25f + 0.75f * amp
        val syllableNod = sin(t * 3.8f) * 2.4f * amp

        return when (intent) {
            ConversationIntent.GREETING -> greetingMotion(t, dt, amp, speechEnergy)

            ConversationIntent.GREETING_QUESTION -> {
                // Smoothly blend welcoming greeting (first ~2.6s) into inquisitive question!
                val qBlend = ((dt - 2.2f) / 1.0f).coerceIn(0f, 1f)
                val g = greetingMotion(t, dt, amp, speechEnergy)
                val q = questionMotion(t, amp, speechEnergy, syllableNod)
                lerpMotion(g, q, qBlend)
            }

            ConversationIntent.QUESTION -> questionMotion(t, amp, speechEnergy, syllableNod)

            ConversationIntent.AFFIRMATIVE -> {
                // Confident affirmative nods synced to speech + warm open posture.
                val nodWave = (0.5f + 0.5f * sin(dt * 4.4f)) * 7.8f * speechEnergy
                val openHands = (0.24f + 0.36f * amp)
                ScanMotion(
                    headYaw = sin(t * 0.85f) * 4.0f * speechEnergy,
                    headPitch = 2.0f + nodWave + syllableNod * 0.5f,
                    headRoll = sin(t * 0.75f) * 3.2f * speechEnergy,
                    torsoPitch = 2.6f + 1.4f * amp,
                    torsoYaw = sin(t * 0.65f) * 2.8f,
                    leftArmLift = openHands * 0.75f,
                    rightArmLift = openHands,
                    leftElbowBend = 0.28f + 0.38f * amp,
                    rightElbowBend = 0.34f + 0.44f * amp,
                    smile = 0.68f,
                    breathRate = 1.20f,
                )
            }

            ConversationIntent.NEGATIVE_EMPATHY -> {
                // Gentle compassionate head shake + reassuring tilt.
                val shakeDecay = exp(-dt * 0.45f).coerceIn(0.25f, 1f)
                val headShake = sin(dt * 4.2f) * 10.5f * shakeDecay * speechEnergy
                ScanMotion(
                    headYaw = headShake,
                    headPitch = 2.2f + syllableNod * 0.4f,
                    headRoll = -6.2f * speechEnergy + sin(t * 0.8f) * 1.8f,
                    torsoPitch = 2.8f,
                    torsoYaw = headShake * 0.22f,
                    leftArmLift = 0.14f + 0.16f * amp,
                    rightArmLift = 0.18f + 0.22f * amp,
                    leftElbowBend = 0.24f + 0.26f * amp,
                    rightElbowBend = 0.28f + 0.32f * amp,
                    smile = 0.14f,
                    breathRate = 1.05f,
                )
            }

            ConversationIntent.EXPLAINING -> {
                // Alternating right/left conversational emphasis driven by real speech energy.
                val phraseCycle = sin(t * 0.95f) // slowly alternates emphasis between hands
                val rightBias = ((phraseCycle + 1f) * 0.5f).coerceIn(0.15f, 0.95f)
                val leftBias = (1.1f - rightBias).coerceIn(0.15f, 0.95f)
                val emphasis = 0.20f + 0.68f * amp
                ScanMotion(
                    headYaw = (sin(t * 0.92f) * 6.5f + sin(t * 1.9f) * 2.2f) * speechEnergy,
                    headPitch = 1.6f + sin(t * 1.7f) * 3.2f * speechEnergy + syllableNod,
                    headRoll = sin(t * 0.72f + 0.8f) * 4.5f * speechEnergy,
                    torsoPitch = 2.2f + 1.8f * amp,
                    torsoYaw = phraseCycle * 4.2f * speechEnergy,
                    leftArmLift = (leftBias * emphasis * 0.75f).coerceIn(0.05f, 0.78f),
                    rightArmLift = (rightBias * emphasis * 0.85f).coerceIn(0.05f, 0.85f),
                    leftElbowBend = (0.18f + leftBias * amp * 0.65f).coerceIn(0.12f, 0.88f),
                    rightElbowBend = (0.22f + rightBias * amp * 0.72f).coerceIn(0.14f, 0.92f),
                    smile = 0.34f + 0.18f * amp,
                    breathRate = 1.22f,
                )
            }
        }
    }

    private fun greetingMotion(t: Float, dt: Float, amp: Float, speechEnergy: Float): ScanMotion {
        // Warm welcoming nod + friendly right-hand lift in opening 2.4s.
        val waveEnvelope = (sin((dt * 1.25f).coerceIn(0f, Math.PI.toFloat()))).coerceIn(0f, 1f)
        val welcomeNod = sin((dt * 3.6f).coerceIn(0f, Math.PI.toFloat())) * 7.0f
        return ScanMotion(
            headYaw = sin(t * 0.9f) * 4.5f * speechEnergy,
            headPitch = 1.5f + welcomeNod + sin(t * 2.8f) * 1.8f * amp,
            headRoll = 4.0f * waveEnvelope + sin(t * 0.8f) * 2.2f,
            torsoPitch = 2.8f * waveEnvelope + 1.2f,
            torsoYaw = -3.0f * waveEnvelope,
            leftArmLift = 0.10f + 0.12f * amp,
            rightArmLift = (0.20f + 0.65f * waveEnvelope + 0.15f * amp).coerceIn(0f, 0.95f),
            leftElbowBend = 0.18f + 0.16f * amp,
            rightElbowBend = (0.25f + 0.65f * waveEnvelope + 0.15f * amp).coerceIn(0f, 0.95f),
            smile = 0.78f,
            breathRate = 1.15f,
        )
    }

    private fun questionMotion(t: Float, amp: Float, speechEnergy: Float, syllableNod: Float): ScanMotion {
        // Inquisitive head tilt, slight attentive lean, open-palm questioning gesture.
        return ScanMotion(
            headYaw = sin(t * 0.85f) * 5.2f * speechEnergy,
            headPitch = -2.2f + syllableNod * 0.7f,
            headRoll = 7.8f * speechEnergy + sin(t * 0.9f) * 2.0f,
            torsoPitch = 3.0f + 1.2f * amp,
            torsoYaw = 2.4f * speechEnergy,
            leftArmLift = (0.18f + 0.30f * amp).coerceIn(0f, 0.65f),
            rightArmLift = (0.30f + 0.45f * amp).coerceIn(0f, 0.82f),
            leftElbowBend = (0.28f + 0.38f * amp).coerceIn(0f, 0.78f),
            rightElbowBend = (0.40f + 0.46f * amp).coerceIn(0f, 0.90f),
            smile = 0.48f,
            breathRate = 1.16f,
        )
    }

    private fun lerpMotion(a: ScanMotion, b: ScanMotion, t: Float): ScanMotion {
        val u = t.coerceIn(0f, 1f)
        fun mix(x: Float, y: Float) = x + (y - x) * u
        return ScanMotion(
            headYaw = mix(a.headYaw, b.headYaw),
            headPitch = mix(a.headPitch, b.headPitch),
            headRoll = mix(a.headRoll, b.headRoll),
            torsoPitch = mix(a.torsoPitch, b.torsoPitch),
            torsoYaw = mix(a.torsoYaw, b.torsoYaw),
            leftArmLift = mix(a.leftArmLift, b.leftArmLift),
            rightArmLift = mix(a.rightArmLift, b.rightArmLift),
            leftElbowBend = mix(a.leftElbowBend, b.leftElbowBend),
            rightElbowBend = mix(a.rightElbowBend, b.rightElbowBend),
            smile = mix(a.smile, b.smile),
            breathRate = mix(a.breathRate, b.breathRate),
        )
    }
}
