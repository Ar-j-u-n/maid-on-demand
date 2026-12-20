package com.maidondemand.core.simulation

import com.maidondemand.core.release.UpdateKind
import com.maidondemand.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How often an injected failure happens: never, on the next matching call only, or on every call. */
@Serializable
enum class FailureMode(val label: String) { OFF("Off"), ONCE("Next call"), ALWAYS("Every call") }

@Serializable
enum class Latency(val label: String, val minMillis: Long, val maxMillis: Long) {
    NONE("None", 0, 0),
    NORMAL("Normal 4G (0.3–0.9 s)", 300, 900),
    SLOW("Slow (2–5 s)", 2_000, 5_000),
}

/**
 * [worksWithServer]: false for failures only the built-in fake backend can stage (the maid-booking server
 * has no "bank still deciding" state).
 */
@Serializable
enum class Failure(val label: String, val detail: String, val worksWithServer: Boolean = true) {
    SERVER_ERROR("Server error 500", "Any request fails with HTTP 500."),
    TIMEOUT("Timeout", "The server does the work but the response never arrives."),
    SLOT_CONFLICT("Slot conflict", "Another customer books the slot just before you."),
    PAYMENT_DECLINED("Payment declined", "The bank declines the payment."),
    PAYMENT_PENDING("Payment outcome unknown", "The bank doesn't answer for ~8 s; the payment then succeeds.", worksWithServer = false),
}

/**
 * Where a debug build's customer app gets its answers: the built-in backend in the app itself (no server needed), or
 * the maid-booking server at [SimulationSettings.serverUrl]. A release build always uses the server.
 */
@Serializable
enum class BackendChoice { BUILT_IN, SERVER }

@Serializable
data class SimulationSettings(
    val latency: Latency = Latency.NORMAL,
    val offline: Boolean = false,
    val failures: Map<Failure, FailureMode> = emptyMap(),
    /** Base URL of the maid-booking server; null means the platform default (see AppGraph). */
    val serverUrl: String? = null,
    /** The developer menu's backend; null means the build's default (Gradle property `maid.backend`). */
    val backend: BackendChoice? = null,
    /** A pretend newer release (SOFT or HARD) over the backend's answer, to see the update prompts; null: none. */
    val updatePrompt: UpdateKind? = null,
) {
    fun mode(failure: Failure): FailureMode = failures[failure] ?: FailureMode.OFF
    val isQuiet: Boolean get() = !offline && failures.values.all { it == FailureMode.OFF } && updatePrompt == null
}

/**
 * The developer menu's backing state. The fake network and fake server ask it, call by call, whether
 * to fail. "Once" failures are consumed by the first call they hit. Settings persist across restarts.
 */
class SimulationController(private val store: KeyValueStore? = null, initial: SimulationSettings? = null) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _settings = MutableStateFlow(initial ?: load() ?: SimulationSettings())
    val settings: StateFlow<SimulationSettings> = _settings.asStateFlow()

    fun setLatency(latency: Latency) = change { it.copy(latency = latency) }
    fun setOffline(offline: Boolean) = change { it.copy(offline = offline) }
    fun setFailure(failure: Failure, mode: FailureMode) = change { it.copy(failures = it.failures + (failure to mode)) }
    fun setServerUrl(url: String?) = change { it.copy(serverUrl = url?.trim()?.trimEnd('/')?.ifEmpty { null }) }

    fun setBackend(backend: BackendChoice) = change { it.copy(backend = backend) }

    /** NONE (or null) stops pretending. */
    fun setUpdatePrompt(kind: UpdateKind?) = change { it.copy(updatePrompt = kind?.takeIf { k -> k != UpdateKind.NONE }) }

    /** Switches every simulation off. The backend choice is not a simulation: it stays. */
    fun reset() = change { SimulationSettings(serverUrl = it.serverUrl, backend = it.backend) }

    /** True if [failure] should happen on this call; a ONCE failure switches itself off. */
    fun shouldFail(failure: Failure): Boolean {
        var fire = false
        change { current ->
            fire = false // update() may rerun this lambda under contention; decide afresh each time
            when (current.mode(failure)) {
                FailureMode.OFF -> current
                FailureMode.ALWAYS -> current.also { fire = true }
                FailureMode.ONCE -> current.copy(failures = current.failures + (failure to FailureMode.OFF)).also { fire = true }
            }
        }
        return fire
    }

    private fun change(transform: (SimulationSettings) -> SimulationSettings) {
        _settings.update(transform)
        store?.putString(KEY, json.encodeToString(SimulationSettings.serializer(), _settings.value))
    }

    private fun load(): SimulationSettings? = store?.getString(KEY)?.let {
        runCatching { json.decodeFromString(SimulationSettings.serializer(), it) }.getOrNull()
    }

    private companion object {
        const val KEY = "simulation_settings"
    }
}
