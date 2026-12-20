package com.maidondemand.admin

import com.maidondemand.core.admin.AdminRelationshipApi
import com.maidondemand.core.model.Cities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.maidondemand.core.admin.AccountState
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.format.money
import com.maidondemand.core.format.ratingText
import com.maidondemand.core.format.rupees
import com.maidondemand.core.format.signedMoney
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.time.Ist
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.SystemIstClock
import com.maidondemand.core.time.today
import com.maidondemand.design.components.ActivityRow
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.Avatar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.LedgerRow
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.Pill
import com.maidondemand.design.components.PriceLine
import com.maidondemand.design.components.SearchField
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SegmentedControl
import com.maidondemand.design.components.SegmentStyle
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

// ---- Customers list -------------------------------------------------------------------------------------------

@Composable
internal fun CustomersPage(api: AdminApi, navigator: Navigator) {
    val scope = rememberCoroutineScope()
    val model = remember { CustomersModel(api, scope) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val query by model.query.collectAsState()
    PageHeader("Customers", subtitle = "Look someone up to help with a booking, their Money or their account.") {
        RefreshButton(model::refresh)
    }
    PageBody {
        SearchField(query, model::setQuery, "Search by name, number or email", onSearch = model::refresh)
        Loaded(data, model::refresh) { rows ->
            DataTable(
                columns = listOf(
                    TableColumn("Name", 2f),
                    TableColumn("Joined", 1.2f),
                    TableColumn("Bookings", 0.9f, alignEnd = true),
                    TableColumn("Visits to come", 0.9f, alignEnd = true),
                    TableColumn("Money", 1f, alignEnd = true),
                    TableColumn("Status", 1f),
                ),
                rows = rows.map { row ->
                    listOf(
                        TableCell(row.name ?: "No name yet", Labels.mobile(row.mobile)),
                        TableCell(Labels.dateTime(row.joinedAt)),
                        TableCell(row.bookings.toString()),
                        TableCell(row.upcomingVisits.toString()),
                        TableCell(money(row.balancePaise)),
                        TableCell(row.state.label, tone = Labels.tone(row.state)),
                    )
                },
                empty = if (query.isBlank()) "No customers yet." else "No one matches \"$query\".",
                onRowClick = { index -> navigator.open(Page.Customer(rows[index].accountId)) },
            )
        }
    }
}

// ---- One customer ---------------------------------------------------------------------------------------------

@Composable
internal fun CustomerPage(api: AdminApi, navigator: Navigator, accountId: String) {
    val scope = rememberCoroutineScope()
    val model = remember { CustomerModel(api, scope, accountId) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    val detail = data.valueOrNull
    val state = detail?.row?.state
    PageHeader(
        detail?.row?.name ?: "Customer",
        subtitle = detail?.let { Labels.mobile(it.row.mobile) },
        onBack = navigator::back,
    ) {
        if (state != null && state != AccountState.DELETED) {
            if (canChange(AdminArea.MONEY)) SmallButton("Adjust Money", onClick = { model.open(CustomerSheet.Adjust) }, icon = AppIcons.Wallet)
            if (canChange(AdminArea.CUSTOMERS)) {
                SmallButton("Edit", onClick = { model.open(CustomerSheet.Edit) }, icon = AppIcons.Edit)
                if (state == AccountState.ACTIVE) {
                    SmallButton("Suspend", onClick = { model.open(CustomerSheet.Suspend) })
                } else {
                    SmallButton("Reactivate", onClick = { model.open(CustomerSheet.Reactivate) })
                }
                SmallButton("Delete", onClick = { model.open(CustomerSheet.Delete) })
            }
        }
    }
    PageBody {
        DoneNotice(notice, model::dismissNotice)
        Loaded(data, model::refresh) { d ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                    SurfaceCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                            Avatar(d.row.name.orEmpty())
                            Column(Modifier.weight(1f)) {
                                SectionTitle(d.row.name ?: "No name yet")
                                Caption(Labels.mobile(d.row.mobile))
                            }
                            Pill(d.row.state.label, Labels.tone(d.row.state))
                        }
                        InfoRow("Email", d.email ?: "–", labelWidth = WIDE_LABEL)
                        InfoRow("Joined", Labels.dateTime(d.row.joinedAt), labelWidth = WIDE_LABEL)
                        InfoRow("Bookings", d.row.bookings.toString(), labelWidth = WIDE_LABEL)
                        InfoRow("Visits to come", d.row.upcomingVisits.toString(), labelWidth = WIDE_LABEL)
                    }
                    SurfaceCard {
                        SectionTitle("Money")
                        PriceLine("Balance", money(d.wallet.totalPaise), strong = true)
                        PriceLine("Cash", money(d.wallet.cashPaise))
                        PriceLine("Bonus", money(d.wallet.bonusPaise))
                        d.wallet.entries.take(8).forEach { entry ->
                            LedgerRow(
                                title = entry.note.ifBlank { entry.type.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() } },
                                subtitle = Labels.dateTime(entry.at),
                                amount = signedMoney(entry.amountPaise),
                                incoming = entry.amountPaise >= 0,
                                tag = if (entry.bonus) "Bonus" else null,
                            )
                        }
                    }
                    (api as? AdminRelationshipApi)?.let { HouseholdRatingsCard(it, accountId) }
                    DevicesCard(api, accountId)
                }
                Column(Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                    SectionTitle("Bookings")
                    BookingTable(d.bookings, navigator, showCustomer = false)
                }
            }
        }
    }
    CustomerSheets(model)
}

