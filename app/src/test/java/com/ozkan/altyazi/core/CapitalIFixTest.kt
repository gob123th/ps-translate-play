package com.ozkan.altyazi.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CapitalIFixTest {
    private fun fix(t: String) = SubtitleText.fixOcrConfusions(t, english = true)

    @Test
    fun lowercaseLReadAsCapitalI() {
        assertEquals("All good?", fix("AIl good?"))       // seen on the device
        assertEquals("I will go", fix("I wilI go"))
        assertEquals("hello", fix("heIlo"))
        assertEquals("Still here", fix("StiIl here"))
    }

    @Test
    fun realCapitalsStay() {
        assertEquals("AI is here", fix("AI is here"))
        assertEquals("I'm McIntyre", fix("I'm McIntyre"))
        assertEquals("ILLEGAL", fix("ILLEGAL"))
    }
}
