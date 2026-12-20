package com.maidondemand.core

import com.maidondemand.core.push.PushPlatform
import com.maidondemand.core.push.PushTokenSource
import com.maidondemand.core.push.ServerPushRegistration
import com.maidondemand.core.push.SimulatedPushTokens
import com.maidondemand.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The device's push token reaches the server for whoever is signed in, again after a failure or a new token. Real
 * time, as the HTTP engine runs on its own threads (as in [LiveChangesTest]).
 */
class PushRegistrationTest {

    private class Tokens(initial: String?) : PushTokenSource {
        val current = MutableStateFlow(initial)
        override val platform = PushPlatform.ANDROID
        override fun tokens(): Flow<String?> = current
    }

    private data class Sent(val bearer: String?, val body: String)

    private fun httpTest(block: suspend CoroutineScope.() -> Unit) = runTest {
        withContext(Dispatchers.Default) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                scope.block()
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun eachSignInAndEachNewTokenIsRegisteredWithTheServer() = httpTest {
        val sent = Channel<Sent>(Channel.UNLIMITED)
        val engine = MockEngine { request ->
            assertEquals("http://server/api/v1/me/devices", request.url.toString())
            sent.send(Sent(request.headers["Authorization"], request.body.toByteArray().decodeToString()))
            respond("", HttpStatusCode.NoContent)
        }
        val session = MutableStateFlow<String?>(null)
        val tokens = Tokens("fcm-1")
        ServerPushRegistration({ "http://server/" }, session, tokens, engine).start(this)

        assertNull(withTimeoutOrNull(200) { sent.receive() }, "nothing is sent while signed out")
        session.value = "bearer-a"
        assertEquals(Sent("Bearer bearer-a", """{"token":"fcm-1","platform":"ANDROID"}"""), withTimeout(5_000) { sent.receive() })
        tokens.current.value = "fcm-2"
        assertEquals(Sent("Bearer bearer-a", """{"token":"fcm-2","platform":"ANDROID"}"""), withTimeout(5_000) { sent.receive() })
        session.value = "bearer-b"
        assertEquals("Bearer bearer-b", withTimeout(5_000) { sent.receive() }.bearer)
    }

    @Test
    fun aFailedRegistrationIsTriedAgainLater() = httpTest {
        val calls = Channel<Int>(Channel.UNLIMITED)
        var count = 0
        val engine = MockEngine {
            count++
            calls.send(count)
            respond("", if (count == 1) HttpStatusCode.ServiceUnavailable else HttpStatusCode.NoContent)
        }
        ServerPushRegistration({ "http://server" }, MutableStateFlow("bearer-a"), Tokens("fcm-1"), engine,
            backoff = listOf(20.milliseconds)).start(this)
        assertEquals(1, withTimeout(5_000) { calls.receive() })
        assertEquals(2, withTimeout(5_000) { calls.receive() })
        assertNull(withTimeoutOrNull(200) { calls.receive() }, "registered: no more attempts")
    }

    @Test
    fun theSimulatedTokenIsMadeOnceAndKeptForTheInstall() = runTest {
        val store = InMemoryKeyValueStore()
        val first = SimulatedPushTokens(store, PushPlatform.IOS).tokens().first()
        val again = SimulatedPushTokens(store, PushPlatform.IOS).tokens().first()
        assertEquals(first, again)
        assertTrue(first!!.matches(Regex("sim-[0-9a-f]{32}")))
    }
}
