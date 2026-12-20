package com.maidondemand.partner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.VisitChangesApi
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.live.concerns
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.ui.Load
import com.maidondemand.partner.location.Position
import com.maidondemand.partner.location.PositionFix
import com.maidondemand.partner.location.PositionSource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Whether the customer can follow the professional on a map: only while they're on their way. */
enum class LocationShare {
    /** Not on the way (or the page isn't on screen): nothing to say. */
    NONE,

    /** On the way, and the phone's position goes to the customer every few seconds. */
    SHARING,

    /** On the way, but location is refused or switched off: the customer sees the status only, without a map. */
    NOT_SHARED,
}

data class VisitChangesState(
    val changes: Load<BookingChanges> = Load.Loading,
    val busy: Boolean = false,
    val error: String? = null,
    val done: String? = null,
    /** Goes up after each change that also changed the job (more time accepted): the visit screen reloads it. */
    val revision: Int = 0,
    /** "I'm on my way" waits while the page says why it asks for location: the visit it was tapped for. */
    val explainLocationFor: String? = null,
    val location: LocationShare = LocationShare.NONE,
)

/**
 * The professional's side of a visit's changes: "On my way", "I've arrived", and answering a customer's request for
 * more time. Each is idempotent on the server, so a retry after a timeout is safe. Reloads when the server says this
 * booking changed ([changes]), e.g. the customer asked for more time.
 *
 * While the professional is on their way and the visit's page is on screen ([shown]), their position from
 * [positions] goes to the customer every [sendEvery]; it stops at "I've arrived", when the visit starts, when the
 * page goes, and when the server says the trip is over. Location is asked for at "I'm on my way", after the page
 * says why; refused, the visit goes on as before and the customer sees the status without a map.
 */
