package com.maidondemand.admin

import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.PartnerDetail
import com.maidondemand.core.admin.PartnerPapers
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.partner.WorkSchedule
import com.maidondemand.core.ui.Load
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek

/**
 * A professional's ID photo, references and UPI ID, for the review. The photo itself is fetched only when the admin
 * asks to see it ([showPhoto]): each view is written to the activity log.
 */
class PapersModel(private val api: AdminApi, scope: CoroutineScope, private val maidId: String) : PageModel<PartnerPapers>(scope) {
    private val _photo = MutableStateFlow<Load<ByteArray>?>(null)

    /** Null until asked for; then loading, the picture, or why it couldn't be read. */
    val photo: StateFlow<Load<ByteArray>?> = _photo.asStateFlow()

    override suspend fun fetch() = api.partnerPapers(maidId)

    fun showPhoto() {
        if (_photo.value is Load.Loading || _photo.value is Load.Ready) return
        _photo.value = Load.Loading
        scope.launch {
            _photo.value = try {
                Load.Ready(api.partnerIdPhoto(maidId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Load.Failed(e)
            }
        }
    }

    fun hidePhoto() {
        _photo.value = null
    }
}

/** The schedule sheet as the admin edits it: prices are typed, so they stay text until saved. */
data class ScheduleForm(
    val days: Set<DayOfWeek> = emptySet(),
    val fromHour: Int = 7,
    val toHour: Int = 21,
    /** Offered services and their price in whole rupees, as typed. */
    val prices: Map<ServiceType, String> = emptyMap(),
    val openToBoosts: Boolean = false,
    val reason: String = "",
) {
    /** The schedule to send, or a [FormProblem]; the server checks it again under the partner app's rules. */
    fun read(): WorkSchedule {
        if (reason.isBlank()) throw FormProblem("Say why: it goes in the activity log, and the professional sees the change.")
        val schedule = WorkSchedule(
            days = days,
            fromHour = fromHour,
            toHour = toHour,
            prices = prices.mapValues { (service, text) -> whole(text, "the ${service.label.lowercase()} price") },
            openToBoosts = openToBoosts,
        )
        schedule.problem()?.let { throw FormProblem(it) }
        return schedule
    }

    fun toggleDay(day: DayOfWeek) = copy(days = if (day in days) days - day else days + day)
    fun withFrom(hour: Int) = copy(fromHour = hour, toHour = maxOf(toHour, hour + 1))
    fun withTo(hour: Int) = copy(toHour = hour, fromHour = minOf(fromHour, hour - 1))
    fun toggleService(service: ServiceType) =
        copy(prices = if (service in prices) prices - service else prices + (service to NEW_SERVICE_PRICE.toString()))

    companion object {
        /** What a newly offered service starts at, as in the partner app. */
        const val NEW_SERVICE_PRICE = 399

        fun of(p: Professional) = ScheduleForm(
            days = DayOfWeek.entries.toSet() - p.daysOff,
            fromHour = p.workStartHour,
            toHour = p.workEndHour,
            prices = p.prices.mapValues { it.value.toString() },
            openToBoosts = p.openToBoosts,
        )
    }
}

/**
 * Changing a professional's working days, hours, prices and boosts from the portal, with a reason. The server applies
 * the partner app's rules, audits it, and tells the professional's app live. [onSaved] gets the updated professional.
 */
class ScheduleModel(
    private val api: AdminApi,
    private val scope: CoroutineScope,
    private val maidId: String,
    private val onSaved: (PartnerDetail) -> Unit,
) {
    private val _sheet = MutableStateFlow(SheetState<Unit>())
    val sheet: StateFlow<SheetState<Unit>> = _sheet.asStateFlow()
    private val _form = MutableStateFlow(ScheduleForm())
    val form: StateFlow<ScheduleForm> = _form.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun open(professional: Professional) {
        _form.value = ScheduleForm.of(professional)
        _sheet.value = SheetState(Unit)
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun edit(change: (ScheduleForm) -> ScheduleForm) {
        _form.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun confirm() {
        val form = _form.value
        val schedule = try {
            form.read()
        } catch (problem: FormProblem) {
            _sheet.update { it.copy(error = problem.message) }
            return
        }
        scope.submit(_sheet, _notice) {
            val updated = api.setPartnerSchedule(maidId, schedule, form.reason.trim())
            onSaved(updated)
            "Saved. ${updated.row.name} sees the new hours and prices in their app now."
        }
    }
}
