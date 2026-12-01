package com.ozkan.altyazi.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakerColorsTest {
    /** Values computed with hash() in assets/vit-tv.html, so phone and TV pick the same colour. */
    @Test
    fun matchesTvPage() {
        assertEquals(3, SpeakerColors.hash("ARTHUR") % SpeakerColors.palette.size)
        assertEquals(1, SpeakerColors.hash("Lamar") % SpeakerColors.palette.size)
    }

    @Test
    fun caseDoesNotChangeColour() {
        assertEquals(SpeakerColors.colorFor("ARTHUR"), SpeakerColors.colorFor("Arthur"))
    }
}