@Composable
private fun CustomerSheets(model: CustomerModel) {
    val sheet by model.sheet.collectAsState()
    val form by model.form.collectAsState()
    val kind = sheet.kind ?: return
    when (kind) {
        CustomerSheet.Edit -> FormSheet(
            title = "Edit customer",
            confirmLabel = "Save",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
        ) {
            AppTextField(form.name, { v -> model.editForm { it.copy(name = v) } }, label = "Name", kind = FieldKind.Name)
            AppTextField(form.email, { v -> model.editForm { it.copy(email = v) } }, label = "Email")
            Caption("The mobile number is how they sign in, so it can't be changed here.")
        }
        CustomerSheet.Suspend -> FormSheet(
            title = "Suspend this customer?",
            message = "They are signed out on every device and can't sign in or book until you reactivate them. Their bookings stay as they are.",
            confirmLabel = "Suspend",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
            destructive = true,
        ) {
            AppTextField(sheet.reason, model::setReason, label = "Reason", placeholder = "For the activity log")
        }
        CustomerSheet.Reactivate -> FormSheet(
            title = "Reactivate this customer?",
            message = "They can sign in and book again.",
            confirmLabel = "Reactivate",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
        )
        CustomerSheet.Adjust -> FormSheet(
            title = "Adjust Money",
            message = "For goodwill or to correct a mistake. The customer sees the note in their history.",
            confirmLabel = if (form.debit) "Take it off" else "Add it",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
        ) {
            SegmentedControl(listOf(false, true), form.debit, { if (it) "Take off" else "Add" }, { v -> model.editForm { it.copy(debit = v) } }, style = SegmentStyle.Leaf)
            SegmentedControl(listOf(false, true), form.bonus, { if (it) "Bonus (expires)" else "Cash" }, { v -> model.editForm { it.copy(bonus = v) } }, style = SegmentStyle.Leaf)
            AppTextField(form.amount, { v -> model.editForm { it.copy(amount = v.filter(Char::isDigit).take(5)) } }, label = "Amount", kind = FieldKind.Number, prefix = "₹")
            AppTextField(sheet.reason, model::setReason, label = "Note", placeholder = "e.g. Sorry about the late arrival")
        }
        CustomerSheet.Delete -> {
            val check by model.deletion.collectAsState()
            DeleteSheet(
                title = "Delete this customer's account?",
                check = check,
                reason = sheet.reason,
                onReason = model::setReason,
                onConfirm = model::confirm,
                onDismiss = model::close,
                busy = sheet.busy,
                error = sheet.error,
            )
        }
    }
}

// ---- Bookings list --------------------------------------------------------------------------------------------

private val bookingFilters = listOf(null, BookingStatus.CONFIRMED, BookingStatus.PENDING_PAYMENT, BookingStatus.CANCELLED)

