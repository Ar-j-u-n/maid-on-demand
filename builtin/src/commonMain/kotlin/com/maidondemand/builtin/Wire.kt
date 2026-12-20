package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.simulation.SimulatedNetwork
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * What stands between the app and the built-in server, as HTTP would: every call goes through the [network] (the
 * developer menu's latency, offline, 500s and lost answers) and gives up after [requestTimeout], as the app's HTTP
 * client does.
 */
class Wire(private val network: SimulatedNetwork, private val requestTimeout: Duration = 7.seconds) {

    suspend fun <T> send(work: suspend () -> T): T = try {
        withTimeout(requestTimeout) { network.call(work) }
    } catch (e: TimeoutCancellationException) {
        throw ApiError.Timeout()
    }
}
