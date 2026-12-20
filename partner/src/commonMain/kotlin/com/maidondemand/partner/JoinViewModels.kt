package com.maidondemand.partner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.DELETE_CONFIRM_WORD
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.core.partner.PartnerApplication
import com.maidondemand.core.partner.PartnerGender
import com.maidondemand.core.partner.PartnerHome
import com.maidondemand.core.partner.PartnerStage
import com.maidondemand.core.partner.WorkSchedule
import com.maidondemand.core.ui.Load
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek

// ---------------------------------------------------------------- Joining

/** The application as it is being filled in. Text fields stay as typed until it is sent. */
data class ApplicationForm(
    val name: String = "",
    val gender: PartnerGender? = null,
    /** One of Cities. */
    val cityId: String? = null,
    val area: String = "",
    val experience: String = "",
    val languages: String = "",
    val bio: String = "",
    val schedule: WorkSchedule = DEFAULT_SCHEDULE,
) {
    fun toApplication() = PartnerApplication(
        name = name.trim(),
        gender = gender,
        cityId = cityId,
        area = area.trim(),
        experienceYears = if (experience.isBlank()) 0 else experience.trim().toIntOrNull() ?: -1,
        languages = languages.split(',').map { it.trim() }.filter { it.isNotEmpty() },
        bio = bio.trim(),
        schedule = schedule,
    )

    companion object {
        /** Monday to Saturday, 8 AM to 6 PM, cleaning at ₹399: a start the professional changes. */
        val DEFAULT_SCHEDULE = WorkSchedule(DayOfWeek.entries.toSet() - DayOfWeek.SUNDAY, 8, 18, mapOf(ServiceType.CLEANING to 399))

        /** The application as sent before, to fix and send again. */
        fun of(home: PartnerHome): ApplicationForm {
            val pro = home.profile?.professional ?: return ApplicationForm()
            return ApplicationForm(
                name = pro.name,
                gender = home.gender,
                cityId = pro.cityId,
                area = pro.area,
                experience = pro.experienceYears.toString(),
                languages = pro.languages.joinToString(", "),
                bio = pro.bio,
                schedule = WorkSchedule.of(pro),
            )
        }
    }
}

/** The application's pages, one at a time: about the person, where they work, then their schedule. */
enum class JoinStep(val title: String, val schedule: ScheduleStep? = null) {
    ABOUT("About you"),
    AREA("Where you work"),
    DAYS(ScheduleStep.DAYS.title, ScheduleStep.DAYS),
    HOURS(ScheduleStep.HOURS.title, ScheduleStep.HOURS),
    SERVICES(ScheduleStep.SERVICES.title, ScheduleStep.SERVICES),
    PRICES(ScheduleStep.PRICES.title, ScheduleStep.PRICES),
}

/** Why this page of the application can't move on yet, or null. */
fun ApplicationForm.problemIn(step: JoinStep): String? = when (step) {
    JoinStep.ABOUT -> toApplication().aboutProblem()
    JoinStep.AREA -> toApplication().areaProblem()
    else -> schedule.problemIn(step.schedule!!)
}

data class JoinState(
    val home: Load<PartnerHome> = Load.Loading,
    /** The form is showing (always before the first application). */
    val editing: Boolean = false,
    /** The page of the form showing. */
    val step: JoinStep = JoinStep.ABOUT,
    val form: ApplicationForm = ApplicationForm(),
    val sending: Boolean = false,
    val checking: Boolean = false,
    val error: String? = null,
    val message: String? = null,
) {
    val stage: PartnerStage? get() = home.valueOrNull?.stage
}

/** Whether back does anything: a later page, or the first page of a change to an application already sent. */
val JoinState.canGoBack: Boolean
    get() = editing && (step.ordinal > 0 || stage != PartnerStage.NOT_APPLIED)

/**
 * Joining as a professional: the application form, then where its review stands. While it waits it asks again
 * every [pollEvery], so an approval shows up without a tap; the screen then opens the jobs.
 */
