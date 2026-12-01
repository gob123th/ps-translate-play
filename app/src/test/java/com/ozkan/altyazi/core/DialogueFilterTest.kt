package com.ozkan.altyazi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueFilterTest {
    @Test
    fun platesPricesAndClocksAreNoise() {
        listOf("6ABC123", "LS 4821", "B-1234", "8TRX 512", "$1,250", "12:30", "100 m", "2/3").forEach {
            assertTrue(it, DialogueFilter.isNoise(it))
        }
    }

    @Test
    fun dialogueIsKept() {
        listOf(
            "Lucia: Hey!", "I was born in 1999, man.", "RUN!", "Give me 5 minutes.", "Fuckin 'Weirdo ...",
            "WHERE ARE YOU?", "OK", "I'M 21",
        ).forEach { assertFalse(it, DialogueFilter.isNoise(it)) }
    }

    @Test
    fun capsSignNextToDialogueIsDropped() {
        assertEquals(listOf(false, true), DialogueFilter.keep(listOf("POLICE", "Get in the car, now.")))
    }

    @Test
    fun allCapsSubtitlesStay() {
        assertEquals(listOf(true, true), DialogueFilter.keep(listOf("RUN", "GET IN THE CAR")))
    }

    @Test
    fun plateNextToSubtitleLeavesOnlyTheSubtitle() {
        assertEquals(listOf(true, false), DialogueFilter.keep(listOf("Lucia: Let's go.", "6ABC123")))
    }

    @Test
    fun dialogueOnlyDropsSignsMenusAndHints() {
        listOf("Vice City Beach", "Press X to skip", "Hold △ to run", "POLICE", "Ammu-Nation", "Mission Passed", "A PICK UP").forEach {
            assertFalse(it, DialogueFilter.isDialogue(it))
        }
    }

    @Test
    fun dialogueOnlyKeepsSpokenLines() {
        listOf("Lucia: Hey!", "bro.", "I told you, man", "WHERE ARE YOU?", "Fuckin 'Weirdo ...", "No.", "Let's go").forEach {
            assertTrue(it, DialogueFilter.isDialogue(it))
        }
    }

    @Test
    fun wrappedSubtitleKeepsItsSecondLine() {
        // Same paragraph (block 0): judged as one sentence, so the Title Case second line stays.
        val lines = listOf("Lucia: Meet me tonight at", "Vice City Beach", "Ammu-Nation")
        assertEquals(listOf(true, true, false), DialogueFilter.keep(lines, dialogueOnly = true, blocks = listOf(0, 0, 1)))
    }

    @Test
    fun wrappedOneWordEndingStays() {
        val lines = listOf("Get in the car before they see", "US")
        assertEquals(listOf(true, true), DialogueFilter.keep(lines, dialogueOnly = true, blocks = listOf(0, 0)))
    }
}
