package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.data.RetryPolicy
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

class NetworkAndRetryTest {
    private val noJitter = RetryPolicy(maxAttempts = 4, jitter = 0.0)

    @Test
    fun `backoff doubles up to the cap`() {
        assertEquals(listOf(500, 1000, 2000, 4000, 4000), (1..5).map { noJitter.delayBefore(it).inWholeMilliseconds.toInt() })
        val jittered = RetryPolicy(jitter = 0.2)
        repeat(100) { assertEquals(true, jittered.delayBefore(2) in 800.milliseconds..1200.milliseconds) }
    }

    @Test
    fun `transient errors are retried with backoff - then given up`() = runTest {
        var calls = 0
        val retries = mutableListOf<Int>()
        assertFailsWith<ApiError.Server> {
            noJitter.run(onRetry = { attempt, _ -> retries += attempt }) { calls++; throw ApiError.Server(500) }
        }
        assertEquals(4, calls)
        assertEquals(listOf(1, 2, 3), retries)
        assertEquals(500L + 1000 + 2000, currentTime)
    }

    @Test
    fun `business errors are not retried`() = runTest {
        var calls = 0
        assertFailsWith<ApiError.SlotUnavailable> { noJitter.run { calls++; throw ApiError.SlotUnavailable() } }
        assertEquals(1, calls)
    }

    @Test
    fun `succeeds once the transient error clears`() = runTest {
        var calls = 0
        val value = noJitter.run { if (++calls < 3) throw ApiError.Timeout() else "ok" }
        assertEquals("ok", value)
        assertEquals(3, calls)
    }

    @Test
    fun `offline fails fast without reaching the server`() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler), retry = RetryPolicy.None)
        backend.simulation.setOffline(true)
        assertFailsWith<ApiError.Offline> { backend.api.login("9876543210") }
    }

    @Test
    fun `a lost response times out on the client but the server did the work`() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler), retry = RetryPolicy.None)
        val session = backend.loggedIn()
        backend.simulation.setFailure(Failure.TIMEOUT, FailureMode.ONCE)
        val start = currentTime
        assertFailsWith<ApiError.Timeout> { backend.bookings.createBooking(holdRequest(TUESDAY_10AM), "k1") }
        assertEquals(7.seconds.inWholeMilliseconds, currentTime - start)
        // The hold exists. Retrying with the same key gets it back instead of failing with "slot taken".
        assertEquals(1, backend.api.bookings(session.customerId).size)
        val retried = backend.bookings.createBooking(holdRequest(TUESDAY_10AM), "k1")
        assertEquals(backend.api.bookings(session.customerId).single().id, retried.id)
    }

    @Test
    fun `retry with the same key turns a lost response into a single booking`() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val session = backend.loggedIn()
        backend.simulation.setFailure(Failure.TIMEOUT, FailureMode.ONCE)
        val retries = mutableListOf<Int>()
        backend.bookings.createBooking(holdRequest(TUESDAY_10AM), "k1", onRetry = { attempt, _ -> retries += attempt })
        assertEquals(listOf(1), retries)
        assertEquals(1, backend.api.bookings(session.customerId).size)
    }

    @Test
    fun `server errors on every call surface after the retries`() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        backend.simulation.setFailure(Failure.SERVER_ERROR, FailureMode.ALWAYS)
        assertFailsWith<ApiError.Server> { backend.loggedIn() }
        backend.simulation.setFailure(Failure.SERVER_ERROR, FailureMode.OFF)
        backend.loggedIn()
    }
}
