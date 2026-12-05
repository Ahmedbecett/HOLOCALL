package com.holocall.ai.voice

/**
 * Prepares assistant replies for Android TextToSpeech so brand names,
 * acronyms, and mixed Arabic/Latin sentences are spoken directly and fluidly
 * without pausing, cutting out, or spelling words letter by letter.
 *
 * Pure Kotlin (no Android framework dependencies) so every rule is covered by
 * fast JVM unit tests.
 */
object SpeechTextNormalizer {

    private val HOLOCALL_PREFIX_LI = Regex("""لـ\s*holo[\s\-_]*call\b""", RegexOption.IGNORE_CASE)
    private val HOLOCALL_PREFIX_BI = Regex("""بـ\s*holo[\s\-_]*call\b""", RegexOption.IGNORE_CASE)
    private val HOLOCALL_AI = Regex("""\bholo[\s\-_]*call\s+ai\b""", RegexOption.IGNORE_CASE)
    private val HOLOCALL_WORD = Regex("""\bholo[\s\-_]*call\b""", RegexOption.IGNORE_CASE)
    private val NOVA_WORD = Regex("""\bnova\b""", RegexOption.IGNORE_CASE)
    private val ATLAS_WORD = Regex("""\batlas\b""", RegexOption.IGNORE_CASE)
    private val LUMI_WORD = Regex("""\blumi\b""", RegexOption.IGNORE_CASE)
    private val AI_WORD = Regex("""\bai\b""", RegexOption.IGNORE_CASE)
    private val THREE_D_WORD = Regex("""\b3d\b""", RegexOption.IGNORE_CASE)
    private val HD_WORD = Regex("""\bhd\b""", RegexOption.IGNORE_CASE)

    private val MARKDOWN_BULLET = Regex("""(?m)^\s*[-•*]\s+""")
    private val MARKDOWN_HEADING = Regex("""(?m)^\s*#{1,6}\s*""")
    private val MARKDOWN_INLINE = Regex("""[\*`_~]+""")
    private val URL_REGEX = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val PAUSE_SEPARATORS = Regex("""\s*[—–·|]+\s*""")
    private val EXTRA_SPACES = Regex("""\s{2,}""")

    /**
     * Infers the actual spoken language from [text] so an Arabic reply inside
     * an English persona (or vice versa) always uses a matching TTS voice.
     */
    fun detectLanguageTag(text: String, fallbackTag: String = "ar"): String {
        var arabic = 0
        var latin = 0
        var frenchAccents = 0
        for (ch in text) {
            when {
                ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' || ch in '\u08A0'..'\u08FF' -> arabic++
                ch in 'a'..'z' || ch in 'A'..'Z' -> latin++
                ch in "éèêëàâçùûôîïœÉÈÊËÀÂÇÙÛÔÎÏŒ" -> {
                    latin++
                    frenchAccents++
                }
            }
        }
        return when {
            arabic >= 2 && arabic * 3 >= latin -> "ar"
            latin > 0 -> {
                if (frenchAccents > 0 || fallbackTag.startsWith("fr", ignoreCase = true)) "fr" else "en"
            }
            else -> fallbackTag.ifBlank { "ar" }
        }
    }

    /**
     * Returns TTS-ready spoken text for [languageTag].
     *
     * Display bubbles keep the original text; only the audio synthesizer reads
     * the normalized form so `HOLOCALL` is spoken cleanly in one breath:
     *  - Arabic TTS: `HOLOCALL` -> `هولوكول` (avoids Arabic->English engine stall / letter spelling)
     *  - Latin TTS:  `HOLOCALL` -> `Holocall` (avoids ALL-CAPS acronym spelling `H-O-L-O-C-A-L-L`)
     */
    fun normalizeForSpeech(text: String, languageTag: String): String {
        var out = text.trim()
        if (out.isEmpty()) return ""

        out = URL_REGEX.replace(out, "")
        out = MARKDOWN_HEADING.replace(out, "")
        out = MARKDOWN_BULLET.replace(out, "")
        out = MARKDOWN_INLINE.replace(out, "")
        out = stripEmojis(out)
        val isArabic = languageTag.startsWith("ar", ignoreCase = true)
        out = PAUSE_SEPARATORS.replace(out, if (isArabic) "، " else ", ")

        if (isArabic) {
            out = HOLOCALL_PREFIX_LI.replace(out, "لهولوكول")
            out = HOLOCALL_PREFIX_BI.replace(out, "بهولوكول")
            out = HOLOCALL_AI.replace(out, "هولوكول للذكاء الاصطناعي")
            out = HOLOCALL_WORD.replace(out, "هولوكول")
            out = NOVA_WORD.replace(out, "نوفا")
            out = ATLAS_WORD.replace(out, "أطلس")
            out = LUMI_WORD.replace(out, "لومي")
            out = AI_WORD.replace(out, "الذكاء الاصطناعي")
            out = THREE_D_WORD.replace(out, "ثلاثي الأبعاد")
            out = HD_WORD.replace(out, "عالي الدقة")
        } else {
            out = HOLOCALL_WORD.replace(out, "Holocall")
            out = NOVA_WORD.replace(out, "Nova")
            out = ATLAS_WORD.replace(out, "Atlas")
            out = LUMI_WORD.replace(out, "Lumi")
        }

        out = EXTRA_SPACES.replace(out, " ").trim()
        return out
    }

    private fun stripEmojis(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val count = Character.charCount(cp)
            val isPictograph = cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp == 0xFE0F ||
                cp == 0x200D
            if (!isPictograph) {
                sb.appendCodePoint(cp)
            }
            i += count
        }
        return sb.toString()
    }
}
