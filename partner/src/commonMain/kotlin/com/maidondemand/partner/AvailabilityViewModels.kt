package com.maidondemand.partner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.format.rupees
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.core.partner.WorkSchedule
import com.maidondemand.core.time.IstFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

// ---------------------------------------------------------------- The schedule, step by step

/**
 * The parts of a professional's schedule, one short page each: working days, hours, the services they offer, then
 * a price for each of those. The same steps run in Availability and at the end of the application.
 */
enum class ScheduleStep(val title: String, val hint: String) {
    DAYS("Working days", "Pick every day you can take visits."),
    HOURS("Hours", "Visits are 60 minutes and start on the hour."),
    SERVICES("What you offer", "Pick the services you do. You set a price for each next."),
    PRICES("Your prices", "Your price for a 60-minute visit, from ₹100 to ₹5,000."),
}

/** Why this step can't move on yet, or null. Only this step's part of the schedule is checked. */
fun WorkSchedule.problemIn(step: ScheduleStep): String? = when (step) {
    ScheduleStep.DAYS -> if (days.isEmpty()) "Pick at least one working day." else null
    ScheduleStep.HOURS -> when {
        fromHour !in 0..23 || toHour !in 1..24 -> "Pick hours within the day."
        toHour - fromHour < 1 -> "Finish at least an hour after you start."
        else -> null
    }
    ScheduleStep.SERVICES -> if (prices.isEmpty()) "Offer at least one service." else null
    ScheduleStep.PRICES -> when {
        prices.isEmpty() -> "Offer at least one service."
        prices.values.any { it < 100 || it > 5000 } -> "Prices must be between ₹100 and ₹5,000 a visit."
        else -> null
    }
}

/** Set up enough to take visits: some days and some services. Hours always have a value. */
val WorkSchedule.isSetUp: Boolean get() = days.isNotEmpty() && prices.isNotEmpty()

/** "Every day", "Mon–Fri", "Mon–Thu, Sat, Sun", "No days yet". Runs of three or more days join with a dash. */
fun WorkSchedule.daysSummary(): String {
    if (days.isEmpty()) return "No days yet"
    if (days.size == 7) return "Every day"
    val runs = mutableListOf<MutableList<DayOfWeek>>()
    DayOfWeek.entries.filter { it in days }.forEach { day ->
        val run = runs.lastOrNull()
        if (run != null && run.last().ordinal + 1 == day.ordinal) run += day else runs += mutableListOf(day)
    }
    return runs.joinToString(", ") { run ->
        if (run.size >= 3) "${IstFormat.dayShort(run.first())}–${IstFormat.dayShort(run.last())}"
        else run.joinToString(", ") { IstFormat.dayShort(it) }
    }
}

/** "9 AM to 9 PM". */
fun WorkSchedule.hoursSummary(): String = "${hourText(fromHour)} to ${hourText(toHour)}"

/** "3 services from ₹299", "1 service at ₹469", "No services yet". */
fun WorkSchedule.servicesSummary(): String = when (prices.size) {
    0 -> "No services yet"
    1 -> "1 service at ${rupees(prices.values.first())}"
    else -> "${prices.size} services from ${rupees(prices.values.min())}"
}

/** "Cleaning", "Cleaning and Cooking", "Cleaning, Cooking and 2 more", "No services yet". In the catalogue's order. */
fun WorkSchedule.offerSummary(): String {
    val names = ServiceType.entries.filter { it in prices }.map { it.label }
    return when (names.size) {
        0 -> "No services yet"
        1 -> names[0]
        2 -> "${names[0]} and ${names[1]}"
        else -> "${names[0]}, ${names[1]} and ${names.size - 2} more"
    }
}

/** "7 AM", "12 PM", "9 PM". */
fun hourText(hour: Int): String = when {
    hour == 0 || hour == 24 -> "12 AM"
    hour < 12 -> "$hour AM"
    hour == 12 -> "12 PM"
    else -> "${hour - 12} PM"
}

fun WorkSchedule.toggleDay(day: DayOfWeek) = copy(days = if (day in days) days - day else days + day)
fun WorkSchedule.withFrom(hour: Int) = copy(fromHour = hour, toHour = maxOf(toHour, hour + 1))
fun WorkSchedule.withTo(hour: Int) = copy(toHour = hour, fromHour = minOf(fromHour, hour - 1))
fun WorkSchedule.toggleService(service: ServiceType, defaultPrice: Int) =
    copy(prices = if (service in prices) prices - service else prices + (service to defaultPrice))
fun WorkSchedule.changePrice(service: ServiceType, by: Int) =
    prices[service]?.let { copy(prices = prices + (service to (it + by).coerceIn(100, 5000))) } ?: this

/**
 * The hours step moves on by itself once both the first start and the last end have been picked on this visit
 * to the step, after [pause] so the choice is seen. A new pick restarts the wait; leaving the step cancels it.
 */
class HoursAutoAdvance(private val scope: CoroutineScope, private val pause: Duration = AUTO_ADVANCE_PAUSE) {
    private var from = false
    private var to = false
    private var pending: Job? = null

