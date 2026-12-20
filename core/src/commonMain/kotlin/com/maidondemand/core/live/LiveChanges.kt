package com.maidondemand.core.live

import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.identifyDevice
import com.maidondemand.core.http.defaultHttpEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readUTF8Line
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the server says changed, so a screen showing it reloads at once instead of waiting for a poll. */
sealed interface LiveChange {
    /** The stream (re)connected: something may have changed while it was down, so reload what's on screen once. */
    data object Everything : LiveChange

    /** A booking of the signed-in account changed: accepted, handed on, started, refunded... */
    data class Booking(val id: String) : LiveChange

    /** An admin changed professional [id]'s working days, hours, prices or boosts: their availability reloads. */
    data class Profile(val id: String) : LiveChange
}

/** Whether a screen showing [bookingId] (null: a list of bookings) should reload for this change. */
fun LiveChange.concerns(bookingId: String?): Boolean = when (this) {
    LiveChange.Everything -> true
    is LiveChange.Booking -> bookingId == null || id == bookingId
    is LiveChange.Profile -> false
}

/**
 * The maid-booking server's live updates (`GET /api/v1/events`, server-sent events) for the signed-in account,
 * read as plain lines ([EventStreamReader]) so it works on every HTTP engine.
 *
 * [changes] is cold: it connects while collected and while [foreground] is true (a backgrounded app holds no
 * connection), reconnects after [backoff] when the connection drops or the server refuses it, and waits without
 * connecting while there is no token. Events carry only ids; screens read the data through the normal API. Share
 * one collection per app (`shareIn`), so every screen uses the same connection.
 */
class ServerLiveChanges(
    private val baseUrl: () -> String,
    private val token: () -> String?,
    private val foreground: StateFlow<Boolean>,
    engine: HttpClientEngine = defaultHttpEngine(),
    private val backoff: List<Duration> = listOf(1.seconds, 2.seconds, 5.seconds, 10.seconds, 30.seconds),
    /** Told why a connection failed (for a log); the stream retries either way. */
    private val onError: (Throwable) -> Unit = {},
    /** What every request says about the app and the phone ([DeviceContext]); null: nothing (tests). */
    device: DeviceContext? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val client = HttpClient(engine) {
        identifyDevice(device)
        install(HttpTimeout) {
            // The server writes a heartbeat every 20 seconds; silence for a minute means the line is dead.
            socketTimeoutMillis = 60_000
            connectTimeoutMillis = 5_000
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun changes(): Flow<LiveChange> = foreground.flatMapLatest { shown -> if (shown) connected() else emptyFlow() }

    private fun connected(): Flow<LiveChange> = channelFlow {
        var failures = 0
        while (true) {
            val bearer = token()
            if (bearer == null) {
                delay(backoff.last())
                continue
            }
            try {
                client.prepareGet(baseUrl().trimEnd('/') + "/api/v1/events") {
                    header(HttpHeaders.Authorization, "Bearer $bearer")
                    header(HttpHeaders.Accept, "text/event-stream")
                }.execute { response ->
                    check(response.status == HttpStatusCode.OK) { "The server refused live updates: ${response.status}" }
                    val body = response.bodyAsChannel()
                    val events = EventStreamReader()
                    while (true) {
                        val line = body.readUTF8Line() ?: break
                        val event = events.line(line) ?: continue
                        when (event.name) {
                            "ready" -> {
                                failures = 0
                                send(LiveChange.Everything)
                            }
                            "booking" -> runCatching { json.decodeFromString<IdDto>(event.data).id }.getOrNull()
                                ?.let { send(LiveChange.Booking(it)) }
                            "profile" -> runCatching { json.decodeFromString<IdDto>(event.data).id }.getOrNull()
                                ?.let { send(LiveChange.Profile(it)) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Dropped, refused or unreachable: try again shortly, then less often.
                onError(e)
            }
            delay(backoff[minOf(failures, backoff.lastIndex)])
            failures++
        }
    }

    @Serializable
    private class IdDto(val id: String)
}

/**
 * Reads a `text/event-stream` line by line (the server-sent events format): `event:` names the event, `data:` lines
 * are joined with newlines, a line starting with `:` is a comment (the heartbeat), and a blank line ends the event.
 */
internal class EventStreamReader {
    data class Event(val name: String, val data: String)

    private var name: String? = null
    private val data = StringBuilder()

    /** The event a blank line completes, else null. */
    fun line(line: String): Event? {
        if (line.isEmpty()) {
            val done = if (name != null || data.isNotEmpty()) Event(name ?: "message", data.toString()) else null
            name = null
            data.clear()
            return done
        }
        if (line.startsWith(":")) return null
        val field = line.substringBefore(':')
        val value = line.substringAfter(':', "").removePrefix(" ")
        when (field) {
            "event" -> name = value
            "data" -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(value)
            }
        }
        return null
    }
}
