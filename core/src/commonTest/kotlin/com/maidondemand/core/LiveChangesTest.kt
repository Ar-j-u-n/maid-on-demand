package com.maidondemand.core

import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.live.ServerLiveChanges
import com.maidondemand.core.live.concerns
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The live-updates client against a canned event stream (the shape of the server's EventsController). */
class LiveChangesTest {

    private val sent = mutableListOf<HttpRequestData>()

    private fun live(token: String?, foreground: MutableStateFlow<Boolean> = MutableStateFlow(true)) = ServerLiveChanges(
        baseUrl = { "http://server.test:8080/" },
        token = { token },
        foreground = foreground,
        engine = MockEngine { request ->
            sent += request
            respond(
                "event:ready\ndata:{}\n\n" +
                    ": still here\n\n" +
                    "event:booking\ndata:{\"id\":\"b-1\"}\n\n" +
                    "event:something-new\ndata:{\"id\":\"x\"}\n\n" +
                    "event:booking\ndata:not json\n\n" +
                    "event:booking\ndata:{\"id\":\"b-2\"}\n\n",
                HttpStatusCode.OK,
                headersOf("Content-Type", "text/event-stream"),
            )
        },
        backoff = listOf(10.milliseconds),
        onError = { errors += it },
    )

    private val errors = mutableListOf<Throwable>()

    private fun httpTest(block: suspend () -> Unit) = runTest { withContext(Dispatchers.Default) { block() } }

    @Test
    fun readsTheStreamWithTheSignedInTokenAndSkipsWhatItDoesNotKnow() = httpTest {
        val changes = withTimeout(5_000) { live("tok-1").changes().take(3).toList() }

        assertEquals(listOf(LiveChange.Everything, LiveChange.Booking("b-1"), LiveChange.Booking("b-2")), changes)
        assertEquals("http://server.test:8080/api/v1/events", sent.first().url.toString())
        assertEquals("Bearer tok-1", sent.first().headers["Authorization"])
        assertTrue(errors.isEmpty())
    }

    @Test
    fun aRefusedConnectionIsRetried() = httpTest {
        val refused = ServerLiveChanges(
            baseUrl = { "http://server.test:8080" },
            token = { "stale" },
            foreground = MutableStateFlow(true),
            engine = MockEngine { request ->
                sent += request
                respond("{}", HttpStatusCode.Unauthorized, headersOf("Content-Type", "application/json"))
            },
            backoff = listOf(10.milliseconds),
            onError = { errors += it },
        )
        coroutineScope {
            val job = launch { refused.changes().collect {} }
            withTimeout(5_000) { while (sent.size < 3) delay(10) }
            job.cancel()
        }
        assertTrue(errors.first().message!!.contains("401"))
    }

    @Test
    fun reconnectsAfterTheStreamEndsAndSaysToReloadEverything() = httpTest {
        val changes = withTimeout(5_000) { live("tok-1").changes().take(4).toList() }

        assertEquals(LiveChange.Everything, changes[3])
        assertTrue(sent.size >= 2)
    }

    @Test
    fun withoutATokenOrInTheBackgroundItDoesNotConnect() = httpTest {
        coroutineScope {
            val background = MutableStateFlow(false)
            val job = launch { live("tok-1", background).changes().collect {} }
            val signedOut = launch { live(null).changes().collect {} }
            delay(200)
            assertTrue(sent.isEmpty())

            background.value = true
            withTimeout(5_000) { while (sent.isEmpty()) delay(10) }
            job.cancel()
            signedOut.cancel()
        }
    }

    @Test
    fun aScreenReloadsForItsOwnBookingOrAfterReconnecting() {
        assertTrue(LiveChange.Booking("b-1").concerns("b-1"))
        assertFalse(LiveChange.Booking("b-2").concerns("b-1"))
        assertTrue(LiveChange.Booking("b-2").concerns(null))
        assertTrue(LiveChange.Everything.concerns("b-1"))
        assertFalse(LiveChange.Profile("m-1").concerns(null))
    }

    @Test
    fun anAdminsScheduleChangeArrivesAsAProfileChange() = httpTest {
        val stream = ServerLiveChanges(
            baseUrl = { "http://server.test:8080" },
            token = { "tok-1" },
            foreground = MutableStateFlow(true),
            engine = MockEngine {
                respond(
                    "event:ready\ndata:{}\n\nevent:profile\ndata:{\"id\":\"m-7\"}\n\n",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", "text/event-stream"),
                )
            },
            backoff = listOf(10.milliseconds),
        )
        val changes = withTimeout(5_000) { stream.changes().take(2).toList() }

        assertEquals(listOf(LiveChange.Everything, LiveChange.Profile("m-7")), changes)
    }
}
