package com.maidondemand.partner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.live.concerns
import com.maidondemand.core.partner.Handover
import com.maidondemand.core.partner.Job
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.core.partner.PayoutStatement
import com.maidondemand.core.partner.StatementKind
import com.maidondemand.core.format.money
import com.maidondemand.core.util.IdGenerator
import com.maidondemand.core.util.RandomIdGenerator
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.today
import com.maidondemand.core.ui.CodeSignIn
import com.maidondemand.core.ui.CodeSignInState
import com.maidondemand.core.ui.Load
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

// ---------------------------------------------------------------- Sign in

/** Sign-in by SMS code, as in the customer app. A new number signs up here and applies next. */
class PartnerLoginViewModel(session: PartnerSessionRepository, clock: AppClock) : ViewModel() {
    private val flow = CodeSignIn(
        scope = viewModelScope,
        clock = clock,
        request = session::requestCode,
        verify = { challenge, code -> session.verify(challenge, code) },
        message = { it.partnerMessage() },
        mobile = session.mobile.orEmpty(),
    )
    val state: StateFlow<CodeSignInState> = flow.state

    fun onMobileChange(value: String) = flow.onMobileChange(value)
    fun onCodeChange(value: String) = flow.onCodeChange(value)
    fun sendCode() = flow.sendCode()
    fun verifyCode() = flow.verifyCode()
    fun resend() = flow.resend()
    fun changeNumber() = flow.changeNumber()
}

// ---------------------------------------------------------------- Jobs inbox

data class JobLists(val new: List<Job>, val upcoming: List<Job>, val past: List<Job>)

/** New (waiting for an answer, soonest first), upcoming (accepted), past (done, declined, cancelled; newest first). */
fun splitJobs(jobs: List<Job>, now: Instant): JobLists = JobLists(
    new = jobs.filter { it.isNew && it.end > now }.sortedBy { it.start },
    upcoming = jobs.filter { it.isUpcoming && it.end > now }.sortedBy { it.start },
    past = jobs.filterNot { (it.isNew || it.isUpcoming) && it.end > now }.sortedByDescending { it.start },
)

data class JobsState(
    val jobs: Load<JobLists> = Load.Loading,
    /** True while a reload the professional asked for by pulling is in flight. */
    val refreshing: Boolean = false,
    /** The job whose accept or decline is in flight. */
    val busyJob: String? = null,
    val message: String? = null,
)

/**
 * The inbox. Reloads the moment the server says a job changed ([changes]: a new booking, one handed to or taken
 * from this professional, a customer's cancellation), and every [pollEvery] in case live updates are down.
 */
class JobsViewModel(
    private val api: PartnerApi,
    private val maidId: String,
    private val clock: AppClock,
    private val pollEvery: kotlin.time.Duration = 60.seconds,
    changes: Flow<LiveChange> = emptyFlow(),
) : ViewModel() {
    private val _state = MutableStateFlow(JobsState())
    val state: StateFlow<JobsState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            while (true) {
                load()
                delay(pollEvery)
            }
        }
        viewModelScope.launch { changes.collect { load() } }
    }

    /** Loads the jobs again, quietly: the list stays up meanwhile. */
    fun refresh() {
        viewModelScope.launch { load() }
    }

    /** The professional pulled the list down: load it again and show the spinner until it is back. */
    fun pull() {
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val result = try {
            Load.Ready(splitJobs(api.jobs(maidId), clock.now()))
        } catch (e: ApiError) {
            _state.value.jobs.takeIf { it is Load.Ready } ?: Load.Failed(e)
        }
        _state.update { it.copy(jobs = result, refreshing = false) }
    }

    fun accept(job: Job) = act(job, "You accepted ${job.customer.name.substringBefore(" ")}'s visit.") { api.accept(job.bookingId) }

    fun decline(job: Job) = act(job) { api.decline(job.bookingId).declinedMessage() }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private fun act(job: Job, done: String, work: suspend () -> Unit) = act(job) { work(); done }

    private fun act(job: Job, work: suspend () -> String) {
        if (_state.value.busyJob != null) return
        _state.update { it.copy(busyJob = job.bookingId, message = null) }
        viewModelScope.launch {
            val message = try {
                work()
            } catch (e: ApiError) {
                e.partnerMessage()
            }
            load()
            _state.update { it.copy(busyJob = null, message = message) }
        }
    }
}

/** What the professional is told after turning a visit down. */
internal fun Handover.declinedMessage(): String = when (this) {
    Handover.HANDED_ON -> "Declined. We've offered it to another professional."
    Handover.WITHDRAWN -> "Declined. Nobody else was free, so the customer chooses a new time, a refund or Money."
    Handover.UNCHANGED -> "This visit has already gone to someone else."
}

/** What the professional is told after giving a visit up. */
internal fun Handover.releasedMessage(): String = when (this) {
    Handover.HANDED_ON -> "Done. We've asked another professional to go instead."
    Handover.WITHDRAWN -> "Done. Nobody else was free, so the customer chooses a new time, a refund or Money."
    Handover.UNCHANGED -> "This visit has already gone to someone else."
}