class JoinViewModel(
    private val api: PartnerApi,
    private val session: PartnerSessionRepository,
    private val pollEvery: Duration = 30.seconds,
    autoAdvancePause: Duration = HoursAutoAdvance.AUTO_ADVANCE_PAUSE,
) : ViewModel() {
    private val _state = MutableStateFlow(JoinState())
    val state: StateFlow<JoinState> = _state.asStateFlow()
    private val hours = HoursAutoAdvance(viewModelScope, autoAdvancePause)

    init {
        session.home.value?.let(::show)
        viewModelScope.launch {
            load()
            while (true) {
                delay(pollEvery)
                if (_state.value.stage == PartnerStage.APPLIED && !_state.value.editing) load()
            }
        }
    }

    /** "Check again". */
    fun refresh() {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true) }
        viewModelScope.launch {
            load()
            _state.update { it.copy(checking = false) }
        }
    }

    private suspend fun load() {
        try {
            show(session.loadHome())
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError) {
            if (_state.value.home !is Load.Ready) _state.update { it.copy(home = Load.Failed(e)) }
        }
    }

    private fun show(home: PartnerHome) = _state.update {
        val firstTime = home.stage == PartnerStage.NOT_APPLIED
        // The form is forced open before a first application; once the server knows of one, only the
        // professional's own "change" keeps it open.
        val chosen = it.editing && it.stage != null && it.stage != PartnerStage.NOT_APPLIED
        val editing = firstTime || chosen
        it.copy(
            home = Load.Ready(home),
            editing = editing,
            step = if (editing && it.editing) it.step else JoinStep.ABOUT,
            form = if (editing && it.editing) it.form else ApplicationForm.of(home),
            // "Application sent" no longer holds once the review has moved on.
            message = it.message.takeIf { _ -> it.stage == null || it.stage == home.stage },
        )
    }

    /** Change the application, or fix a rejected one. */
    fun edit() {
        val home = _state.value.home.valueOrNull ?: return
        hours.reset()
        _state.update { it.copy(editing = true, step = JoinStep.ABOUT, form = ApplicationForm.of(home), error = null, message = null) }
    }

    /** The main button: the next page once this one is complete, and on the last page, send. */
    fun next() {
        val s = _state.value
        if (!s.editing || s.sending) return
        s.form.problemIn(s.step)?.let { problem -> _state.update { it.copy(error = problem) }; return }
        if (s.step == JoinStep.entries.last()) return submit()
        hours.reset()
        _state.update { it.copy(step = JoinStep.entries[s.step.ordinal + 1], error = null) }
    }

    /** Back: the previous page; from the first page, leave the form (only once an application exists). */
    fun back() {
        val s = _state.value
        hours.reset()
        if (s.step.ordinal > 0) _state.update { it.copy(step = JoinStep.entries[s.step.ordinal - 1], error = null) }
        else cancelEdit()
    }

    fun cancelEdit() {
        if (_state.value.stage != PartnerStage.NOT_APPLIED && !_state.value.sending) {
            _state.update { it.copy(editing = false, error = null) }
        }
    }

    fun setName(value: String) = form { it.copy(name = value.take(60)) }
    fun setGender(value: PartnerGender) = form { it.copy(gender = value) }
    fun setCity(id: String) = form { it.copy(cityId = id) }
    fun setArea(value: String) = form { it.copy(area = value.take(60)) }
    fun setExperience(value: String) = form { it.copy(experience = value.filter(Char::isDigit).take(2)) }
    fun setLanguages(value: String) = form { it.copy(languages = value.take(120)) }
    fun setBio(value: String) = form { it.copy(bio = value.take(500)) }
    fun toggleDay(day: DayOfWeek) = form { it.copy(schedule = it.schedule.toggleDay(day)) }
    fun setFrom(hour: Int) {
        form { it.copy(schedule = it.schedule.withFrom(hour)) }
        hours.pickedFrom(::advanceFromHours)
    }

    fun setTo(hour: Int) {
        form { it.copy(schedule = it.schedule.withTo(hour)) }
        hours.pickedTo(::advanceFromHours)
    }

    private fun advanceFromHours() {
        if (_state.value.step == JoinStep.HOURS) next()
    }
    fun toggleService(service: ServiceType, defaultPrice: Int) = form { it.copy(schedule = it.schedule.toggleService(service, defaultPrice)) }
    fun changePrice(service: ServiceType, by: Int) = form { it.copy(schedule = it.schedule.changePrice(service, by)) }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun submit() {
        if (_state.value.sending) return
        val application = _state.value.form.toApplication()
        application.problem()?.let { problem -> _state.update { it.copy(error = problem) }; return }
        val again = _state.value.stage != PartnerStage.NOT_APPLIED
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            try {
                val home = api.apply(application)
                session.updateHome(home)
                _state.update {
                    it.copy(
                        home = Load.Ready(home), editing = false, step = JoinStep.ABOUT, sending = false, form = ApplicationForm.of(home),
                        message = if (again) "Changes sent. We'll review your application again."
                        else "Application sent. We'll review it within 2 working days.",
                    )
                }
            } catch (e: ApiError) {
                _state.update { it.copy(sending = false, error = e.partnerMessage()) }
            }
        }
    }

    private fun form(change: (ApplicationForm) -> ApplicationForm) =
        _state.update { it.copy(form = change(it.form), error = null) }
}

// ---------------------------------------------------------------- Deleting the account

data class DeletionState(
    val open: Boolean = false,
    val check: Load<DeletionCheck> = Load.Loading,
    val typed: String = "",
    val busy: Boolean = false,
    val error: String? = null,
)

/**
 * Deleting the professional's own account: the server says what has to happen first (jobs still to come,
 * earnings not paid out) and what is removed and kept; the professional types DELETE to confirm.
 */
class AccountViewModel(private val api: PartnerApi, private val session: PartnerSessionRepository) : ViewModel() {
    private val _deletion = MutableStateFlow(DeletionState())
    val deletion: StateFlow<DeletionState> = _deletion.asStateFlow()

    fun openDeletion() {
        _deletion.value = DeletionState(open = true)
        viewModelScope.launch {
            val check = try {
                Load.Ready(api.deletionCheck())
            } catch (e: ApiError) {
                Load.Failed(e)
            }
            _deletion.update { if (it.open) it.copy(check = check) else it }
        }
    }

    fun setTyped(value: String) = _deletion.update { it.copy(typed = value, error = null) }

    fun closeDeletion() {
        if (!_deletion.value.busy) _deletion.value = DeletionState()
    }

    /** Deletes, then forgets the session (the server has already ended it everywhere). */
    fun delete() {
        val state = _deletion.value
        if (state.busy || state.typed.trim() != DELETE_CONFIRM_WORD || state.check.valueOrNull?.allowed != true) return
        _deletion.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                api.deleteAccount()
                _deletion.value = DeletionState()
                session.signOut(tellServer = false)
            } catch (e: ApiError) {
                _deletion.update { it.copy(busy = false, error = e.partnerMessage()) }
            }
        }
    }
}
