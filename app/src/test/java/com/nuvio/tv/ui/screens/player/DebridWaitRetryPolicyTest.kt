package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridWaitRetryPolicyTest {

    private val policy = DebridWaitRetryPolicy()

    @Test
    fun `checks back off from twenty seconds to a minute`() {
        assertEquals(
            listOf(20_000L, 30_000L, 45_000L, 60_000L, 60_000L, 60_000L),
            (1..6).map { policy.delayBeforeAttempt(it) }
        )
    }

    @Test
    fun `an attempt below one is treated as the first`() {
        assertEquals(20_000L, policy.delayBeforeAttempt(0))
        assertEquals(20_000L, policy.delayBeforeAttempt(-3))
    }

    @Test
    fun `a check is planned while it lands within the cap`() {
        assertEquals(20_000L, policy.nextDelayMs(attempt = 1, elapsedMs = 0L))
        assertEquals(60_000L, policy.nextDelayMs(attempt = 10, elapsedMs = 29 * 60_000L))
    }

    @Test
    fun `no check is planned past thirty minutes`() {
        assertNull(policy.nextDelayMs(attempt = 10, elapsedMs = 29 * 60_000L + 1L))
        assertNull(policy.nextDelayMs(attempt = 40, elapsedMs = 31 * 60_000L))
    }

    @Test
    fun `the whole wait stays within the cap`() {
        var elapsed = 0L
        var attempt = 1
        while (true) {
            val delayMs = policy.nextDelayMs(attempt, elapsed) ?: break
            elapsed += delayMs
            attempt++
        }
        assertTrue(elapsed <= DebridWaitRetryPolicy.DEFAULT_MAX_TOTAL_WAIT_MS)
        assertEquals(DebridWaitRetryPolicy.DEFAULT_MAX_TOTAL_WAIT_MS - 25_000L, elapsed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a zero initial delay is rejected`() {
        DebridWaitRetryPolicy(initialDelayMs = 0L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a cap on the delay below the first delay is rejected`() {
        DebridWaitRetryPolicy(initialDelayMs = 30_000L, maxDelayMs = 10_000L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a shrinking backoff is rejected`() {
        DebridWaitRetryPolicy(backoffFactor = 0.5)
    }
}
