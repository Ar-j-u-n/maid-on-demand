package com.maidondemand.app.feature.bookings

import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.Flow
import com.maidondemand.core.live.concerns
import com.maidondemand.core.live.LiveChange
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.data.BookingRepository
import com.maidondemand.core.data.ConnectivityMonitor
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BookingLists(val upcoming: List<Booking>, val past: List<Booking>)

/** Splits bookings at [now]: live visits that haven't ended are upcoming (soonest first); the rest are past (latest first). */
fun splitBookings(all: List<Booking>, now: Instant): BookingLists {
    val (upcoming, past) = all.partition { it.isUpcoming(now) }
    return BookingLists(upcoming.sortedBy { it.startAt }, past.sortedByDescending { it.startAt })
}

/** My Bookings. Reloads when any booking of the customer changes on the server ([changes]). */
class BookingsViewModel(
    private val bookings: BookingRepository,
    connectivity: ConnectivityMonitor,
    private val clock: AppClock,
    changes: Flow<LiveChange> = emptyFlow(),
) : ViewModel() {
    private val _state = MutableStateFlow<Load<BookingLists>>(Load.Loading)
    val state: StateFlow<Load<BookingLists>> = _state.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    /** True while a reload the customer asked for by pulling is in flight. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            connectivity.isOnline.drop(1).filter { it }.collect { if (_state.value is Load.Failed) load() }
        }
        viewModelScope.launch {
            changes.filter { it.concerns(null) }.collect { if (_state.value !is Load.Loading) load() }
        }
    }

    /** Loads the lists again. A list already shown stays up meanwhile, with no spinner. */
    fun load() = fetch(pulled = false)

    /** The customer pulled the list down: load it again and show the spinner until it is back. */
    fun pull() = fetch(pulled = true)

    private fun fetch(pulled: Boolean) {
        if (pulled) _refreshing.value = true
        if (job?.isActive == true) return
        if (_state.value !is Load.Ready) _state.value = Load.Loading
        job = viewModelScope.launch {
            _state.value = try {
                Load.Ready(splitBookings(bookings.bookings(), clock.now()))
            } catch (e: ApiError) {
                if (_state.value is Load.Ready) _state.value else Load.Failed(e)
            } finally {
                _refreshing.value = false
            }
        }
    }
}

data class BookingDetailUiState(
    val booking: Load<Booking>,
    val now: Instant,
    val cancelling: Boolean = false,
    val cancelError: String? = null,
    val justCancelled: Boolean = false,
    /** What cancelling now would refund, asked for when the cancel sheet opens; null until then. */
    /** What cancelling now would refund, in paise. */
    val refundPreview: Load<Long>? = null,
    /** True while a reload the customer asked for by pulling the page down is in flight. */
    val refreshing: Boolean = false,
)

/**
 * One booking, and cancelling it. A cancel uses one idempotency key from the tap until a definite answer;
 * the key is saved, so if the app dies mid-cancel the same cancel is resent (safely) on return. Reloads when the
 * server says this booking changed ([changes]): accepted, handed on, started.
 */
class BookingDetailViewModel(
    private val bookingId: String,
    private val bookings: BookingRepository,
    private val ids: IdGenerator,
    private val clock: AppClock,
    private val saved: SavedStateHandle,
    changes: Flow<LiveChange> = emptyFlow(),
) : ViewModel() {
    // Starts loading, not from the list's copy: the page shows its loading shape, then the booking as it is
    // now, so nothing on it changes under the customer's eyes. The saved copy is only for when loading fails.
    private val _state = MutableStateFlow(BookingDetailUiState(booking = Load.Loading, now = clock.now()))
    val state: StateFlow<BookingDetailUiState> = _state.asStateFlow()

    init {
        if (saved.contains(KEY_CANCEL)) cancel() else load()
        viewModelScope.launch {
            changes.filter { it.concerns(bookingId) }.collect { if (!_state.value.cancelling) load() }
        }
    }

    fun load() {
        viewModelScope.launch { fetch() }
    }

    /** The customer pulled the page down: load it again and show the spinner until it is back. */
    fun pull() {
        if (_state.value.cancelling) return // the cancel's own answer is on its way
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try { fetch() } finally { _state.update { it.copy(refreshing = false) } }
        }
    }

    private suspend fun fetch() {
        run {
            val result = try {
                Load.Ready(bookings.booking(bookingId))
            } catch (e: ApiError) {
                when {
                    _state.value.booking is Load.Ready -> _state.value.booking
                    // Offline: the last copy we have beats an error page.
                    e is ApiError.Offline -> bookings.cached(bookingId)?.let { Load.Ready(it) } ?: Load.Failed(e)
                    else -> Load.Failed(e)
                }
            }
            _state.update { it.copy(booking = result, now = clock.now()) }
        }
    }

    /**
     * Cancels. [refundTo] BALANCE puts a card or UPI refund in Money at once. The choice is saved with the key: a
     * cancel resent after process death is the same request.
     */
    fun cancel(refundTo: RefundTo = RefundTo.ORIGINAL) {
        if (_state.value.cancelling) return
        val pending = saved.get<String>(KEY_CANCEL)
        val key = pending ?: ids.idempotencyKey().also { saved[KEY_CANCEL] = it }
        val destination = if (pending != null) {
            saved.get<String>(KEY_REFUND_TO)?.let { name -> RefundTo.entries.firstOrNull { it.name == name } } ?: RefundTo.ORIGINAL
        } else {
            refundTo.also { saved[KEY_REFUND_TO] = it.name }
        }
        _state.update { it.copy(cancelling = true, cancelError = null) }
        viewModelScope.launch {
            try {
                val cancelled = bookings.cancel(bookingId, key, destination)
                saved.remove<String>(KEY_CANCEL)
                _state.update { it.copy(booking = Load.Ready(cancelled), cancelling = false, justCancelled = true, now = clock.now()) }
            } catch (e: ApiError.NotCancellable) {
                // Definite answer (already cancelled, or the visit started): show why and refresh.
                saved.remove<String>(KEY_CANCEL)
                _state.update { it.copy(cancelling = false, cancelError = e.userMessage()) }
                load()
            } catch (e: ApiError) {
                // Unknown outcome: keep the key, so "Try again" can't cancel twice or report a false error.
                _state.update { it.copy(cancelling = false, cancelError = e.userMessage()) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(cancelError = null) }

    /** Asks the backend what a cancel would refund right now, for the confirm sheet. */
    fun previewRefund() {
        _state.update { it.copy(refundPreview = Load.Loading) }
        viewModelScope.launch {
            val result = try {
                Load.Ready(bookings.refundPreview(bookingId))
            } catch (e: ApiError) {
                Load.Failed(e)
            }
            _state.update { it.copy(refundPreview = result, now = clock.now()) }
        }
    }

    private companion object {
        const val KEY_CANCEL = "cancel_key"
        const val KEY_REFUND_TO = "cancel_refund_to"
    }
}
