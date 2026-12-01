package com.ozkan.altyazi.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SlangNormalizerTest {
    @Test
    fun linesSeenOnTheDevice() {
        assertEquals("Fucking 'Weird guy ...", SlangNormalizer.normalize("Fuckin 'Weirdo ..."))
        assertEquals("fucking 'weird guy", SlangNormalizer.normalize("fuckın 'weirdo"))
        assertEquals("buddy.", SlangNormalizer.normalize("bro."))
        assertEquals("hey, stop talking", SlangNormalizer.normalize("'ey, stop talkin'"))
    }

    @Test
    fun contractions() {
        assertEquals("I'm going to get them", SlangNormalizer.normalize("I'm gonna get 'em"))
        assertEquals("Come on, you don't know", SlangNormalizer.normalize("C'mon, ya dunno"))
    }

    @Test
    fun normalWordsAreLeftAlone() {
        val text = "They say the key is broken, nothing more"
        assertEquals(text, SlangNormalizer.normalize(text))
        assertEquals("fucking", SlangNormalizer.normalize("fucking"))
        assertEquals("yesterday", SlangNormalizer.normalize("yesterday"))
    }

    @Test
    fun droppedGAndAint() {
        assertEquals("I am not wasting my time on you.", SlangNormalizer.normalize("I ain't wastin' my time on you."))
        assertEquals("They are not going nowhere", SlangNormalizer.normalize("They ain't goin' nowhere"))
    }
}
