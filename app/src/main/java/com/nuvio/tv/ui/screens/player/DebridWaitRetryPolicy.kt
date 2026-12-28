package com.nuvio.tv.ui.screens.player

import kotlin.math.min
import kotlin.math.roundToLong

/**
 * When to look again at a link whose debrid service is still downloading the release.
 *
 * The first check comes [initialDelayMs] after the clip was seen, each later one [backoffFactor]
 * times further out up to [maxDelayMs], so a release that is ready in a minute starts quickly and
 * one that takes an hour does not keep asking the add-on every few seconds. No check is planned
 * past [maxTotalWaitMs]: the wait then stops and leaves the choice to the user.
 */
internal class DebridWaitRetryPolicy(
    private val initialDelayMs: Long = 20_000L,
    private val maxDelayMs: Long = 60_000L,
    private val backoffFactor: Double = 1.5,
    private val maxTotalWaitMs: Long = DEFAULT_MAX_TOTAL_WAIT_MS
) {
    init {
        require(initialDelayMs > 0L) { "initialDelayMs must be positive" }
        require(maxDelayMs >= initialDelayMs) { "maxDelayMs must be at least initialDelayMs" }
        require(backoffFactor >= 1.0) { "backoffFactor must be at least 1" }
    }

    /** The delay before check number [attempt], counted from 1, ignoring the total cap. */
    fun delayBeforeAttempt(attempt: Int): Long {
        var delayMs = initialDelayMs.toDouble()
        repeat((attempt - 1).coerceAtLeast(0)) {
            delayMs *= backoffFactor
            if (delayMs >= maxDelayMs) return maxDelayMs
        }
        return min(delayMs.roundToLong(), maxDelayMs)
    }

    /**
     * The delay before check number [attempt] after [elapsedMs] of waiting, or `null` when that
     * check would land past the total cap and the wait should stop instead.
     */
    fun nextDelayMs(attempt: Int, elapsedMs: Long): Long? {
        val delayMs = delayBeforeAttempt(attempt)
        return if (elapsedMs.coerceAtLeast(0L) + delayMs > maxTotalWaitMs) null else delayMs
    }

    companion object {
        const val DEFAULT_MAX_TOTAL_WAIT_MS: Long = 30 * 60_000L
    }
}
