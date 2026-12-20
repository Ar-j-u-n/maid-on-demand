package com.maidondemand.app.feature.bookings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.BookingChangesApi
import com.maidondemand.core.changes.ChangeTimes
import com.maidondemand.core.changes.RecoveryChoice
import com.maidondemand.core.changes.RescheduleQuote
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.live.concerns
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import com.maidondemand.core.util.IdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The bottom sheet that is open: moving the visit, more time for it, or a new time after we couldn't serve it. */
enum class ChangeSheet { MOVE, MORE_TIME, NEW_TIME }

/** What just happened, for the screen to say in its own words. */
enum class ChangeDone { MOVED, MORE_TIME_ASKED, REFUNDED, CREDITED, REBOOKED }

data class BookingChangesUiState(
    val changes: Load<BookingChanges> = Load.Loading,
    val sheet: ChangeSheet? = null,
    /** The times on offer in the open sheet (moving, or a new time). */
    val times: Load<ChangeTimes>? = null,
    val picked: String? = null,
    /** What moving to [picked] costs; asked for each time a time is picked. */
    val quote: Load<RescheduleQuote>? = null,
    val minutes: Int? = null,
    val method: PaymentMethod = PaymentMethod.UPI,
    val busy: Boolean = false,
    /**
     * A request that moves money got no answer: it may have gone through. Only "Try again" with the same key is
     * offered, so it can't happen twice; the choices are locked until a definite answer.
     */
    val inDoubt: Boolean = false,
    val error: String? = null,
    val done: ChangeDone? = null,
    /** Goes up each time the booking itself changed (moved, or a choice made): the detail screen reloads it. */
    val revision: Int = 0,
) {
    val ready: BookingChanges? get() = changes.valueOrNull
}

/**
 * A booking's changes for the customer: moving a visit, asking for more time, and choosing what happens after a visit
 * we couldn't serve. Writes that move money carry an idempotency key from the tap until a definite answer; the key
 * and the request it belongs to are saved, so after process death the same request is resent, never a second one.
 * Reloads when the server says this booking changed ([live]), e.g. the professional is on the way.
 */
