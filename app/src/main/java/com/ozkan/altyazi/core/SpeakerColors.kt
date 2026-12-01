package com.ozkan.altyazi.core

/**
 * PSTranslatePlay: each speaker name ("ARTHUR: ...") gets its own colour, the same one every time.
 * The TV page (assets/vit-tv.html) uses the same palette and hash so phone and TV match.
 */
object SpeakerColors {
    /** Bright colours that stay readable over dark and busy game pictures. */
    val palette: List<Long> = listOf(
        0xFFFFC74D, // amber
        0xFF5CD3FF, // sky
        0xFFFF7AA8, // pink
        0xFF7CE38B, // green
        0xFFC49BFF, // violet
        0xFFFF9A5C, // orange
        0xFF4DE0D0, // teal
        0xFFF2E85C, // lemon
    )

    /** Same as `hash()` in vit-tv.html. */
    fun hash(name: String): Int {
        var h = 0L
        for (c in name.lowercase()) h = (h * 31 + c.code) % 2147483647L
        return h.toInt()
    }

    fun colorFor(name: String): Long = palette[hash(name) % palette.size]
}
