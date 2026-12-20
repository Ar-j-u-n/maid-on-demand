package com.maidondemand.app.feature.help

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.support.BookingSupport
import com.maidondemand.core.support.HelpTopic
import com.maidondemand.core.support.MySupport
import com.maidondemand.core.support.ReportDraft
import com.maidondemand.core.support.ReportableVisit
import com.maidondemand.core.support.SupportApi
import com.maidondemand.core.support.SupportCase
import com.maidondemand.core.support.SupportKind
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import com.maidondemand.core.util.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Help: the questions for everyone; the customer's visits to report, their reports and their refunds. */
data class HelpUiState(
    val topics: Load<List<HelpTopic>> = Load.Loading,
    val mine: Load<MySupport> = Load.Loading,
    /** True while a reload the customer asked for by pulling the page down is in flight. */
    val refreshing: Boolean = false,
)

/** The Help page. Each half loads on its own, so the questions show even if the customer's own part fails. */
class HelpViewModel(private val support: SupportApi) : ViewModel() {
    private val _state = MutableStateFlow(HelpUiState())
    val state: StateFlow<HelpUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch { fetch() }
    }

    /** The customer pulled the page down: load it again and show the spinner until it is back. */
    fun pull() {
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try { fetch() } finally { _state.update { it.copy(refreshing = false) } }
        }
    }

    /** Both halves at once; each keeps what it showed if its own load fails. */
    private suspend fun fetch() = coroutineScope {
        launch {
            val topics = try {
                Load.Ready(support.help())
            } catch (e: ApiError) {
                _state.value.topics.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(topics = topics) }
        }
        launch {
            val mine = try {
                Load.Ready(support.mine())
            } catch (e: ApiError) {
                _state.value.mine.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(mine = mine) }
        }
    }
}

/**
 * Reporting a problem with one booking's visit, and its reports. [draft] is the open report sheet ([visit] the visit
 * it is about); [fieldErrors] are shown under the sheet's fields; [sent] is the report just sent, for the notice.
 */
data class BookingHelpUiState(
    val support: Load<BookingSupport> = Load.Loading,
    val choosing: Boolean = false,
    val visit: ReportableVisit? = null,
    val draft: ReportDraft? = null,
    val claim: String = "",
    val sending: Boolean = false,
    val error: String? = null,
    val fieldErrors: Map<String, String> = emptyMap(),
    val sent: SupportCase? = null,
) {
    val canReport: Boolean get() = support.valueOrNull?.visits?.isNotEmpty() == true
}

/**
 * A booking's reports and reporting a new one. Like a payment, a report keeps one idempotency key from the tap until a
 * definite answer, so sending again after a lost answer gives the same report back instead of a second one. The key is
 * saved, so a report interrupted by process death is never sent twice either.
 */
class BookingHelpViewModel(
    private val bookingId: String,
    private val support: SupportApi,
    private val ids: IdGenerator,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(BookingHelpUiState())
    val state: StateFlow<BookingHelpUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            val found = try {
                Load.Ready(support.forBooking(bookingId))
            } catch (e: ApiError) {
                _state.value.support.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(support = found) }
        }
    }

    /** "Report a problem": what went wrong, for each visit that can be reported now. */
    fun choose() = _state.update { if (it.canReport) it.copy(choosing = true, sent = null) else it }

    fun closeChooser() = _state.update { it.copy(choosing = false) }

    /** Opens the report sheet for [kind] about [visit]. */
    fun start(visit: ReportableVisit, kind: SupportKind) {
        if (kind !in visit.options) return
        _state.update {
            it.copy(choosing = false, visit = visit, draft = ReportDraft(kind, visit.occurrenceId), claim = "",
                error = null, fieldErrors = emptyMap())
        }
    }

    fun describe(text: String) = edit { it.copy(description = text.take(MAX_DESCRIPTION)) }

    fun claim(text: String) = _state.update {
        it.copy(claim = text.filter(Char::isDigit).take(6), fieldErrors = it.fieldErrors - "claimAmount", error = null)
    }

    fun refundTo(to: RefundTo) = edit { it.copy(refundTo = to) }

    private fun edit(change: (ReportDraft) -> ReportDraft) = _state.update { s ->
        val draft = s.draft ?: return@update s
        s.copy(draft = change(draft), fieldErrors = emptyMap(), error = null)
    }

    /** Closes the sheet, unless a report is on its way. */
    fun close() = _state.update { if (it.sending) it else it.copy(draft = null, visit = null, error = null, fieldErrors = emptyMap()) }

    /**
     * Sends the report: checked here first (what happened, a damage claim within the cover), then by the server.
     * Double-tap safe.
     */
    fun send(descriptionTooShort: String, claimInvalid: String) {
        val s = _state.value
        val draft = s.draft ?: return
        if (s.sending) return
        val cover = s.support.valueOrNull?.policy?.damageCoverPaise?.div(100)?.toInt() ?: Int.MAX_VALUE
        val problems = buildMap {
            if (draft.kind.needsDescription && draft.description.trim().length < MIN_DESCRIPTION) {
                put("description", descriptionTooShort)
            }
            if (draft.kind == SupportKind.DAMAGE) {
                val rupees = s.claim.toIntOrNull()
                if (rupees == null || rupees < 1 || rupees > cover) put("claimAmount", claimInvalid)
            }
        }
        if (problems.isNotEmpty()) {
            _state.update { it.copy(fieldErrors = problems) }
            return
        }
        val ready = draft.copy(claimRupees = if (draft.kind == SupportKind.DAMAGE) s.claim.toInt() else null)
        // The same report as an attempt whose answer never came: reuse its key, so it can't be filed twice.
        val tag = "${ready.kind.name}#${ready.occurrenceId}"
        val key = saved.get<String>(KEY_PENDING)?.takeIf { it.substringAfter('#') == tag }?.substringBefore('#')
            ?: ids.idempotencyKey()
        saved[KEY_PENDING] = "$key#$tag"
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            try {
                val case = support.report(bookingId, ready, key)
                saved.remove<String>(KEY_PENDING)
                _state.update { it.copy(sending = false, draft = null, visit = null, sent = case) }
                load()
            } catch (e: ApiError) {
                // A refusal is final: the next report gets a new key. No answer keeps it, so sending again is safe.
                val definite = e is ApiError.Invalid || e is ApiError.NotFound || e is ApiError.IdempotencyMismatch
                if (definite) saved.remove<String>(KEY_PENDING)
                val field = (e as? ApiError.Invalid)?.field?.takeIf { it == "description" || it == "claimAmount" }
                _state.update {
                    it.copy(
                        sending = false,
                        error = if (field == null) e.userMessage() else null,
                        fieldErrors = if (field == null) emptyMap() else mapOf(field to e.userMessage()),
                    )
                }
            }
        }
    }

    fun dismissSent() = _state.update { it.copy(sent = null) }

    private companion object {
        const val KEY_PENDING = "report_pending" // "<key>#<kind>#<occurrence>"
        const val MIN_DESCRIPTION = 10
        const val MAX_DESCRIPTION = 1000
    }
}