class BookingChangesViewModel(
    private val bookingId: String,
    private val api: BookingChangesApi,
    private val ids: IdGenerator,
    private val saved: SavedStateHandle,
    live: Flow<LiveChange> = emptyFlow(),
) : ViewModel() {
    private val _state = MutableStateFlow(BookingChangesUiState())
    val state: StateFlow<BookingChangesUiState> = _state.asStateFlow()

    init {
        load()
        // The app died while a payment for a change was in doubt: resend exactly that request.
        pendingRequest()?.let { pending ->
            _state.update {
                it.copy(sheet = pending.sheet, picked = pending.start, minutes = pending.minutes,
                    method = pending.method ?: it.method, inDoubt = true)
            }
            send(pending)
        }
        viewModelScope.launch {
            live.filter { it.concerns(bookingId) }.collect { if (!_state.value.busy) load() }
        }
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

    // ---- Moving the visit ------------------------------------------------------------------------------------------

    fun openMove() {
        val move = _state.value.ready?.reschedule?.takeIf { it.allowed } ?: return
        open(ChangeSheet.MOVE)
        loadTimes { api.rescheduleTimes(bookingId, move.visitId) }
    }

    fun pickTime(start: String) {
        val s = _state.value
        if (s.inDoubt || s.busy) return
        _state.update { it.copy(picked = start, error = null, quote = if (s.sheet == ChangeSheet.MOVE) Load.Loading else null) }
        if (s.sheet != ChangeSheet.MOVE) return
        val visitId = s.ready?.reschedule?.visitId ?: return
        viewModelScope.launch {
            val quote = try {
                Load.Ready(api.rescheduleQuote(bookingId, visitId, start))
            } catch (e: ApiError) {
                Load.Failed(e)
            }
            // Only the quote for the time still picked counts.
            _state.update { if (it.picked == start) it.copy(quote = quote) else it }
        }
    }

    // ---- More time -------------------------------------------------------------------------------------------------

    fun openMoreTime() {
        val offer = _state.value.ready?.extension?.takeIf { it.allowed && it.options.isNotEmpty() } ?: return
        open(ChangeSheet.MORE_TIME)
        _state.update { it.copy(minutes = it.minutes ?: offer.options.first().minutes) }
    }

    fun pickMinutes(minutes: Int) {
        if (_state.value.inDoubt || _state.value.busy) return
        _state.update { it.copy(minutes = minutes, error = null) }
    }

    fun chooseMethod(method: PaymentMethod) {
        if (_state.value.inDoubt || _state.value.busy) return
        _state.update { it.copy(method = method, error = null) }
    }

    // ---- After a visit we couldn't serve ---------------------------------------------------------------------------

    fun openNewTime() {
        if (_state.value.ready?.recovery?.open != true) return
        open(ChangeSheet.NEW_TIME)
        loadTimes { api.recoveryTimes(bookingId) }
    }

    /** A refund or Money. Choosing the same again is harmless on the server, so this needs no key. */
    fun choose(choice: RecoveryChoice) {
        if (choice == RecoveryChoice.NEW_TIME) return openNewTime()
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, done = null) }
        viewModelScope.launch {
            try {
                val changes = api.chooseRecovery(bookingId, choice)
                _state.update {
                    it.copy(changes = Load.Ready(changes), busy = false, revision = it.revision + 1,
                        done = if (choice == RecoveryChoice.REFUND) ChangeDone.REFUNDED else ChangeDone.CREDITED)
                }
            } catch (e: ApiError) {
                _state.update { it.copy(busy = false, error = e.userMessage()) }
                load()
            }
        }
    }

    // ---- The open sheet --------------------------------------------------------------------------------------------

    /** Sends what the open sheet holds. */
    fun confirm() {
        val s = _state.value
        if (s.busy) return
        val request = pendingRequest()?.takeIf { it.sheet == s.sheet } ?: when (s.sheet) {
            ChangeSheet.MOVE -> {
                val visitId = s.ready?.reschedule?.visitId ?: return
                val start = s.picked ?: return
                val quote = s.quote?.valueOrNull ?: return
                Pending(ChangeSheet.MOVE, visitId, ids.idempotencyKey(), start = start,
                    method = if (quote.payNeeded) s.method else null)
            }
            ChangeSheet.MORE_TIME -> {
                val visitId = s.ready?.extension?.visitId ?: return
                Pending(ChangeSheet.MORE_TIME, visitId, ids.idempotencyKey(), minutes = s.minutes ?: return, method = s.method)
            }
            ChangeSheet.NEW_TIME -> return newTime(s.picked ?: return)
            null -> return
        }
        remember(request)
        send(request)
    }

    fun closeSheet() {
        if (_state.value.busy) return
        _state.update { it.copy(sheet = null, times = null, picked = null, quote = null, error = null) }
    }

    fun dismissDone() = _state.update { it.copy(done = null, error = if (it.sheet == null) null else it.error) }

    private fun open(sheet: ChangeSheet) {
        if (_state.value.busy) return
        // An earlier request of this kind is still in doubt: show it, locked, so only the same request can be resent.
        val pending = pendingRequest()?.takeIf { it.sheet == sheet }
        _state.update {
            it.copy(sheet = sheet, times = null, picked = pending?.start, quote = null, minutes = pending?.minutes,
                method = pending?.method ?: it.method, inDoubt = pending != null, error = null, done = null)
        }
    }

    private fun loadTimes(fetch: suspend () -> ChangeTimes) {
        _state.update { it.copy(times = Load.Loading) }
        viewModelScope.launch {
            val times = try {
                Load.Ready(fetch())
            } catch (e: ApiError) {
                Load.Failed(e)
            }
            _state.update { it.copy(times = times) }
        }
    }

    private fun newTime(start: String) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val changes = api.chooseRecovery(bookingId, RecoveryChoice.NEW_TIME, start)
                _state.update {
                    it.copy(changes = Load.Ready(changes), busy = false, sheet = null, times = null, picked = null,
                        done = ChangeDone.REBOOKED, revision = it.revision + 1)
                }
            } catch (e: ApiError.SlotUnavailable) {
                _state.update { it.copy(busy = false, picked = null, error = e.userMessage()) }
                loadTimes { api.recoveryTimes(bookingId) }
            } catch (e: ApiError) {
                _state.update { it.copy(busy = false, error = e.userMessage()) }
            }
        }
    }

    private fun send(request: Pending) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                when (request.sheet) {
                    ChangeSheet.MOVE -> {
                        api.reschedule(bookingId, request.visitId, request.start!!, request.method, request.key)
                        forget()
                        _state.update {
                            it.copy(busy = false, inDoubt = false, sheet = null, times = null, picked = null, quote = null,
                                done = ChangeDone.MOVED, revision = it.revision + 1)
                        }
                        load()
                    }
                    else -> {
                        val changes = api.requestExtension(bookingId, request.visitId, request.minutes!!, request.method!!, request.key)
                        forget()
                        _state.update {
                            it.copy(changes = Load.Ready(changes), busy = false, inDoubt = false, sheet = null,
                                minutes = null, done = ChangeDone.MORE_TIME_ASKED)
                        }
                    }
                }
            } catch (e: ApiError) {
                if (e.isDefinite()) {
                    // Refused or declined: nothing happened, so the next try is a new request with a new key.
                    forget()
                    val taken = e is ApiError.SlotUnavailable
                    _state.update {
                        it.copy(busy = false, inDoubt = false, error = e.userMessage(),
                            picked = if (taken) null else it.picked, quote = if (taken) null else it.quote)
                    }
                    if (taken && request.sheet == ChangeSheet.MOVE) loadTimes { api.rescheduleTimes(bookingId, request.visitId) }
                    load()
                } else {
                    _state.update { it.copy(busy = false, inDoubt = true, error = e.userMessage()) }
                }
            }
        }
    }

    /** An answer that says for sure nothing was done (as opposed to a timeout or a server error). */
    private fun ApiError.isDefinite() = this is ApiError.Invalid || this is ApiError.PaymentDeclined ||
        this is ApiError.SlotUnavailable || this is ApiError.IdempotencyMismatch || this is ApiError.NotFound ||
        this is ApiError.Forbidden || this is ApiError.NotCancellable

    // ---- The request in flight, kept across process death ----------------------------------------------------------

    private data class Pending(
        val sheet: ChangeSheet,
        val visitId: String,
        val key: String,
        val start: String? = null,
        val minutes: Int? = null,
        val method: PaymentMethod? = null,
    )

    private fun pendingRequest(): Pending? {
        val key = saved.get<String>(KEY) ?: return null
        val sheet = saved.get<String>(KEY_SHEET)?.let { name -> ChangeSheet.entries.firstOrNull { it.name == name } } ?: return null
        return Pending(
            sheet = sheet,
            visitId = saved.get<String>(KEY_VISIT) ?: return null,
            key = key,
            start = saved.get<String>(KEY_START),
            minutes = saved.get<Int>(KEY_MINUTES),
            method = saved.get<String>(KEY_METHOD)?.let { name -> PaymentMethod.entries.firstOrNull { it.name == name } },
        )
    }

    private fun remember(request: Pending) {
        saved[KEY] = request.key
        saved[KEY_SHEET] = request.sheet.name
        saved[KEY_VISIT] = request.visitId
        saved[KEY_START] = request.start
        saved[KEY_MINUTES] = request.minutes
        saved[KEY_METHOD] = request.method?.name
    }

    private fun forget() {
        listOf(KEY, KEY_SHEET, KEY_VISIT, KEY_START, KEY_MINUTES, KEY_METHOD).forEach { saved.remove<Any>(it) }
    }

    private companion object {
        const val KEY = "change_key"
        const val KEY_SHEET = "change_sheet"
        const val KEY_VISIT = "change_visit"
        const val KEY_START = "change_start"
        const val KEY_MINUTES = "change_minutes"
        const val KEY_METHOD = "change_method"
    }
}