// ---------------------------------------------------------------- One visit

data class VisitState(
    val job: Load<Job> = Load.Loading,
    val now: Instant,
    val busy: Boolean = false,
    /** True while a reload the professional asked for by pulling the page down is in flight. */
    val refreshing: Boolean = false,
    val error: String? = null,
    val codeError: String? = null,
    val done: String? = null,
    /** The job left this professional's list while open (they handed it on, or it was moved): why, in words. */
    val gone: String? = null,
)

/**
 * One job and its flow: accept or decline, then start with the customer's code, then complete; or give it up until
 * it starts. Reloads when the server says this job changed ([changes]), e.g. the customer cancelled.
 */
class VisitViewModel(
    private val api: PartnerApi,
    private val maidId: String,
    private val bookingId: String,
    private val clock: AppClock,
    changes: Flow<LiveChange> = emptyFlow(),
) : ViewModel() {
    private val _state = MutableStateFlow(VisitState(now = clock.now()))
    val state: StateFlow<VisitState> = _state.asStateFlow()

    init {
        load()
        viewModelScope.launch { changes.filter { it.concerns(bookingId) }.collect { if (!_state.value.busy) load() } }
    }

    fun load() {
        viewModelScope.launch { fetch() }
    }

    /** The professional pulled the page down: load it again and show the spinner until it is back. */
    fun pull() {
        if (_state.value.busy) return // the action's own answer is on its way
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try { fetch() } finally { _state.update { it.copy(refreshing = false) } }
        }
    }

    private suspend fun fetch() {
        run {
            try {
                val job = api.jobs(maidId).firstOrNull { it.bookingId == bookingId }
                _state.update {
                    when {
                        job != null -> it.copy(job = Load.Ready(job), now = clock.now())
                        // It was here a moment ago, so it went to someone else: say so (with this professional's own
                        // "Declined…" or "Done…" if they handed it on) rather than "not found". A later reload, such
                        // as the server's event for the same change, keeps the first reason.
                        it.job is Load.Ready -> it.copy(gone = it.gone ?: it.done ?: GONE_ELSEWHERE, done = null, now = clock.now())
                        else -> it.copy(job = Load.Failed(ApiError.NotFound("Job")), now = clock.now())
                    }
                }
            } catch (e: ApiError) {
                _state.update { s -> s.copy(job = s.job.takeIf { it is Load.Ready } ?: Load.Failed(e), now = clock.now()) }
            }
        }
    }

    fun accept() = act("Accepted. The customer has been told.") { api.accept(bookingId) }
    fun decline() = act { api.decline(bookingId).declinedMessage() }

    /** "Can't make it": gives up the visit, accepted or not, until it starts. */
    fun release() = act { api.release(bookingId).releasedMessage() }
    fun complete() = act("Visit complete. Nice work.") { job -> api.complete(bookingId, job.visitId) }

    /** Returns through [VisitState.codeError] when the code is wrong, so the code sheet can say so. */
    fun start(code: String) {
        val job = _state.value.job.valueOrNull ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, codeError = null, error = null) }
        viewModelScope.launch {
            try {
                api.start(bookingId, job.visitId, code)
                _state.update { it.copy(busy = false, done = "Visit started. Mark it done when you finish.") }
                load()
            } catch (e: ApiError.Invalid) {
                _state.update { if (e.field == "code") it.copy(busy = false, codeError = e.message) else it.copy(busy = false, error = e.message) }
            } catch (e: ApiError) {
                _state.update { it.copy(busy = false, error = e.partnerMessage()) }
            }
        }
    }

    fun clearCodeError() = _state.update { it.copy(codeError = null) }

    private companion object {
        const val GONE_ELSEWHERE = "This visit has gone to someone else, so it's no longer in your jobs."
    }

    private fun act(done: String, work: suspend (Job) -> Unit) = act { job -> work(job); done }

    private fun act(work: suspend (Job) -> String) {
        val job = _state.value.job.valueOrNull ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, done = null) }
        viewModelScope.launch {
            try {
                val done = work(job)
                _state.update { it.copy(busy = false, done = done) }
            } catch (e: ApiError) {
                _state.update { it.copy(busy = false, error = e.partnerMessage()) }
            }
            load()
        }
    }
}

// ---------------------------------------------------------------- Earnings

enum class EarningsPeriod(val label: String) { WEEK("This week"), MONTH("This month"), DAYS_30("30 days") }

/** The period's figures when there are none: "No visits this week yet." */
val EarningsPeriod.nothingYet: String
    get() = when (this) {
        EarningsPeriod.WEEK -> "No visits this week yet. Finished visits show here."
        EarningsPeriod.MONTH -> "No visits this month yet. Finished visits show here."
        EarningsPeriod.DAYS_30 -> "No visits in the last 30 days. Finished visits show here."
    }