    /** On arriving at the hours step: nothing picked yet. */
    fun reset() {
        from = false
        to = false
        pending?.cancel()
        pending = null
    }

    fun pickedFrom(advance: () -> Unit) { from = true; maybe(advance) }

    fun pickedTo(advance: () -> Unit) { to = true; maybe(advance) }

    private fun maybe(advance: () -> Unit) {
        if (!from || !to) return
        pending?.cancel()
        pending = scope.launch {
            delay(pause)
            pending = null
            reset()
            advance()
        }
    }

    companion object {
        val AUTO_ADVANCE_PAUSE: Duration = 350.milliseconds
    }
}

// ---------------------------------------------------------------- Availability

/** What the Availability tab shows. */
sealed interface AvailabilityPage {
    /** The schedule in four short rows, each opening the steps at its own. */
    data object Summary : AvailabilityPage

    /** Nothing set up yet: every step in turn, saved at the end. */
    data class Setup(val step: ScheduleStep) : AvailabilityPage

    /**
     * The steps opened from a summary row at [from], now showing [step]: Next walks on to the prices and saves
     * there; Back walks back to [from] and then leaves without saving. Save at the top saves from any step.
     */
    data class Edit(val step: ScheduleStep, val from: ScheduleStep = step) : AvailabilityPage
}

val AvailabilityPage.step: ScheduleStep?
    get() = when (this) {
        is AvailabilityPage.Setup -> step
        is AvailabilityPage.Edit -> step
        AvailabilityPage.Summary -> null
    }

/** The last step: its main button saves. */
val AvailabilityPage.isLastStep: Boolean get() = step == ScheduleStep.entries.last()

/** Back on this step leaves the steps (the step a summary row opened) rather than going to the one before. */
val AvailabilityPage.backLeaves: Boolean get() = this is AvailabilityPage.Edit && step == from

/** Whether back does anything on this page (the first setup step has nowhere to go back to). */
val AvailabilityPage.canGoBack: Boolean
    get() = this is AvailabilityPage.Edit || (this is AvailabilityPage.Setup && step.ordinal > 0)

data class AvailabilityState(
    /** What the page shows, with any edits not yet saved. */
    val schedule: WorkSchedule? = null,
    /** What the server has. */
    val saved: WorkSchedule? = null,
    val page: AvailabilityPage = AvailabilityPage.Summary,
    val saving: Boolean = false,
    /** True while a reload the professional asked for by pulling the page down is in flight. */
    val refreshing: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    /** Our team changed the schedule from the admin portal while this screen was open: what shows is what's saved now. */
    val changedByTeam: Boolean = false,
) {
    val changed: Boolean get() = schedule != null && schedule != saved
}

/**
 * Working days, hours and a price per service, saved to the server, which re-opens the slots. Set up for the first
 * time as four steps ([AvailabilityPage.Setup]); after that a summary whose rows open the steps at their own
 * ([AvailabilityPage.Edit]). The server keeps the schedule as a whole, so a save sends the whole schedule. An admin can change it too: [changes] says so live, and the screen reloads.
 */
