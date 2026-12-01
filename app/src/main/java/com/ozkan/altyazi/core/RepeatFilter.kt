package com.ozkan.altyazi.core

/**
 * PSTranslatePlay: OCR sometimes reads the same subtitle twice — once with the coloured speaker
 * name ("Lucia: Hey!") and once without it ("Hey!"), or with a letter or two different. Those
 * repeats would stack as new lines on the phone and the TV. This decides, for each committed line,
 * whether it is new, a repeat to drop, or a better read (now with the name) of the last line.
 *
 * Pure Kotlin, so it is unit-tested.
 */
class RepeatFilter(
    private val windowMs: Long = 12_000,
    private val keep: Int = 4,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    sealed interface Decision {
        data object New : Decision
        /** Same line as one shown a moment ago: drop it. */
        data object Repeat : Decision
        /** Same line as [lineId], now read with its speaker name: show it in place of that line. */
        data class Upgrade(val lineId: Long) : Decision
    }

    private data class Seen(val key: String, val hasSpeaker: Boolean, val lineId: Long, val at: Long)

    private val recent = ArrayDeque<Seen>()

    fun check(text: String): Decision {
        val now = clock()
        while (recent.isNotEmpty() && now - recent.first().at > windowMs) recent.removeFirst()
        val line = SubtitleText.splitSpeaker(text)
        val key = key(line.body)
        if (key.isEmpty()) return Decision.New
        val match = recent.lastOrNull { similar(it.key, key) } ?: return Decision.New
        return if (line.speaker != null && !match.hasSpeaker) Decision.Upgrade(match.lineId) else Decision.Repeat
    }

    /** Remembers a line that was shown (or replaced) under [lineId]. */
    fun remember(text: String, lineId: Long) {
        val line = SubtitleText.splitSpeaker(text)
        val key = key(line.body)
        if (key.isEmpty()) return
        recent.removeAll { it.lineId == lineId }
        recent.addLast(Seen(key, line.speaker != null, lineId, clock()))
        while (recent.size > keep) recent.removeFirst()
    }

    fun reset() = recent.clear()

    companion object {
        /** Letters and digits only, lower case; OCR's Turkish dotless ı counts as i. */
        fun key(body: String): String = body.lowercase().replace('ı', 'i').filter { it.isLetterOrDigit() }

        /** Near-identical reads: at most one edit per 6 characters (and at least one allowed). */
        fun similar(a: String, b: String): Boolean {
            if (a == b) return true
            val longer = maxOf(a.length, b.length)
            if (longer < 3) return false
            val allowed = maxOf(1, longer / 6)
            if (kotlin.math.abs(a.length - b.length) > allowed) return false
            return distance(a, b, allowed) <= allowed
        }

        /** Levenshtein distance, stopping early once it exceeds [limit]. */
        private fun distance(a: String, b: String, limit: Int): Int {
            var prev = IntArray(b.length + 1) { it }
            var cur = IntArray(b.length + 1)
            for (i in 1..a.length) {
                cur[0] = i
                var rowMin = cur[0]
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                    rowMin = minOf(rowMin, cur[j])
                }
                if (rowMin > limit) return limit + 1
                val t = prev; prev = cur; cur = t
            }
            return prev[b.length]
        }
    }
}