/** The dates a period covers, ending today. Weeks start on Monday. */
fun EarningsPeriod.range(today: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
    EarningsPeriod.WEEK -> today.minus(DatePeriod(days = today.dayOfWeek.ordinal)) to today
    EarningsPeriod.MONTH -> LocalDate(today.year, today.month, 1) to today
    EarningsPeriod.DAYS_30 -> today.minus(DatePeriod(days = 29)) to today
}

/**
 * What a period earned: visits and kept cancellation fees dated in it (payouts don't count), and the tips in
 * that, which are part of [earnedPaise].
 */
data class PeriodSummary(val earnedPaise: Long, val visits: Int, val tipsPaise: Long = 0) {
    /** Nothing happened in the period: say so in one line rather than show zeros. */
    val isEmpty: Boolean get() = earnedPaise == 0L && visits == 0
}

fun PayoutStatement.summary(period: EarningsPeriod, today: LocalDate, zone: TimeZone): PeriodSummary {
    val (from, to) = period.range(today)
    val earning = lines.filter { it.kind != StatementKind.PAYOUT && it.at.toLocalDateTime(zone).date in from..to }
    return PeriodSummary(
        earnedPaise = earning.sumOf { it.amountPaise },
        visits = earning.count { it.kind == StatementKind.VISIT },
        tipsPaise = earning.sumOf { it.tipPaise ?: 0 },
    )
}

/** Nothing earned yet and nothing in the statement: the page shows one empty state instead of a wall of ₹0. */
val PayoutStatement.isBlank: Boolean get() = earnedPaise == 0L && paidOutPaise == 0L && availablePaise == 0L && lines.isEmpty()

/** "359.20" or "359" (rupees as typed) in paise; null if it isn't an amount. */
fun parsePaise(text: String): Long? {
    val clean = text.trim().removePrefix("₹").replace(",", "")
    if (!Regex("""\d{1,7}(\.\d{0,2})?""").matches(clean)) return null
    val rupees = clean.substringBefore('.').toLong()
    val paise = clean.substringAfter('.', "").padEnd(2, '0').take(2).toLong()
    return rupees * 100 + paise
}

data class EarningsState(
    val period: EarningsPeriod = EarningsPeriod.WEEK,
    val statement: Load<PayoutStatement> = Load.Loading,
    /** The withdraw sheet is open. */
    val withdrawing: Boolean = false,
    val amount: String = "",
    val sending: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

/**
 * The statement: what each visit earned, payouts, and what can be withdrawn. A withdrawal keeps one key from the
 * moment the sheet opens, so trying again after a lost answer can't pay out twice.
 */
class EarningsViewModel(
    private val api: PartnerApi,
    private val maidId: String,
    private val clock: AppClock,
    private val ids: IdGenerator = RandomIdGenerator(),
) : ViewModel() {
    private val _state = MutableStateFlow(EarningsState())
    val state: StateFlow<EarningsState> = _state.asStateFlow()
    private var payoutKey: String? = null

    init { load() }

    fun select(period: EarningsPeriod) = _state.update { it.copy(period = period) }

    fun summary(): PeriodSummary? =
        _state.value.statement.valueOrNull?.summary(_state.value.period, clock.today(), clock.zone)

    fun load() {
        viewModelScope.launch {
            val result = try {
                Load.Ready(api.statement(maidId))
            } catch (e: ApiError) {
                _state.value.statement.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(statement = result) }
        }
    }

    fun openWithdraw() {
        val statement = _state.value.statement.valueOrNull ?: return
        if (statement.availablePaise <= 0) return
        payoutKey = ids.idempotencyKey()
        _state.update { it.copy(withdrawing = true, amount = amountText(statement.availablePaise), error = null, message = null) }
    }

    fun setAmount(text: String) = _state.update { it.copy(amount = text.filter { c -> c.isDigit() || c == '.' }.take(10), error = null) }

    fun closeWithdraw() {
        if (!_state.value.sending) _state.update { it.copy(withdrawing = false, error = null) }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun withdraw() {
        val statement = _state.value.statement.valueOrNull ?: return
        val key = payoutKey ?: return
        if (_state.value.sending) return
        val paise = parsePaise(_state.value.amount)
        if (paise == null || !statement.canWithdraw(paise)) {
            val all = money(statement.availablePaise)
            _state.update {
                it.copy(error = if (statement.availablePaise < statement.minimumPaise) "You can withdraw all $all."
                else "Withdraw from ${money(statement.minimumPaise)} up to $all.")
            }
            return
        }
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = api.withdraw(maidId, paise, key)
                payoutKey = null
                _state.update {
                    it.copy(statement = Load.Ready(updated), sending = false, withdrawing = false,
                        message = "${money(paise)} is on its way to ${updated.payTo ?: "your UPI"} (simulated).")
                }
            } catch (e: ApiError) {
                _state.update { it.copy(sending = false, error = e.partnerMessage()) }
            }
        }
    }

    private fun amountText(paise: Long) = if (paise % 100 == 0L) "${paise / 100}" else "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"
}
