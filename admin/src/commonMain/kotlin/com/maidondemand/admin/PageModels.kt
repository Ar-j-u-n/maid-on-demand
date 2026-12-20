package com.maidondemand.admin

import com.maidondemand.core.admin.AccountState
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminDashboard
import com.maidondemand.core.admin.AuditLine
import com.maidondemand.core.admin.BookingDetail
import com.maidondemand.core.admin.BookingRow
import com.maidondemand.core.admin.CustomerDetail
import com.maidondemand.core.admin.CustomerRow
import com.maidondemand.core.admin.PartnerDetail
import com.maidondemand.core.admin.PartnerEdit
import com.maidondemand.core.admin.PartnerRow
import com.maidondemand.core.admin.PartnerStatus
import com.maidondemand.core.format.money
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/*
 * One state holder per page. Each lives as long as its page is on screen: the page passes the scope of its
 * composition, so leaving the page cancels whatever it was loading. They hold no UI and are tested on the JVM.
 */

/** A page's data: loads on [refresh]; a failed refresh keeps showing what was there. */
abstract class PageModel<T>(protected val scope: CoroutineScope) {
    private val _data = MutableStateFlow<Load<T>>(Load.Loading)
    val data: StateFlow<Load<T>> = _data.asStateFlow()
    private var loading: Job? = null

    protected abstract suspend fun fetch(): T

    fun refresh() {
        loading?.cancel()
        loading = scope.launch {
            if (_data.value !is Load.Ready) _data.value = Load.Loading
            _data.value = try {
                Load.Ready(fetch())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (_data.value is Load.Ready) return@launch else Load.Failed(e)
            }
        }
    }

    protected fun show(value: T) {
        _data.value = Load.Ready(value)
    }
}

/**
 * A change confirmed in a bottom sheet: which one is open, what was typed in it, and whether it is being sent.
 * [error] is the server's refusal, shown in the sheet so the admin can fix it and try again.
 */
data class SheetState<K>(
    val kind: K? = null,
    val reason: String = "",
    val busy: Boolean = false,
    val error: String? = null,
) {
    val open: Boolean get() = kind != null
}

/**
 * Runs [work] for an open sheet: busy while it runs, closed with [work]'s notice when it succeeds. On a refusal the
 * sheet stays open with the server's words, and [onFailure] hears about it.
 */
internal fun <K> CoroutineScope.submit(
    sheet: MutableStateFlow<SheetState<K>>,
    notice: MutableStateFlow<String?>,
    onFailure: (Throwable) -> Unit = {},
    work: suspend () -> String,
) {
    if (sheet.value.busy) return
    sheet.update { it.copy(busy = true, error = null) }
    launch {
        try {
            val message = work()
            sheet.value = SheetState()
            notice.value = message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            sheet.update { it.copy(busy = false, error = e.userMessage()) }
            onFailure(e)
        }
    }
}

