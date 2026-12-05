package com.holocall.ai.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextNormalizerTest {

    @Test
    fun `arabic greeting pronounces HOLOCALL smoothly as one Arabic word without spelling`() {
        val greeting = "أهلًا! أنا نوفا، مساعدك الرقمي في HOLOCALL. كيف أستطيع مساعدتك اليوم؟"
        val lang = SpeechTextNormalizer.detectLanguageTag(greeting, "ar")
        assertEquals("ar", lang)

        val spoken = SpeechTextNormalizer.normalizeForSpeech(greeting, lang)
        assertTrue("expected phonetic Arabic هولوكول in: $spoken", spoken.contains("هولوكول"))
        assertFalse("raw ALL-CAPS HOLOCALL must not remain for Arabic TTS: $spoken", spoken.contains("HOLOCALL"))
        assertTrue("greeting text preserved", spoken.contains("كيف أستطيع مساعدتك اليوم؟"))
    }

    @Test
    fun `arabic attached prefixes flow directly into هولوكول`() {
        val text = "كيان رقمي تابع لـ HOLOCALL يعمل بـ HOLOCALL AI ثلاثي الأبعاد 3D"
        val spoken = SpeechTextNormalizer.normalizeForSpeech(text, "ar")
        assertTrue("expected لهولوكول in: $spoken", spoken.contains("لهولوكول"))
        assertTrue("expected بهولوكول in: $spoken", spoken.contains("بهولوكول"))
        assertTrue("expected الذكاء الاصطناعي in: $spoken", spoken.contains("الذكاء الاصطناعي"))
        assertTrue("expected ثلاثي الأبعاد in: $spoken", spoken.contains("ثلاثي الأبعاد"))
    }

    @Test
    fun `english sentence converts ALL-CAPS HOLOCALL and LUMI to title case`() {
        val text = "Hi! I'm LUMI on HOLOCALL — let's talk!"
        val lang = SpeechTextNormalizer.detectLanguageTag(text, "en")
        assertEquals("en", lang)

        val spoken = SpeechTextNormalizer.normalizeForSpeech(text, lang)
        assertTrue("expected Title Case Holocall in: $spoken", spoken.contains("Holocall"))
        assertTrue("expected Title Case Lumi in: $spoken", spoken.contains("Lumi"))
        assertFalse("ALL-CAPS HOLOCALL causes acronym spelling: $spoken", spoken.contains("HOLOCALL"))
        assertFalse("ALL-CAPS LUMI causes acronym spelling: $spoken", spoken.contains("LUMI"))
    }

    @Test
    fun `detects Arabic even when persona fallback is English`() {
        val reply = "مرحبًا بك في HOLOCALL، يسعدني مساعدتك!"
        assertEquals("ar", SpeechTextNormalizer.detectLanguageTag(reply, "en"))
    }

    @Test
    fun `strips markdown and emojis cleanly`() {
        val messy = "**أهلاً!** `HOLOCALL` رائع 🎉 — جرب الآن"
        val spoken = SpeechTextNormalizer.normalizeForSpeech(messy, "ar")
        assertFalse(spoken.contains("*"))
        assertFalse(spoken.contains("`"))
        assertFalse(spoken.contains("🎉"))
        assertTrue(spoken.contains("هولوكول"))
    }
}