class AvailabilityViewModel(
    private val api: PartnerApi,
    private val session: PartnerSessionRepository,
    changes: Flow<LiveChange> = emptyFlow(),
    autoAdvancePause: Duration = HoursAutoAdvance.AUTO_ADVANCE_PAUSE,
) : ViewModel() {
    private val _state = MutableStateFlow(AvailabilityState())
    val state: StateFlow<AvailabilityState> = _state.asStateFlow()
    private val hours = HoursAutoAdvance(viewModelScope, autoAdvancePause)

    init {
        load()
        viewModelScope.launch {
            changes.collect { change ->
                when {
                    change is LiveChange.Profile && change.id == session.maidId.value -> reload(byTeam = true)
                    // Reconnected: something may have changed, but never throw away edits for a maybe.
                    change == LiveChange.Everything && !_state.value.changed -> load()
                }
            }
        }
    }

    fun load() {
        viewModelScope.launch { fetch(byTeam = false) }
    }

    /** The professional pulled the summary down: load it again and show the spinner until it is back. */
    fun pull() {
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try { fetch(byTeam = false) } finally { _state.update { it.copy(refreshing = false) } }
        }
    }

    private fun reload(byTeam: Boolean) {
        viewModelScope.launch { fetch(byTeam) }
    }

    private suspend fun fetch(byTeam: Boolean) {
        if (!byTeam) session.profile.value?.let { show(WorkSchedule.of(it.professional), byTeam = false) }
        try {
            session.refresh()?.let { fresh -> show(WorkSchedule.of(fresh.professional), byTeam) }
        } catch (e: ApiError) {
            if (_state.value.schedule == null) _state.update { it.copy(error = e.partnerMessage()) }
        }
    }

    /**
     * The saved schedule arrived. Edits in progress are kept unless our team changed it, in which case what's saved
     * now wins and the page goes back to the summary saying so.
     */
    private fun show(fresh: WorkSchedule, byTeam: Boolean) = _state.update { s ->
        val editing = s.changed && !byTeam
        val page = when {
            byTeam -> if (fresh.isSetUp) AvailabilityPage.Summary else AvailabilityPage.Setup(ScheduleStep.DAYS)
            s.page is AvailabilityPage.Summary && !fresh.isSetUp -> AvailabilityPage.Setup(ScheduleStep.DAYS)
            else -> s.page
        }
        s.copy(
            schedule = if (editing) s.schedule else fresh,
            saved = fresh,
            page = page,
            error = null,
            changedByTeam = s.changedByTeam || byTeam,
            message = if (byTeam) null else s.message,
        )
    }

    fun dismissTeamChange() = _state.update { it.copy(changedByTeam = false) }

    // -------- moving between pages

    /** A summary row: the steps from that one on, starting from what's saved. */
    fun open(step: ScheduleStep) {
        if (_state.value.page != AvailabilityPage.Summary) return
        enterStep()
        _state.update { it.copy(page = AvailabilityPage.Edit(step), schedule = it.saved, error = null, message = null) }
    }

    /** The main button: once this step is right, the next step, or save on the last one. */
    fun next() {
        val s = _state.value
        val step = s.page.step ?: return
        val schedule = s.schedule ?: return
        schedule.problemIn(step)?.let { problem -> _state.update { it.copy(error = problem) }; return }
        if (s.page.isLastStep) return save()
        val following = ScheduleStep.entries[step.ordinal + 1]
        enterStep()
        _state.update { it.copy(page = it.page.at(following), error = null) }
    }

    /**
     * Back: the step before, down to the first setup step or the step a summary row opened; from that one, back to
     * the summary without the edits.
     */
    fun back() {
        val page = _state.value.page
        hours.reset()
        val step = page.step ?: return
        when {
            page.backLeaves -> _state.update { it.copy(page = AvailabilityPage.Summary, schedule = it.saved, error = null) }
            step.ordinal > 0 -> _state.update { it.copy(page = it.page.at(ScheduleStep.entries[step.ordinal - 1]), error = null) }
        }
    }

    /** "Save" at the top of a step opened from the summary: everything so far, without walking the rest. */
    fun saveNow() {
        val s = _state.value
        val page = s.page as? AvailabilityPage.Edit ?: return
        s.schedule?.problemIn(page.step)?.let { problem -> _state.update { it.copy(error = problem) }; return }
        save()
    }

    private fun AvailabilityPage.at(step: ScheduleStep): AvailabilityPage = when (this) {
        is AvailabilityPage.Setup -> AvailabilityPage.Setup(step)
        is AvailabilityPage.Edit -> copy(step = step)
        AvailabilityPage.Summary -> this
    }

    /** Arriving at a step: the hours step starts with nothing picked on this visit. */
    private fun enterStep() = hours.reset()

    // -------- edits

    fun toggleDay(day: DayOfWeek) = edit { it.toggleDay(day) }

    fun setFrom(hour: Int) {
        edit { it.withFrom(hour) }
        if (_state.value.page is AvailabilityPage.Setup) hours.pickedFrom(::advanceFromHours)
    }

    fun setTo(hour: Int) {
        edit { it.withTo(hour) }
        if (_state.value.page is AvailabilityPage.Setup) hours.pickedTo(::advanceFromHours)
    }

    private fun advanceFromHours() {
        if (_state.value.page == AvailabilityPage.Setup(ScheduleStep.HOURS)) next()
    }

    fun toggleService(service: ServiceType, defaultPrice: Int) = edit { it.toggleService(service, defaultPrice) }
    fun changePrice(service: ServiceType, by: Int) = edit { it.changePrice(service, by) }

    /** On the summary the switch saves at once, with nothing else changed. */
    fun setBoosts(on: Boolean) {
        val saved = _state.value.saved ?: return
        if (_state.value.page != AvailabilityPage.Summary || _state.value.saving) return
        send(saved.copy(openToBoosts = on), "Saved.")
    }

    private fun save() {
        val schedule = _state.value.schedule ?: return
        schedule.problem()?.let { problem -> _state.update { it.copy(error = problem) }; return }
        val setup = _state.value.page is AvailabilityPage.Setup
        send(schedule, if (setup) "You're all set. Customers can book you now." else "Saved. Customers see the change now.")
    }

    private fun send(schedule: WorkSchedule, done: String) {
        if (_state.value.saving) return
        val maidId = session.maidId.value ?: return
        _state.update { it.copy(saving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val updated = api.updateSchedule(maidId, schedule)
                session.update(updated)
                val now = WorkSchedule.of(updated.professional)
                _state.update { it.copy(saving = false, schedule = now, saved = now, page = AvailabilityPage.Summary, message = done) }
            } catch (e: ApiError) {
                _state.update { it.copy(saving = false, error = e.partnerMessage()) }
            }
        }
    }

    private fun edit(change: (WorkSchedule) -> WorkSchedule) =
        _state.update { s -> s.schedule?.let { s.copy(schedule = change(it), error = null, message = null) } ?: s }
}