@Composable
internal fun BookingsPage(api: AdminApi, navigator: Navigator, day: kotlinx.datetime.LocalDate?) {
    val scope = rememberCoroutineScope()
    val model = remember { BookingsModel(api, scope, day) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val query by model.query.collectAsState()
    val chosenDay by model.day.collectAsState()
    val status by model.status.collectAsState()
    val today = remember { SystemIstClock().today() }
    PageHeader("Bookings", subtitle = "Find any booking to move it to another professional, cancel it or add a note.") {
        RefreshButton(model::refresh)
    }
    PageBody {
        SearchField(query, model::setQuery, "Search by booking reference, customer or professional", onSearch = model::refresh)
        ChipGroup {
            listOf(null, today, today.plus(DatePeriod(days = 1))).forEach { option ->
                ChoiceChip(
                    label = when (option) {
                        null -> "Any day"
                        today -> "Today"
                        else -> "Tomorrow"
                    },
                    selected = chosenDay == option,
                    onClick = { model.setDay(option) },
                )
            }
            if (chosenDay != null && chosenDay != today && chosenDay != today.plus(DatePeriod(days = 1))) {
                ChoiceChip(IstFormat.date(chosenDay!!), selected = true, onClick = {})
            }
        }
        ChipGroup {
            bookingFilters.forEach { option ->
                ChoiceChip(
                    label = when (option) {
                        null -> "All"
                        BookingStatus.CONFIRMED -> "Paid"
                        BookingStatus.PENDING_PAYMENT -> "Unpaid holds"
                        else -> "Cancelled"
                    },
                    selected = status == option,
                    onClick = { model.setStatus(option) },
                )
            }
        }
        Loaded(data, model::refresh) { rows -> BookingTable(rows, navigator, showCustomer = true) }
    }
}

@Composable
private fun BookingTable(rows: List<com.maidondemand.core.admin.BookingRow>, navigator: Navigator, showCustomer: Boolean) {
    DataTable(
        columns = listOfNotNull(
            TableColumn("When", 1.5f),
            TableColumn("Service", 1f),
            TableColumn("Customer", 1.4f).takeIf { showCustomer },
            TableColumn("Professional", 1.4f),
            TableColumn("Total", 0.8f, alignEnd = true),
            TableColumn("Status", 1.4f),
        ),
        rows = rows.map { row ->
            val (text, tone) = Labels.state(row)
            listOfNotNull(
                TableCell(Labels.dateTime(row.start), row.reference),
                TableCell(row.service.label, row.area),
                TableCell(row.customerName ?: "Customer").takeIf { showCustomer },
                TableCell(row.maidName ?: "Former professional"),
                TableCell(rupees(row.totalRupees)),
                TableCell(text, tone = tone),
            )
        },
        empty = "No bookings match.",
        onRowClick = { index -> navigator.open(Page.Booking(rows[index].id)) },
    )
}

// ---- One booking ----------------------------------------------------------------------------------------------

@Composable
internal fun BookingPage(api: AdminApi, navigator: Navigator, bookingId: String) {
    val scope = rememberCoroutineScope()
    val model = remember { BookingModel(api, scope, bookingId) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    val note by model.note.collectAsState()
    val noteBusy by model.noteBusy.collectAsState()
    val detail = data.valueOrNull
    val booking = detail?.booking
    val canChange = booking != null && booking.status == BookingStatus.CONFIRMED && booking.visitStatus != VisitStatus.IN_PROGRESS &&
        booking.visitStatus != VisitStatus.COMPLETED
    PageHeader(
        booking?.let { "${it.service.label}, ${IstFormat.date(it.startAt.toIstDate())}" } ?: "Booking",
        subtitle = booking?.display?.reference?.let { "Booking $it" },
        onBack = navigator::back,
    ) {
        if (canChange) {
            if (canChange(AdminArea.BOOKINGS)) SmallButton("Move to another professional", onClick = { model.open(BookingSheet.Reassign) })
            if (canChange(AdminArea.BOOKING_CANCELLATIONS)) SmallButton("Cancel booking", onClick = { model.open(BookingSheet.Cancel) })
            if (canChange(AdminArea.BOOKINGS)) SmallButton("Cancel for the company", onClick = { model.open(BookingSheet.CompanyCancel) })
        }
    }
    PageBody {
        DoneNotice(notice, model::dismissNotice)
        Loaded(data, model::refresh) { d ->
            val b = d.booking
            val (stateText, stateTone) = Labels.state(b.status, b.partnerDecision, b.visitStatus)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
                Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                    SurfaceCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                SectionTitle(b.service.label)
                                Caption(IstFormat.visit(b.startAt, b.endAt, Ist.zone))
                            }
                            Pill(stateText, stateTone)
                        }
                        InfoRow("Professional", b.professionalName, labelWidth = WIDE_LABEL)
                        InfoRow("Area", listOf(b.area, Cities.byId(b.cityId)?.name.orEmpty()).filter { it.isNotBlank() }.joinToString(", "), labelWidth = WIDE_LABEL)
                        InfoRow("Customer", d.customerName ?: "Customer", labelWidth = WIDE_LABEL)
                        InfoRow("Customer's number", Labels.mobile(d.customerMobile), labelWidth = WIDE_LABEL)
                        if (b.customer.address.isNotBlank()) InfoRow("Address", b.customer.address, labelWidth = WIDE_LABEL)
                        InfoRow("Total", money(b.pricePaise), emphasise = true, labelWidth = WIDE_LABEL)
                        if (b.tipPaise > 0) InfoRow("Of which tip", money(b.tipPaise), labelWidth = WIDE_LABEL)
                        b.payment?.let { InfoRow("Paid with", it.method.label + ", " + it.status.name.lowercase(), labelWidth = WIDE_LABEL) }
                        b.refundPaise?.let { InfoRow("Refunded", money(it), labelWidth = WIDE_LABEL) }
                        InfoRow("Prices and refund rules", "Version ${b.ruleVersion}", labelWidth = WIDE_LABEL)
                    }
                    SurfaceCard {
                        SectionTitle("Visit photos")
                        VisitPhotosPanel(b.photos)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                    SurfaceCard {
                        SectionTitle("Notes and history")
                        if (canChange(AdminArea.BOOKING_NOTES)) {
                            AppTextField(note, model::setNote, label = "Add a note for the team", placeholder = "What happened, what was agreed")
                            AppButton("Add note", onClick = model::addNote, kind = ButtonKind.Secondary, enabled = note.isNotBlank(), busy = noteBusy)
                        }
                        if (d.history.isEmpty()) BodyText("Nothing recorded yet.")
                        d.history.forEach { line ->
                            ActivityRow(Labels.action(line), Labels.who(line.actorRole), Labels.dateTime(line.at), tone = Labels.tone(line))
                        }
                    }
                }
            }
        }
    }
    BookingSheets(model)
}

