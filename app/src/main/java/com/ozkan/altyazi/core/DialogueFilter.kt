package com.ozkan.altyazi.core

/**
 * PSTranslatePlay: text inside the subtitle frame that is not dialogue — licence plates, prices,
 * clocks, street numbers, one-word signs ("POLICE", "EXIT") — would be read and translated like a
 * subtitle. It is dropped line by line before the OCR picks the subtitle lines (a big plate could
 * otherwise be taken as the subtitle size and push the real, smaller subtitle out).
 *
 * Pure Kotlin, so it is unit-tested.
 */
object DialogueFilter {
    /** Capitals, digits and separators only, short, with a digit: "6ABC123", "LS 4821", "B-1234". */
    private val plate = Regex("^[A-Z0-9][A-Z0-9 .\\-·•]{2,11}$")
    private val sentencePunctuation = Regex("[.!?…,;:'\"“”’]")

    /** Button prompts and HUD hints: "Press X to skip", "Hold △", "Tap to continue". */
    private val hudHint = Regex("^(press|hold|tap|click|select|skip|continue|back|options|pause|map|menu|loading)\\b", RegexOption.IGNORE_CASE)
    private val sentenceEnd = Regex("[.?!…]['\"”’)]*$")

    /**
     * Dialogue only (setting): a line is kept when it reads like spoken dialogue — it has a speaker
     * name, or it is a sentence (two or more words with lower case, or it ends like a sentence).
     * Single words, Title Case names ("Vice City Beach") and button prompts are dropped.
     */
    fun isDialogue(raw: String): Boolean {
        val text = raw.trim()
        if (SubtitleText.splitSpeaker(text).speaker != null) return true
        if (hudHint.containsMatchIn(text)) return false
        val words = text.split(Regex("\\s+")).filter { w -> w.any(Char::isLetter) }
        if (words.isEmpty()) return false
        if (sentenceEnd.containsMatchIn(text) && words.size >= 1 && text.count(Char::isLetter) >= 2) return true
        if (words.size < 2) return false
        // Short ALL-CAPS text without sentence punctuation is a HUD/notification ("A PICK UP").
        if (words.size <= 3 && !text.any(Char::isLowerCase) && !sentencePunctuation.containsMatchIn(text)) return false
        // Title Case labels: every word starts with a capital and there is no sentence ending.
        val titleCase = words.all { w -> w.first { it.isLetter() }.isUpperCase() } && words.any { w -> w.any(Char::isLowerCase) }
        if (titleCase) return false
        return words.any { w -> w.any(Char::isLowerCase) } || words.size >= 3
    }

    /**
     * Which of the OCR [lines] (in any order) to keep. [blocks] gives each line's paragraph (ML Kit
     * text block): with [dialogueOnly], a paragraph is judged as a whole, so a subtitle that wraps
     * onto a second line ("Meet me tonight at" / "Vice City Beach") keeps both lines.
     */
    fun keep(lines: List<String>, dialogueOnly: Boolean = false, blocks: List<Int> = lines.indices.toList()): List<Boolean> {
        val dialogueBlocks: Set<Int> = if (!dialogueOnly) emptySet() else
            lines.indices.groupBy { blocks[it] }
                .filterValues { idx -> isDialogue(idx.filterNot { isNoise(lines[it]) }.joinToString(" ") { lines[it].trim() }) }
                .keys
        val noise = lines.indices.map { i -> isNoise(lines[i]) || (dialogueOnly && blocks[i] !in dialogueBlocks) }
        val continuation = lines.indices.map { i -> dialogueOnly && blocks.count { it == blocks[i] } > 1 }
        // A one-word ALL-CAPS line is a sign only next to normal mixed-case dialogue: games that
        // write their subtitles in capitals keep theirs.
        val mixedCaseDialogue = lines.indices.any { !noise[it] && hasLowercase(lines[it]) && wordCount(lines[it]) >= 2 }
        return lines.indices.map { i ->
            when {
                noise[i] -> false
                // (a one-word line inside a dialogue paragraph is the end of a wrapped sentence)
                mixedCaseDialogue && !continuation[i] && isCapsSign(lines[i]) -> false
                else -> true
            }
        }
    }

    fun isNoise(raw: String): Boolean {
        val text = raw.trim()
        val alnum = text.count { it.isLetterOrDigit() }
        if (alnum == 0) return true
        val digits = text.count { it.isDigit() }
        // Licence plates and codes.
        if (digits >= 1 && plate.matches(text)) return true
        // Prices, clocks, distances, counters: mostly (over 60 %) digits. "I'M 21" is half: kept.
        if (digits * 5 > alnum * 3) return true
        return false
    }

    private fun isCapsSign(text: String): Boolean {
        val t = text.trim()
        return wordCount(t) == 1 && !hasLowercase(t) && t.any { it.isLetter() } && !sentencePunctuation.containsMatchIn(t)
    }

    private fun hasLowercase(text: String) = text.any { it.isLowerCase() }

    private fun wordCount(text: String) = text.trim().split(Regex("\\s+")).count { it.any(Char::isLetterOrDigit) }
}