class VisitChangesViewModel(
    private val api: VisitChangesApi,
    private val bookingId: String,
    changes: Flow<LiveChange> = emptyFlow(),
    private val positions: PositionSource = PositionSource.Unavailable,
    private val sendEvery: Duration = SEND_EVERY,
) : ViewModel() {
    private val _state = MutableStateFlow(VisitChangesState())
    val state: StateFlow<VisitChangesState> = _state.asStateFlow()

    /** The visit whose page is on screen, while it can still be travelled to; null when the page isn't. */
    private var shownVisit: String? = null
    private var sharing: Job? = null

    /** The professional went on their way without sharing ("Not now", or the phone's prompt refused): don't ask again here. */
    private var declined = false

    /** Visits the server said aren't on the way any more: never resend for them, whatever an older load says. */
    private val tripsOver = mutableSetOf<String>()

    init {
        load()
        viewModelScope.launch { changes.filter { it.concerns(bookingId) }.collect { if (!_state.value.busy) load() } }
        viewModelScope.launch { _state.map { it.changes }.distinctUntilChanged().collect { followTrip() } }
    }

    fun load() {
        viewModelScope.launch {
            val result = try {
                Load.Ready(api.changes(bookingId))
            } catch (e: ApiError) {
                _state.value.changes.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(changes = result) }
        }
    }

    /**
     * "I'm on my way". The first time, when the phone could share location but hasn't been allowed to, the page
     * says why first ([explainLocationFor]); the answer comes back through [answerLocation].
     */
    fun onTheWay(visitId: String) {
        if (_state.value.busy) return
        if (positions.available && !positions.allowed() && !declined) {
            _state.update { it.copy(explainLocationFor = visitId) }
            return
        }
        setOff(visitId)
    }

    /**
     * The professional read why location is asked for, for [visitId]: [share] shows the phone's prompt. Either way,
     * they're off.
     */
    fun answerLocation(visitId: String, share: Boolean) {
        _state.update { it.copy(explainLocationFor = null) }
        viewModelScope.launch {
            if (!(share && positions.ask())) declined = true
            setOff(visitId)
        }
    }

    /** The explanation was swiped away: not on the way after all. */
    fun cancelLocationQuestion() = _state.update { it.copy(explainLocationFor = null) }

    /** The page shows [visitId] and it can still be travelled to; null when the page goes or the visit starts. */
    fun shown(visitId: String?) {
        shownVisit = visitId
        followTrip()
    }

    private fun setOff(visitId: String) = act("The customer knows you're on your way.") {
        // A point if one comes quickly: setting off shouldn't wait for the GPS.
        api.onTheWay(bookingId, visitId, withTimeoutOrNull(QUICK_FIX) { readingNow(ask = false) })
    }

    /**
     * "I've arrived", with where the phone is: the server checks it is near the address (and may refuse a simulated
     * location). Location is asked for here if it wasn't allowed yet; refused, the server decides without it.
     */
    fun arrived(visitId: String) = act("The customer knows you're here. Take the before photos next.") {
        api.arrived(bookingId, visitId, readingNow(ask = true))
    }

    /** One fresh point to send with a step, or null when location isn't available or allowed. */
    private suspend fun readingNow(ask: Boolean): LocationReading? {
        if (!positions.available) return null
        if (!positions.allowed() && !(ask && positions.ask())) return null
        return (positions.current() as? PositionFix.Found)?.position?.reading()
    }

    fun acceptExtension(extensionId: String) =
        act("The visit is longer now, and your payout includes it.", jobChanged = true) {
            api.acceptExtension(bookingId, extensionId)
        }

    fun declineExtension(extensionId: String) = act("The customer has been told and refunded (simulated).") {
        api.declineExtension(bookingId, extensionId)
    }

    fun dismissMessage() = _state.update { it.copy(error = null, done = null) }

    /** Starts or stops sending the position to match where the trip stands now. */
    private fun followTrip() {
        val visitId = shownVisit
        val onTheWay = visitId != null && visitId !in tripsOver &&
            _state.value.changes.valueOrNull?.progressOf(visitId)?.step == ProgressStep.ON_THE_WAY
        val share = onTheWay && positions.available && positions.allowed()
        if (share && sharing?.isActive != true) {
            sharing = viewModelScope.launch {
                shareUntilArrived(visitId!!)
                sharing = null
                followTrip()
            }
        } else if (!share) {
            sharing?.cancel()
            sharing = null
        }
        _state.update {
            it.copy(location = when {
                !onTheWay -> LocationShare.NONE
                share -> it.location.takeIf { now -> now != LocationShare.NONE } ?: LocationShare.SHARING
                else -> LocationShare.NOT_SHARED
            })
        }
    }

    /** One position every [sendEvery] until the server says the trip is over or location is taken away. */
    private suspend fun shareUntilArrived(visitId: String) {
        while (true) {
            when (val fix = positions.current()) {
                is PositionFix.Found -> if (!send(visitId, fix.position)) return
                PositionFix.Denied -> return // taken back in settings: followTrip says the customer sees no map
                PositionFix.Off -> _state.update { it.copy(location = LocationShare.NOT_SHARED) } // may come back on
                PositionFix.Failed -> Unit // no fix this time: try again at the next one
            }
            delay(sendEvery)
        }
    }

    /** False when there's no point sending again: the trip is over, or the visit isn't this professional's. */
    private suspend fun send(visitId: String, at: Position): Boolean = try {
        api.sendLocation(bookingId, visitId, at.lat, at.lng, at.accuracyMeters, at.mocked)
        _state.update { it.copy(location = LocationShare.SHARING) }
        true
    } catch (e: ApiError.Invalid) {
        if (e.field == "not_on_the_way") {
            // Arrived or started, perhaps on another phone: stop, and show what's true now.
            tripsOver += visitId
            load()
            false
        } else {
            true
        }
    } catch (e: ApiError.NotFound) {
        tripsOver += visitId
        false
    } catch (e: ApiError) {
        true // offline or a server hiccup: the next point may get through
    }

    private companion object {
        /** The server shows a point for 3 minutes; every 15 s keeps the customer's map moving without draining the battery. */
        val SEND_EVERY = 15.seconds

        /** How long "I'm on my way" waits for a point before going without one. */
        val QUICK_FIX = 3.seconds
    }

    private fun act(done: String, jobChanged: Boolean = false, work: suspend () -> BookingChanges) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, done = null) }
        viewModelScope.launch {
            try {
                val changes = work()
                _state.update {
                    it.copy(changes = Load.Ready(changes), busy = false, done = done,
                        revision = if (jobChanged) it.revision + 1 else it.revision)
                }
            } catch (e: ApiError) {
                // A refusal (too early, already answered) or an unknown outcome: say so and show what's true now.
                _state.update { it.copy(busy = false, error = e.partnerMessage()) }
                load()
            }
        }
    }
}
