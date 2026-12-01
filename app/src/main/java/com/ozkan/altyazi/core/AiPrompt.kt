package com.ozkan.altyazi.core

/**
 * Prompting and output validation for on-device LLM subtitle translation.
 *
 * The model receives the OCR text (which may still contain recognition mistakes) together with the
 * last few subtitles and their translations, so names, forms of address and tone stay consistent.
 * Its reply is accepted only if it looks like a translation of this one subtitle.
 */
object AiPrompt {

    data class ContextLine(val source: String, val translation: String)

    /** Kept short on purpose: every token here is prefilled for each subtitle. */
    fun systemInstruction(sourceLanguage: String, targetLanguage: String): String =
        "Translate game/TV subtitles from $sourceLanguage to natural, concise $targetLanguage. " +
            "The input comes from OCR and may have spacing or spelling errors; fix them silently. " +
            "Slang by meaning. Keep names unchanged. Reply with the translation only." +
            (if (targetLanguage == "Thai") THAI_TONE else "")

    /**
     * PSTranslatePlay: a small on-device model defaults to polite Thai ("สวัสดีครับ/ค่ะ") and softens
     * insults. Game characters talk rough; one short line fixes the register.
     */
    private const val THAI_TONE = " Follow the Tone line. rude: กู/มึง, keep the swearing, never soften." +
        " casual: friendly spoken Thai (ฉัน/เธอ/แก), no วะ. Never ครับ/ค่ะ."

    /** Rude, angry or swearing English (decides the Thai register, since a small model can't). */
    private val rude = Regex(
        "\\b(fuck\\w*|motherfuck\\w*|shit\\w*|bitch\\w*|ass|asshole|bastard|dick|piss\\w*|damn\\w*|goddamn\\w*|" +
            "hell|crap|screw you|get lost|shut up|shut the|idiot|moron|stupid|dumbass|jackass|prick|cunt|whore|" +
            "puss\\w*|scum\\w*|piece of)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun isRude(text: String): Boolean = rude.containsMatchIn(text)

    private val politeSlash = Regex("\\s*(ครับ\\s*/\\s*ค่ะ|ค่ะ\\s*/\\s*ครับ)")
    private val politeEnd = Regex("(ครับ|ค่ะ|คะ)(?=\\s*[!?.…]*\\s*$)")

    /** Drops the polite particles a small model still adds ("สวัสดีครับ/ค่ะ" → "สวัสดี"). */
    fun casualThai(text: String): String =
        text.lines().joinToString("\n") { it.replace(politeSlash, "").replace(politeEnd, "").trimEnd() }

    fun userMessage(subtitle: String, context: List<ContextLine>, thai: Boolean = false): String = buildString {
        if (context.isNotEmpty()) {
            append("Earlier subtitles, for context only (do not translate them again):\n")
            context.forEach { append("- ").append(it.source).append(" => ").append(it.translation).append('\n') }
            append('\n')
        }
        if (thai) append("Tone: ").append(if (isRude(subtitle)) "rude" else "casual").append('\n')
        append("Subtitle to translate:\n").append(subtitle)
    }

    private val chattyPrefix = Regex(
        "^(here(?:'s| is)[^:]*:|translation:|translated:|çeviri:|türkçe:|sure[,!]?)\\s*",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Cleans the model reply and checks it is plausibly a translation of [source].
     * @return the translation, or null if the reply should be discarded
     */
    fun acceptTranslation(source: String, reply: String?, sameLanguage: Boolean = false): String? {
        val lines = reply
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toList()
            .orEmpty()
        if (lines.isEmpty()) return null

        // Subtitles have at most a few lines; anything longer is the model rambling.
        val text = lines.take(MAX_LINES).joinToString("\n")
            .replace(chattyPrefix, "")
            .trim()
            .removeSurrounding("\"").removeSurrounding("“", "”").removeSurrounding("«", "»")
            .trim()
        if (text.isEmpty()) return null

        val ratio = text.length.toDouble() / source.length.coerceAtLeast(1)
        if (ratio < MIN_LENGTH_RATIO || ratio > MAX_LENGTH_RATIO) return null

        // An echo of the source means the model did not translate.
        if (!sameLanguage && TextSimilarity.ratio(text, source) > ECHO_SIMILARITY) return null
        return text
    }

    private const val MAX_LINES = 3
    private const val MIN_LENGTH_RATIO = 0.3
    private const val MAX_LENGTH_RATIO = 3.0
    private const val ECHO_SIMILARITY = 0.9
}
