package com.maidondemand.core.simulation

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.SimulationController
import kotlin.random.Random
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Stands between the app and [FakeServer] the way a mobile network would: adds latency, drops requests
 * when offline, and injects 500s and timeouts from the developer menu.
 *
 * The server part runs [NonCancellable]: once a request has "reached the server", the app giving up
 * (timeout, screen closed) does not undo it — exactly the case idempotency keys exist for.
 */
class SimulatedNetwork(
    private val simulation: SimulationController,
    private val random: Random = Random.Default,
) {
    suspend fun <T> call(serverWork: suspend () -> T): T {
        val settings = simulation.settings.value
        if (settings.offline) throw ApiError.Offline()
        val latency = settings.latency
        val wait = if (latency.maxMillis == 0L) 0L else random.nextLong(latency.minMillis, latency.maxMillis + 1)
        // Half the latency on the way up, half on the way down.
        delay(wait / 2)
        if (simulation.shouldFail(Failure.SERVER_ERROR)) throw ApiError.Server(500)
        val responseLost = simulation.shouldFail(Failure.TIMEOUT)
        val result = withContext(NonCancellable) { serverWork() }
        if (responseLost) awaitCancellation() // the response never arrives; the client's timeout fires
        delay(wait - wait / 2)
        return result
    }
}
