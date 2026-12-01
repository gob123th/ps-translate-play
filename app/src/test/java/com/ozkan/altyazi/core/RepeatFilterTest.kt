package com.ozkan.altyazi.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RepeatFilterTest {
    private var now = 0L
    private val filter = RepeatFilter(clock = { now })

    private fun commit(text: String, id: Long): RepeatFilter.Decision =
        filter.check(text).also { if (it == RepeatFilter.Decision.New) filter.remember(text, id) }

    @Test
    fun sameLineWithoutNameIsDropped() {
        assertEquals(RepeatFilter.Decision.New, commit("Lucia: Hey!", 1))
        assertEquals(RepeatFilter.Decision.Repeat, commit("Hey!", 2))
    }

    @Test
    fun nameReadLaterReplacesTheLineWithoutIt() {
        assertEquals(RepeatFilter.Decision.New, commit("bro", 1))
        assertEquals(RepeatFilter.Decision.Upgrade(1), filter.check("Lucia: bro."))
    }

    @Test
    fun ocrSlipsStillCountAsTheSameLine() {
        // Seen on the device: dotless ı and a dropped letter.
        assertEquals(RepeatFilter.Decision.New, commit("fuckın 'werdo", 1))
        assertEquals(RepeatFilter.Decision.Upgrade(1), filter.check("Local: Fuckin 'Weirdo ..."))
    }

    @Test
    fun differentLinesAreNew() {
        assertEquals(RepeatFilter.Decision.New, commit("Lucia: I feel good about everything", 1))
        assertEquals(RepeatFilter.Decision.New, commit("Lucia: I feel like you're all good", 2))
    }

    @Test
    fun aLineCanComeBackAfterAWhile() {
        assertEquals(RepeatFilter.Decision.New, commit("Hey!", 1))
        now += 13_000
        assertEquals(RepeatFilter.Decision.New, commit("Hey!", 2))
    }
}