@Composable
private fun BookingSheets(model: BookingModel) {
    val sheet by model.sheet.collectAsState()
    val kind = sheet.kind ?: return
    when (kind) {
        BookingSheet.Cancel -> {
            val toMoney by model.refundToMoney.collectAsState()
            FormSheet(
                title = "Cancel this booking?",
                message = "The refund follows the booking's own rules: in full a day ahead, part of it closer to the visit.",
                confirmLabel = "Cancel booking",
                dismissLabel = "Keep it",
                onConfirm = model::confirm,
                onDismiss = model::close,
                busy = sheet.busy,
                error = sheet.error,
                destructive = true,
            ) {
                SegmentedControl(listOf(false, true), toMoney, { if (it) "Refund to Money" else "Refund to card or UPI" }, model::setRefundToMoney, style = SegmentStyle.Leaf)
                AppTextField(sheet.reason, model::setReason, label = "Reason", placeholder = "For the booking's history")
            }
        }
        BookingSheet.CompanyCancel -> FormSheet(
            title = "Cancel for the company?",
            message = "Use this when we can't serve the visit. Nothing is refunded yet: the customer chooses a new time, " +
                "a full refund, or Money with a bonus in their app. If they don't choose in time, they're refunded in full.",
            confirmLabel = "Cancel for the company",
            dismissLabel = "Keep it",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
            destructive = true,
        ) {
            AppTextField(sheet.reason, model::setReason, label = "Reason", placeholder = "e.g. Heavy rain in the area")
        }
        BookingSheet.Reassign -> {
            val candidates by model.candidates.collectAsState()
            val chosen by model.chosen.collectAsState()
            FormSheet(
                title = "Move to another professional",
                message = "They have to be free at the visit's time, then accept it in the partner app. The customer's price stays the same.",
                confirmLabel = "Move booking",
                onConfirm = model::confirm,
                onDismiss = model::close,
                busy = sheet.busy,
                error = sheet.error ?: (candidates as? com.maidondemand.core.ui.Load.Failed)?.message,
            ) {
                when (val c = candidates) {
                    com.maidondemand.core.ui.Load.Loading -> LoadingState(label = "Finding professionals")
                    is com.maidondemand.core.ui.Load.Ready -> {
                        if (c.value.isEmpty()) BodyText("No other active professional offers this service.")
                        c.value.take(8).forEach { pro ->
                            SelectableCard(
                                title = pro.name,
                                subtitle = pro.area + (if (pro.reviewCount > 0) ", rated " + ratingText(pro.rating) else ", new"),
                                selected = chosen == pro.maidId,
                                onClick = { model.choose(pro.maidId) },
                                trailing = if (pro.upcomingJobs == 1) "1 job to come" else "${pro.upcomingJobs} jobs to come",
                            )
                        }
                    }
                    is com.maidondemand.core.ui.Load.Failed -> Unit
                }
                AppTextField(sheet.reason, model::setReason, label = "Reason", placeholder = "e.g. Asha is unwell")
            }
        }
    }
}

private fun kotlin.time.Instant.toIstDate() = toLocalDateTime(Ist.zone).date
