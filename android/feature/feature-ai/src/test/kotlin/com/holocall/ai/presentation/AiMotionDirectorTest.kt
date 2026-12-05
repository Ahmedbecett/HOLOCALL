package com.holocall.ai.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiMotionDirectorTest {

    @Test
    fun `classifies Arabic and English conversational intents accurately`() {
        assertEquals(
            ConversationIntent.GREETING_QUESTION,
            AiMotionDirector.classifyIntent("أهلًا! أنا نوفا، مساعدك الرقمي في HOLOCALL. كيف أستطيع مساعدتك اليوم؟"),
        )
        assertEquals(
            ConversationIntent.GREETING,
            AiMotionDirector.classifyIntent("مرحبًا بك صديقي!"),
        )
        assertEquals(
            ConversationIntent.QUESTION,
            AiMotionDirector.classifyIntent("كيف يعمل الذكاء الاصطناعي في التطبيق؟"),
        )
        assertEquals(
            ConversationIntent.AFFIRMATIVE,
            AiMotionDirector.classifyIntent("بالتأكيد! يسعدني جدًا مساعدتك في ذلك."),
        )
        assertEquals(
            ConversationIntent.NEGATIVE_EMPATHY,
            AiMotionDirector.classifyIntent("آسف، لا أستطيع الوصول إلى مكالماتك الخاصة."),
        )
        assertEquals(
            ConversationIntent.EXPLAINING,
            AiMotionDirector.classifyIntent("تعمل التقنية عبر معالجة الصوت مباشرة على الجهاز."),
        )
    }

    @Test
    fun `greeting speaking raises right hand with warm smile and transitions to question`() {
        val early = AiMotionDirector.evaluate(
            timeSec = 1.0f,
            phaseElapsedSec = 1.0f,
            phase = ConversationPhase.SPEAKING,
            activeIntent = ConversationIntent.GREETING_QUESTION,
            speakingAmplitude = 0.7f,
        )
        assertTrue("greeting should raise right arm (${early.rightArmLift})", early.rightArmLift > 0.5f)
        assertTrue("greeting should smile warmly (${early.smile})", early.smile > 0.6f)

        val later = AiMotionDirector.evaluate(
            timeSec = 4.0f,
            phaseElapsedSec = 4.0f,
            phase = ConversationPhase.SPEAKING,
            activeIntent = ConversationIntent.GREETING_QUESTION,
            speakingAmplitude = 0.7f,
        )
        assertTrue("question part should tilt head curiously (${later.headRoll})", later.headRoll > 4.5f)
    }

    @Test
    fun `thinking tilts chin slightly upward and looks aside thoughtfully`() {
        val thinking = AiMotionDirector.evaluate(
            timeSec = 2.0f,
            phaseElapsedSec = 1.0f,
            phase = ConversationPhase.THINKING,
            activeIntent = ConversationIntent.QUESTION,
            speakingAmplitude = 0f,
        )
        assertTrue("thinking should tilt chin slightly up (${thinking.headPitch})", thinking.headPitch < -2f)
        assertTrue("thinking should glance thoughtfully aside (${thinking.headYaw})", thinking.headYaw < -3f)
        assertTrue("thinking should lift hand subtly (${thinking.rightElbowBend})", thinking.rightElbowBend > 0.25f)
    }

    @Test
    fun `listening leans forward attentively and reacts to questions`() {
        val listening = AiMotionDirector.evaluate(
            timeSec = 1.0f,
            phaseElapsedSec = 1.0f,
            phase = ConversationPhase.LISTENING,
            activeIntent = ConversationIntent.QUESTION,
            speakingAmplitude = 0f,
        )
        assertTrue("listening should lean slightly forward (${listening.torsoPitch})", listening.torsoPitch > 2f)
        assertTrue("listening to a question should tilt head (${listening.headRoll})", listening.headRoll > 5f)
    }

    @Test
    fun `speaking gestures scale naturally with real audio amplitude`() {
        val quiet = AiMotionDirector.evaluate(
            timeSec = 2.5f,
            phaseElapsedSec = 2.5f,
            phase = ConversationPhase.SPEAKING,
            activeIntent = ConversationIntent.EXPLAINING,
            speakingAmplitude = 0.0f,
        )
        val loud = AiMotionDirector.evaluate(
            timeSec = 2.5f,
            phaseElapsedSec = 2.5f,
            phase = ConversationPhase.SPEAKING,
            activeIntent = ConversationIntent.EXPLAINING,
            speakingAmplitude = 0.9f,
        )
        assertTrue(
            "loud speech must drive stronger arm emphasis (${loud.rightArmLift + loud.leftArmLift} vs ${quiet.rightArmLift + quiet.leftArmLift})",
            (loud.rightArmLift + loud.leftArmLift) > (quiet.rightArmLift + quiet.leftArmLift),
        )
    }
}
