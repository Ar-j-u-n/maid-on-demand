package com.maidondemand.core.release

import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.time.AppClock
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps an app up to date: asks [api] at start and when the app comes back on screen (at most every [every]), and
 * says which prompt to show ([State.prompt]): none, the "Update available" sheet (SOFT) or the page that blocks the
 * app (HARD). A failed check never holds the app up: it changes nothing. "Later" on a SOFT prompt is remembered for
 * that release ([store]), so it comes back only when a newer one is out, or when the person checks by hand.
 *
 * @param simulated the developer menu's pretend release (debug builds); null: the backend's answer
 */
class UpdateChecker(
    private val api: ReleaseApi,
    private val updater: AppUpdater,
    private val store: KeyValueStore,
    private val clock: AppClock,
    private val simulated: () -> UpdateKind? = { null },
    private val every: Duration = 4.hours,
) {
    data class State(
        /** The last answer; null before the first one. */
        val release: AppRelease? = null,
        /** What to show now. */
        val prompt: UpdateKind = UpdateKind.NONE,
        /** How the last "Check for updates" went, for the Profile row. */
        val byHand: ByHand = ByHand.IDLE,
        /** [release] is the developer menu's pretend one: back may leave even a HARD prompt ([endPretend]). */
        val pretend: Boolean = false,
    ) {
        /** A hard update is on screen: nothing behind it may be used, by touch or by screen reader. */
        val blocking: Boolean get() = release != null && prompt == UpdateKind.HARD
    }

    /** "Check for updates" on the Profile row. */
    enum class ByHand {
        /** Not asked, or the answer is on screen as a prompt. */
        IDLE,
        CHECKING,
        /** "You're on the latest version." */
        UP_TO_DATE,
        /** "Couldn't check for updates." */
        FAILED,
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** This build, as the platform reports it. */
    val installed: InstalledApp get() = updater.installed

    private val lock = Mutex()
    private var lastAsked: Instant? = null

    /** At start and back on screen: asks unless it did within [every]. Failures are ignored. */
    suspend fun checkIfDue() {
        val last = lastAsked
        if (last != null && clock.now() - last < every) return
        try {
            check(byHand = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline or the server is away: carry on as before; the next check asks again.
        }
    }

    /**
     * The Profile's "Check for updates": asks now and shows a SOFT prompt even after "Later". How it went is in
     * [State.byHand]; null if it failed.
     */
    suspend fun checkNow(): AppRelease? {
        _state.update { it.copy(byHand = ByHand.CHECKING) }
        return try {
            check(byHand = true).also { answer ->
                val outcome = if (answer.update == UpdateKind.NONE) ByHand.UP_TO_DATE else ByHand.IDLE
                _state.update { it.copy(byHand = outcome) }
            }
        } catch (e: CancellationException) {
            _state.update { it.copy(byHand = ByHand.IDLE) }
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(byHand = ByHand.FAILED) }
            null
        }
    }

    /** "Later" on the SOFT prompt: hidden until a newer release than this one. A HARD prompt can't be put off. */
    fun later() {
        val release = _state.value.release ?: return
        if (_state.value.prompt != UpdateKind.SOFT) return
        store.putString(KEY_LATER, release.latestBuild.toString())
        _state.update { it.copy(prompt = UpdateKind.NONE) }
    }

    /** The developer menu's pretend prompt is put away (its setting is cleared by the caller). */
    fun endPretend() {
        _state.update { if (it.pretend) State(byHand = it.byHand) else it }
    }

    /** "Update": to the store (or, later, Google Play's in-app update; see [AppUpdater]). */
    fun update() {
        _state.value.release?.let(updater::startUpdate)
    }

    private suspend fun check(byHand: Boolean): AppRelease = lock.withLock {
        val pretend = simulated()?.takeIf { it != UpdateKind.NONE }
        val answer = simulatedRelease(askOrPretend(pretend), installed, pretend)
        lastAsked = clock.now()
        val putOff = store.getString(KEY_LATER)?.toIntOrNull()
        val prompt = when (answer.update) {
            UpdateKind.SOFT -> if (!byHand && putOff != null && putOff >= answer.latestBuild) UpdateKind.NONE else UpdateKind.SOFT
            else -> answer.update
        }
        if (byHand && prompt == UpdateKind.SOFT) store.remove(KEY_LATER)
        _state.update { it.copy(release = answer, prompt = prompt, pretend = pretend != null) }
        answer
    }

    /** The backend's answer; with a pretend update on, a backend that can't be reached doesn't spoil it. */
    private suspend fun askOrPretend(pretend: UpdateKind?): AppRelease = try {
        api.release(installed)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (pretend == null) throw e
        AppRelease(latestVersion = installed.version, latestBuild = installed.build, minimumBuild = 1)
    }

    private companion object {
        const val KEY_LATER = "laterBuild"
    }
}
