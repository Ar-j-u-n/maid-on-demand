package com.maidondemand.app.feature.tracking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.changes.BookingChangesApi
import com.maidondemand.core.changes.LiveVisit
import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.changes.VisitTracking
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.live.concerns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/**
 * Reloads [fetch] every `refreshSeconds` while the page is on screen ([setVisible]) and the professional is on
 * the way ([wantsPolling]); stops the moment either stops being true. A moving point sends no live event (each
 * event is also a push), so this is how the map and the Home bar follow it.
 */
private class Poller(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val every: () -> Int,
    private val wantsPolling: () -> Boolean,
    private val fetch: suspend () -> Unit,
) {
    private var visible = false
    private var job: Job? = null

    fun setVisible(shown: Boolean) {
        visible = shown
        check()
    }

    /** Call after each answer: the step may have moved on (arrived) or begun (on the way). */
    fun check() {
        val should = visible && wantsPolling()
        if (should && job?.isActive != true) {
            job = scope.launch {
                while (true) {
                    delay(every().coerceAtLeast(MIN_SECONDS).seconds)
                    fetch()
                }
            }
        } else if (!should) {
            job?.cancel()
            job = null
        }
    }

    private companion object {
        const val MIN_SECONDS = 5
    }
}

/**
 * The visit in motion for Home's live bar: who is coming, on the way, at the door or working. Null hides the
 * bar, and so does any failure (offline, the demo mode with no tracking, an older server): the bar is extra,
 * never an error. Reloads on open and resume ([load]), on a pull, and on any booking event; polls while the
 * professional is on the way and Home is on screen.
 */
class LiveVisitViewModel(
    private val api: BookingChangesApi,
    live: Flow<LiveChange> = emptyFlow(),
) : ViewModel() {
    private val _visit = MutableStateFlow<LiveVisit?>(null)
    val visit: StateFlow<LiveVisit?> = _visit.asStateFlow()

    private val poller = Poller(
        viewModelScope,
        every = { _visit.value?.refreshSeconds ?: DEFAULT_REFRESH },
        wantsPolling = { _visit.value?.step == TrackingStep.ON_THE_WAY },
        fetch = ::fetch,
    )

    init {
        load()
        viewModelScope.launch { live.filter { it.concerns(null) }.collect { fetch() } }
    }

    fun load() {
        viewModelScope.launch { fetch() }
    }

    /** Home is on screen (resumed) or not: polling runs only while it is. */
    fun setVisible(shown: Boolean) = poller.setVisible(shown)

    private suspend fun fetch() {
        _visit.value = try {
            api.liveVisit()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        poller.check()
    }
}

/**
 * Following one booking's visit on its page: the journey's steps and times, the server's words, and while the
 * professional is on the way with a fresh point, where they are. Shown only while there is something to follow
 * ([VisitTracking.followable]); a failure keeps what was shown, or shows nothing.
 */
class VisitTrackingViewModel(
    private val bookingId: String,
    private val api: BookingChangesApi,
    live: Flow<LiveChange> = emptyFlow(),
) : ViewModel() {
    private val _tracking = MutableStateFlow<VisitTracking?>(null)
    val tracking: StateFlow<VisitTracking?> = _tracking.asStateFlow()

    private val poller = Poller(
        viewModelScope,
        every = { _tracking.value?.refreshSeconds ?: DEFAULT_REFRESH },
        wantsPolling = { _tracking.value?.step == TrackingStep.ON_THE_WAY },
        fetch = ::fetch,
    )

    init {
        load()
        viewModelScope.launch { live.filter { it.concerns(bookingId) }.collect { fetch() } }
    }

    fun load() {
        viewModelScope.launch { fetch() }
    }

    /** The booking's page is on screen or not: the map refreshes only while it is. */
    fun setVisible(shown: Boolean) = poller.setVisible(shown)

    private suspend fun fetch() {
        try {
            _tracking.value = api.tracking(bookingId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep what was shown; with nothing shown yet, the section stays hidden.
        }
        poller.check()
    }
}

/** Steps worth following on the booking's page: someone is assigned and the visit isn't over. */
val VisitTracking.followable: Boolean
    get() = step in setOf(TrackingStep.ASSIGNED, TrackingStep.ON_THE_WAY, TrackingStep.ARRIVED, TrackingStep.IN_PROGRESS)

/** The professional's point is live and worth a map: on the way, fresh, and the home is on the map. */
val VisitTracking.showsMap: Boolean
    get() = step == TrackingStep.ON_THE_WAY && live && location != null && home != null

/** The step happening now, as an index into [VisitTracking.steps], for the journey tracker. */
val VisitTracking.currentIndex: Int
    get() = when {
        step == TrackingStep.DONE -> steps.lastIndex
        else -> steps.indexOfFirst { it.current }.takeIf { it >= 0 } ?: (steps.count { it.done } - 1).coerceAtLeast(0)
    }

private const val DEFAULT_REFRESH = 10