/** A search box that waits until typing pauses before asking the server. */
private class Debounce(private val scope: CoroutineScope) {
    private var job: Job? = null
    fun run(action: () -> Unit) {
        job?.cancel()
        job = scope.launch {
            delay(300)
            action()
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------

class DashboardModel(private val api: AdminApi, scope: CoroutineScope) : PageModel<AdminDashboard>(scope) {
    override suspend fun fetch() = api.dashboard()
}

class ActivityModel(private val api: AdminApi, scope: CoroutineScope) : PageModel<List<AuditLine>>(scope) {
    override suspend fun fetch() = api.activity(200)
}

// ---- Professionals --------------------------------------------------------------------------------------------

class PartnersModel(private val api: AdminApi, scope: CoroutineScope, status: PartnerStatus?) :
    PageModel<List<PartnerRow>>(scope) {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val _status = MutableStateFlow(status)
    val status: StateFlow<PartnerStatus?> = _status.asStateFlow()
    private val debounce = Debounce(scope)

    override suspend fun fetch() = api.partners(_status.value, _query.value)

    fun setQuery(text: String) {
        _query.value = text
        debounce.run(::refresh)
    }

    fun setStatus(status: PartnerStatus?) {
        _status.value = status
        refresh()
    }
}

enum class PartnerSheet { Approve, Reject, Suspend, Reinstate, Edit, Delete }

/** What the edit sheet holds while the admin types. */
data class PartnerForm(
    val name: String = "",
    val area: String = "",
    val cityId: String = "",
    val bio: String = "",
    val languages: String = "",
    val experience: String = "",
) {
    fun problem(): String? = when {
        name.trim().length < 2 -> "Enter their name."
        area.isBlank() -> "Enter the area they work in."
        experience.isNotBlank() && experience.trim().toIntOrNull()?.takeIf { it in 0..60 } == null ->
            "Years of experience is a number from 0 to 60."
        else -> null
    }
}

class PartnerModel(private val api: AdminApi, scope: CoroutineScope, private val maidId: String) :
    PageModel<PartnerDetail>(scope) {
    private val _sheet = MutableStateFlow(SheetState<PartnerSheet>())
    val sheet: StateFlow<SheetState<PartnerSheet>> = _sheet.asStateFlow()
    private val _form = MutableStateFlow(PartnerForm())
    val form: StateFlow<PartnerForm> = _form.asStateFlow()
    private val _deletion = MutableStateFlow<Load<DeletionCheck>>(Load.Loading)
    val deletion: StateFlow<Load<DeletionCheck>> = _deletion.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch() = api.partner(maidId)

    fun open(kind: PartnerSheet) {
        val detail = data.value.valueOrNull ?: return
        _sheet.value = SheetState(kind)
        when (kind) {
            PartnerSheet.Edit -> _form.value = PartnerForm(
                name = detail.row.name,
                area = detail.row.area,
                cityId = detail.row.cityId,
                bio = detail.bio,
                languages = detail.languages.joinToString(", "),
                experience = detail.experienceYears.toString(),
            )
            PartnerSheet.Delete -> {
                _deletion.value = Load.Loading
                scope.launch {
                    _deletion.value = try {
                        Load.Ready(api.partnerDeletion(maidId))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Load.Failed(e)
                    }
                }
            }
            else -> Unit
        }
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun setReason(text: String) = _sheet.update { it.copy(reason = text.take(300), error = null) }
    fun editForm(change: (PartnerForm) -> PartnerForm) {
        _form.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    /** Sends what the open sheet asks for. A reason is required to reject, suspend or delete. */
    fun confirm() {
        val current = _sheet.value
        val kind = current.kind ?: return
        val reason = current.reason.trim()
        if (kind in setOf(PartnerSheet.Reject, PartnerSheet.Suspend, PartnerSheet.Delete) && reason.isEmpty()) {
            _sheet.update { it.copy(error = "Say why: it goes in the activity log.") }
            return
        }
        if (kind == PartnerSheet.Edit) {
            _form.value.problem()?.let { problem -> _sheet.update { it.copy(error = problem) }; return }
        }
        scope.submit(_sheet, _notice) {
            val name = data.value.valueOrNull?.row?.name ?: "The professional"
            val updated = when (kind) {
                PartnerSheet.Approve, PartnerSheet.Reinstate -> api.setPartnerStatus(maidId, PartnerStatus.APPROVED, reason.ifEmpty { null })
                PartnerSheet.Reject -> api.setPartnerStatus(maidId, PartnerStatus.REJECTED, reason)
                PartnerSheet.Suspend -> api.setPartnerStatus(maidId, PartnerStatus.SUSPENDED, reason)
                PartnerSheet.Delete -> api.deletePartner(maidId, reason)
                PartnerSheet.Edit -> {
                    val form = _form.value
                    api.editPartner(
                        maidId,
                        PartnerEdit(
                            name = form.name.trim(),
                            area = form.area.trim(),
                            cityId = form.cityId,
                            bio = form.bio.trim(),
                            languages = form.languages.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                            experienceYears = form.experience.trim().toIntOrNull(),
                        ),
                    )
                }
            }
            show(updated)
            when (kind) {
                PartnerSheet.Approve -> "$name is approved and can take bookings now."
                PartnerSheet.Reinstate -> "$name is active again and back in search."
                PartnerSheet.Reject -> "$name's application is rejected."
                PartnerSheet.Suspend -> "$name is suspended: out of search and signed out."
                PartnerSheet.Delete -> "The profile is deleted. Past jobs are kept without their name."
                PartnerSheet.Edit -> "Saved."
            }
        }
    }
}

// ---- Customers ------------------------------------------------------------------------------------------------

class CustomersModel(private val api: AdminApi, scope: CoroutineScope) : PageModel<List<CustomerRow>>(scope) {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val debounce = Debounce(scope)

    override suspend fun fetch() = api.customers(_query.value)

    fun setQuery(text: String) {
        _query.value = text
        debounce.run(::refresh)
    }
}

enum class CustomerSheet { Edit, Suspend, Reactivate, Adjust, Delete }

data class CustomerForm(
    val name: String = "",
    val email: String = "",
    val amount: String = "",
    val bonus: Boolean = false,
    val debit: Boolean = false,
)

class CustomerModel(private val api: AdminApi, scope: CoroutineScope, private val accountId: String) :
    PageModel<CustomerDetail>(scope) {
    private val _sheet = MutableStateFlow(SheetState<CustomerSheet>())
    val sheet: StateFlow<SheetState<CustomerSheet>> = _sheet.asStateFlow()
    private val _form = MutableStateFlow(CustomerForm())
    val form: StateFlow<CustomerForm> = _form.asStateFlow()
    private val _deletion = MutableStateFlow<Load<DeletionCheck>>(Load.Loading)
    val deletion: StateFlow<Load<DeletionCheck>> = _deletion.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch() = api.customer(accountId)

    fun open(kind: CustomerSheet) {
        val detail = data.value.valueOrNull ?: return
        _sheet.value = SheetState(kind)
        _form.value = CustomerForm(name = detail.row.name.orEmpty(), email = detail.email.orEmpty())
        if (kind == CustomerSheet.Delete) {
            _deletion.value = Load.Loading
            scope.launch {
                _deletion.value = try {
                    Load.Ready(api.accountDeletion(accountId))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Load.Failed(e)
                }
            }
        }
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun setReason(text: String) = _sheet.update { it.copy(reason = text.take(300), error = null) }
    fun editForm(change: (CustomerForm) -> CustomerForm) {
        _form.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun confirm() {
        val current = _sheet.value
        val kind = current.kind ?: return
        val reason = current.reason.trim()
        val form = _form.value
        val problem = when (kind) {
            CustomerSheet.Suspend, CustomerSheet.Delete -> "Say why: it goes in the activity log.".takeIf { reason.isEmpty() }
            CustomerSheet.Adjust -> when {
                form.amount.trim().toIntOrNull()?.takeIf { it in 1..10_000 } == null -> "Enter an amount from ₹1 to ₹10,000."
                reason.isEmpty() -> "Add a note: the customer sees it in their history."
                else -> null
            }
            CustomerSheet.Edit -> "Enter a name of 2 to 60 letters.".takeIf { form.name.isNotBlank() && form.name.trim().length < 2 }
            CustomerSheet.Reactivate -> null
        }
        if (problem != null) {
            _sheet.update { it.copy(error = problem) }
            return
        }
        scope.submit(_sheet, _notice) {
            when (kind) {
                CustomerSheet.Edit -> {
                    show(api.editCustomer(accountId, form.name.trim().ifEmpty { null }, form.email.trim().ifEmpty { null }))
                    "Saved."
                }
                CustomerSheet.Suspend -> {
                    api.setAccountState(accountId, AccountState.SUSPENDED, reason)
                    show(api.customer(accountId))
                    "Suspended and signed out on every device."
                }
                CustomerSheet.Reactivate -> {
                    api.setAccountState(accountId, AccountState.ACTIVE, reason.ifEmpty { null })
                    show(api.customer(accountId))
                    "Active again: they can sign in."
                }
                CustomerSheet.Adjust -> {
                    val rupees = form.amount.trim().toInt()
                    api.adjustWallet(accountId, if (form.debit) -rupees else rupees, form.bonus, reason)
                    show(api.customer(accountId))
                    (if (form.debit) "Took ₹$rupees from" else "Added ₹$rupees to") + " their " +
                        (if (form.bonus) "bonus." else "balance.")
                }
                CustomerSheet.Delete -> {
                    api.deleteAccount(accountId, reason)
                    show(api.customer(accountId))
                    "The account is deleted. Bookings and payments are kept without their name."
                }
            }
        }
    }
}

// ---- Bookings -------------------------------------------------------------------------------------------------

class BookingsModel(private val api: AdminApi, scope: CoroutineScope, day: LocalDate?) : PageModel<List<BookingRow>>(scope) {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val _day = MutableStateFlow(day)
    val day: StateFlow<LocalDate?> = _day.asStateFlow()
    private val _status = MutableStateFlow<BookingStatus?>(null)
    val status: StateFlow<BookingStatus?> = _status.asStateFlow()
    private val debounce = Debounce(scope)

    override suspend fun fetch() = api.bookings(_query.value, _day.value, _status.value)

    fun setQuery(text: String) {
        _query.value = text
        debounce.run(::refresh)
    }

    fun setDay(day: LocalDate?) {
        _day.value = day
        refresh()
    }

    fun setStatus(status: BookingStatus?) {
        _status.value = status
        refresh()
    }
}

enum class BookingSheet { Cancel, Reassign, CompanyCancel }

class BookingModel(private val api: AdminApi, scope: CoroutineScope, private val bookingId: String) :
    PageModel<BookingDetail>(scope) {
    private val _sheet = MutableStateFlow(SheetState<BookingSheet>())
    val sheet: StateFlow<SheetState<BookingSheet>> = _sheet.asStateFlow()
    private val _note = MutableStateFlow("")
    val note: StateFlow<String> = _note.asStateFlow()
    private val _noteBusy = MutableStateFlow(false)
    val noteBusy: StateFlow<Boolean> = _noteBusy.asStateFlow()
    private val _refundToMoney = MutableStateFlow(false)
    val refundToMoney: StateFlow<Boolean> = _refundToMoney.asStateFlow()
    private val _candidates = MutableStateFlow<Load<List<PartnerRow>>>(Load.Loading)
    val candidates: StateFlow<Load<List<PartnerRow>>> = _candidates.asStateFlow()
    private val _chosen = MutableStateFlow<String?>(null)
    val chosen: StateFlow<String?> = _chosen.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch() = api.booking(bookingId)

    fun open(kind: BookingSheet) {
        val detail = data.value.valueOrNull ?: return
        _sheet.value = SheetState(kind)
        _refundToMoney.value = false
        _chosen.value = null
        if (kind == BookingSheet.Reassign) {
            _candidates.value = Load.Loading
            scope.launch {
                _candidates.value = try {
                    val booking = detail.booking
                    // Active professionals in the booking's city who offer the service, its own area first.
                    Load.Ready(
                        api.partners(PartnerStatus.APPROVED, "")
                            .filter { booking.service in it.services && it.maidId != booking.professionalId }
                            .filter { it.cityId == booking.cityId }
                            .sortedWith(compareBy({ it.area != booking.area }, { -it.rating })),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Load.Failed(e)
                }
            }
        }
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun setReason(text: String) = _sheet.update { it.copy(reason = text.take(300), error = null) }
    fun setRefundToMoney(value: Boolean) {
        _refundToMoney.value = value
    }

    fun choose(maidId: String) {
        _chosen.value = maidId
        _sheet.update { it.copy(error = null) }
    }

    fun setNote(text: String) {
        _note.value = text.take(500)
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun addNote() {
        val text = _note.value.trim()
        if (text.isEmpty() || _noteBusy.value) return
        _noteBusy.value = true
        scope.launch {
            try {
                show(api.addNote(bookingId, text))
                _note.value = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _notice.value = e.userMessage()
            } finally {
                _noteBusy.value = false
            }
        }
    }

    fun confirm() {
        val current = _sheet.value
        val kind = current.kind ?: return
        val reason = current.reason.trim()
        if (kind == BookingSheet.Reassign && _chosen.value == null) {
            _sheet.update { it.copy(error = "Pick who takes the booking.") }
            return
        }
        if (reason.isEmpty()) {
            _sheet.update { it.copy(error = "Say why: it goes in the booking's history.") }
            return
        }
        scope.submit(_sheet, _notice) {
            when (kind) {
                BookingSheet.Cancel -> {
                    val updated = api.cancelBooking(bookingId, reason, _refundToMoney.value)
                    show(updated)
                    val refund = updated.booking.refundPaise ?: 0L
                    when {
                        refund <= 0L -> "Cancelled. Nothing was due back."
                        updated.booking.refundedTo == RefundTo.BALANCE -> "Cancelled. ${money(refund)} is in the customer's Money now."
                        else -> "Cancelled. ${money(refund)} goes back to the card or UPI they paid with."
                    }
                }
                BookingSheet.Reassign -> {
                    val updated = api.reassign(bookingId, _chosen.value!!, reason)
                    show(updated)
                    "Moved to ${updated.booking.professionalName}, who has to accept it."
                }
                BookingSheet.CompanyCancel -> {
                    show(api.cancelForCompany(bookingId, reason))
                    "Cancelled for the company. The customer chooses a new time, a refund or Money in their app."
                }
            }
        }
    }
}
