package com.maidondemand.core.push

import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.identifyDevice
import com.maidondemand.core.http.defaultHttpEngine
import com.maidondemand.core.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Which push service a device's token is for. */
enum class PushPlatform { ANDROID, IOS }

/**
 * Where this device's push token comes from: Firebase Cloud Messaging on Android, APNs on iOS. [tokens] gives the
 * current token and each new one (the services rotate them), or null while push isn't available (not set up, or
 * notifications refused).
 */
interface PushTokenSource {
    val platform: PushPlatform
    fun tokens(): Flow<String?>
}

/**
 * Until FCM and APNs are set up: a made-up token, kept for the install, so the server's whole push path can be seen
 * working (the server's simulated sender writes each push to its log). A real source replaces this one; nothing else
 * changes.
 */
class SimulatedPushTokens(private val store: KeyValueStore, override val platform: PushPlatform) : PushTokenSource {
    override fun tokens(): Flow<String?> = flowOf(store.getString(KEY) ?: newToken().also { store.putString(KEY, it) })

    private fun newToken(): String = "sim-" + (1..32).map { "0123456789abcdef"[Random.nextInt(16)] }.joinToString("")

    private companion object {
        const val KEY = "simulatedToken"
    }
}

/**
 * Tells the maid-booking server where to push (`POST /api/v1/me/devices`): each time someone signs in, and each time
 * the push token changes. The server stops pushing when that session ends (sign-out, the account suspended or
 * deleted), so signing out needs nothing from here.
 *
 * @param bearer the signed-in session's token, or null while signed out
 */
class ServerPushRegistration(
    private val baseUrl: () -> String,
    private val bearer: Flow<String?>,
    private val source: PushTokenSource,
    engine: HttpClientEngine = defaultHttpEngine(),
    private val backoff: List<Duration> = listOf(2.seconds, 10.seconds, 30.seconds, 60.seconds),
    /** Told why a registration failed (for a log); it is tried again either way. */
    private val onError: (Throwable) -> Unit = {},
    /** What every request says about the app and the phone ([DeviceContext]); null: nothing (tests). */
    device: DeviceContext? = null,
) {
    private val json = Json
    private val client = HttpClient(engine) {
        identifyDevice(device)
        install(HttpTimeout) {
            requestTimeoutMillis = 10_000
            connectTimeoutMillis = 5_000
        }
    }

    /** Keeps the registration up to date for as long as [scope] lives. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        combine(bearer.distinctUntilChanged(), source.tokens().distinctUntilChanged()) { session, token ->
            if (session != null && token != null) session to token else null
        }.distinctUntilChanged().collectLatest { pair ->
            if (pair == null) return@collectLatest
            var attempt = 0
            while (!register(pair.first, pair.second)) {
                delay(backoff[minOf(attempt, backoff.lastIndex)])
                attempt++
            }
        }
    }

    /** One attempt; true when the server took it. */
    suspend fun register(session: String, token: String): Boolean = try {
        val body = json.encodeToString(DeviceDto.serializer(), DeviceDto(token, source.platform.name))
        client.post(baseUrl().trimEnd('/') + "/api/v1/me/devices") {
            header(HttpHeaders.Authorization, "Bearer $session")
            setBody(TextContent(body, ContentType.Application.Json))
        }.status.isSuccess()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onError(e)
        false
    }

    @Serializable
    private class DeviceDto(val token: String, val platform: String)
}
