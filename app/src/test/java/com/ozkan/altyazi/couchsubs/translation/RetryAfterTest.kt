package com.ozkan.altyazi.couchsubs.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class RetryAfterTest {
    @Test
    fun readsGeminiRetryDelay() {
        val body = """{"error":{"code":429,"details":[{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay": "17s"}]}}"""
        assertEquals(17_000L, AiRequest.retryAfterMs(body))
    }

    @Test
    fun defaultsWhenMissing() {
        assertEquals(15_000L, AiRequest.retryAfterMs("""{"error":{"code":429}}"""))
    }
}
