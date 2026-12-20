package com.maidondemand.core.data

import com.maidondemand.core.api.ApiError
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Exponential backoff with jitter, for transient failures only (offline, timeout, 5xx).
 * Business errors (slot taken, declined, invalid) are never retried: sending them again can't help.
 *
 * Only use this around reads, or around writes that carry the same idempotency key on every attempt.
 */
class RetryPolicy(
    val maxAttempts: Int = 3,
    private val initialDelay: Duration = 500.milliseconds,
    private val maxDelay: Duration = 4.seconds,
    private val factor: Double = 2.0,
    private val jitter: Double = 0.2,
    private val random: Random = Random.Default,
) {
    fun delayBefore(attempt: Int): Duration {
        // attempt is the 1-based attempt that just failed
        var d = initialDelay
        repeat(attempt - 1) { d = (d * factor).coerceAtMost(maxDelay) }
        val spread = d * jitter
        return (d - spread + spread * 2 * random.nextDouble()).coerceAtLeast(Duration.ZERO)
    }

    suspend fun <T> run(
        onRetry: (attempt: Int, error: ApiError) -> Unit = { _, _ -> },
        block: suspend (attempt: Int) -> T,
    ): T {
        var attempt = 1
        while (true) {
            try {
                return block(attempt)
            } catch (e: ApiError) {
                if (!e.isTransient || attempt >= maxAttempts) throw e
                onRetry(attempt, e)
                delay(delayBefore(attempt))
                attempt++
            }
        }
    }

    companion object {
        val None = RetryPolicy(maxAttempts = 1)
    }
}
