package com.maidondemand.admin

import com.maidondemand.core.model.Cities
import com.maidondemand.design.components.Choice
import com.maidondemand.design.components.SearchableChoice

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
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.admin.PartnerDetail
import com.maidondemand.core.admin.PartnerStatus
import com.maidondemand.core.format.money
import com.maidondemand.core.format.ratingText
import com.maidondemand.core.format.rupees
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.Avatar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.BulletLine
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FigureTile
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.Pill
import com.maidondemand.design.components.PriceLine
import com.maidondemand.design.components.SearchField
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SummaryCard
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.theme.Spacing

// ---- Dashboard ------------------------------------------------------------------------------------------------

@Composable
internal fun DashboardPage(api: AdminApi, navigator: Navigator) {
    val scope = rememberCoroutineScope()
    val model = remember { DashboardModel(api, scope) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    PageHeader(
        "Dashboard",
        subtitle = data.valueOrNull?.let { "Today, " + IstFormat.date(it.day) } ?: "Today",
    ) { RefreshButton(model::refresh) }
    PageBody {
        Loaded(data, model::refresh) { d ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
                FigureTile(
                    d.partnersWaiting.toString(), "Waiting for review", Modifier.weight(1f),
                    emphasis = d.partnersWaiting > 0, onClick = { navigator.open(Page.Partners(PartnerStatus.APPLIED)) },
                )
                FigureTile(
                    d.partnersApproved.toString(), "Active professionals", Modifier.weight(1f),
                    onClick = { navigator.open(Page.Partners(PartnerStatus.APPROVED)) },
                )
                FigureTile(d.customers.toString(), "Customers", Modifier.weight(1f), onClick = { navigator.open(Page.Customers) })
                FigureTile(
                    d.awaitingAcceptance.toString(), "Paid, waiting to be accepted", Modifier.weight(1f),
                    onClick = { navigator.open(Page.Bookings()) },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
                SurfaceCard(Modifier.weight(1f)) {
                    SectionTitle("Today's visits")
                    PriceLine("Still to come", d.visitsUpcoming.toString())
                    PriceLine("In progress", d.visitsInProgress.toString())
                    PriceLine("Done", d.visitsCompleted.toString())
                    PriceLine("Cancelled", d.visitsCancelled.toString())
                    PriceLine("Held, not paid yet", d.visitsUnpaid.toString())
                    SmallButton("See today's bookings", onClick = { navigator.open(Page.Bookings(d.day)) })
                }
                SurfaceCard(Modifier.weight(1f)) {
                    SectionTitle("Money today")
                    PriceLine("Collected", money(d.collectedPaise), strong = true)
                    PriceLine("Refunded", money(d.refundedPaise))
                    PriceLine("Held in customers' Money", money(d.walletLiabilityPaise))
                    Caption("Money balances belong to customers: they are owed, not earned.")
                }
            }
            if (d.waitlist.isNotEmpty()) {
                SurfaceCard {
                    SectionTitle("Where customers are waiting for us")
                    d.waitlist.take(8).forEach { w -> PriceLine(w.city + if (w.cityId == null) " (not in our list)" else "", w.count.toString()) }
                    Caption("From \"Notify me\" in the customer app, for places with no professionals yet.")
                }
            }
            SectionTitle("Applications waiting for review")
            if (d.applications.isEmpty()) {
                BodyText("No one is waiting. New sign-ups from the partner app appear here.")
            }
            d.applications.forEach { row ->
                SummaryCard(
                    title = row.name,
                    subtitle = row.place + ", " + row.services.joinToString(", ") { it.label.lowercase() },
                    avatarName = row.name,
                    trailing = "Review",
                    trailingCaption = Labels.mobile(row.mobile),
                    onClick = { navigator.open(Page.Partner(row.maidId)) },
                )
            }
        }
    }
}

// ---- Professionals list ---------------------------------------------------------------------------------------

private val statusFilters = listOf(null, PartnerStatus.APPLIED, PartnerStatus.APPROVED, PartnerStatus.SUSPENDED, PartnerStatus.REJECTED)

@Composable
internal fun PartnersPage(api: AdminApi, navigator: Navigator, status: PartnerStatus?) {
    val scope = rememberCoroutineScope()
    val model = remember { PartnersModel(api, scope, status) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val query by model.query.collectAsState()
    val filter by model.status.collectAsState()
    PageHeader("Professionals", subtitle = "Approve new sign-ups, keep profiles right, suspend or delete.") {
        RefreshButton(model::refresh)
    }
    PageBody {
        SearchField(query, model::setQuery, "Search by name, number or area", onSearch = model::refresh)
        ChipGroup {
            statusFilters.forEach { option ->
                ChoiceChip(
                    label = option?.label ?: "All",
                    selected = filter == option,
                    onClick = { model.setStatus(option) },
                )
            }
        }
        Loaded(data, model::refresh) { rows ->
            DataTable(
                columns = listOf(
                    TableColumn("Name", 2.2f),
                    TableColumn("Area", 1.2f),
                    TableColumn("Services", 1.8f),
                    TableColumn("Rating", 0.9f),
                    TableColumn("Jobs to come", 0.9f, alignEnd = true),
                    TableColumn("Status", 1.4f),
                ),
                rows = rows.map { row ->
                    listOf(
                        TableCell(row.name, Labels.mobile(row.mobile)),
                        TableCell(row.place),
                        TableCell(row.services.joinToString(", ") { it.label }),
                        if (row.reviewCount == 0) TableCell("New") else TableCell(ratingText(row.rating), "${row.reviewCount} reviews"),
                        TableCell(row.upcomingJobs.toString()),
                        TableCell(row.status.label, tone = Labels.tone(row.status)),
                    )
                },
                empty = if (query.isBlank()) "No professionals here." else "No one matches \"$query\".",
                onRowClick = { index -> navigator.open(Page.Partner(rows[index].maidId)) },
            )
        }
    }
}

// ---- One professional -----------------------------------------------------------------------------------------

@Composable
internal fun PartnerPage(api: AdminApi, navigator: Navigator, maidId: String, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    val model = remember { PartnerModel(api, scope, maidId) }
    val papers = remember { PapersModel(api, scope, maidId) }
    val schedule = remember { ScheduleModel(api, scope, maidId, onSaved = { model.refresh() }) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    val scheduleNotice by schedule.notice.collectAsState()
    LaunchedEffect(notice) { if (notice != null) onChanged() } // e.g. the count waiting for review
    val detail = data.valueOrNull
    val mayChange = canChange(AdminArea.PROFESSIONALS)
    val maySeePapers = canRead(AdminArea.DOCUMENTS)
    PageHeader(
        detail?.row?.name ?: "Professional",
        subtitle = detail?.let { "Professional in ${it.row.place}" },
        onBack = navigator::back,
    ) {
        if (mayChange) detail?.let { PartnerActions(it, model) }
    }
    PageBody {
        DoneNotice(notice, model::dismissNotice)
        DoneNotice(scheduleNotice, schedule::dismissNotice)
        Loaded(data, model::refresh) { d ->
            if (d.row.status == PartnerStatus.APPLIED) {
                Notice(
                    title = "Waiting for review",
                    message = "Check their ID and references, then approve to list them for customers, or reject the application.",
                    tone = Tone.Warning,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
                Column(Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                    SurfaceCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                            Avatar(d.row.name)
                            Column(Modifier.weight(1f)) {
                                SectionTitle(d.row.name)
                                Caption(Labels.mobile(d.row.mobile))
                            }
                            Pill(d.row.status.label, Labels.tone(d.row.status))
                        }
                        InfoRow("Area", d.row.place, labelWidth = WIDE_LABEL)
                        InfoRow("Experience", if (d.experienceYears == 1) "1 year" else "${d.experienceYears} years", labelWidth = WIDE_LABEL)
                        InfoRow("Languages", d.languages.joinToString(", ").ifEmpty { "–" }, labelWidth = WIDE_LABEL)
                        InfoRow("Rating", if (d.row.reviewCount == 0) "No reviews yet" else "${ratingText(d.row.rating)} from ${d.row.reviewCount} reviews", labelWidth = WIDE_LABEL)
                        if (d.bio.isNotBlank()) BodyText(d.bio)
                    }
                    if (maySeePapers) PapersCard(papers)
                    // Only once they have signed in to the partner app.
                    d.row.accountId?.let { DevicesCard(api, it) }
                    d.profile?.let { profile ->
                        SurfaceCard {
                            SectionTitle("Services and hours") {
                                if (mayChange && d.row.status != PartnerStatus.DELETED) {
                                    SmallButton("Change", onClick = { schedule.open(profile) }, icon = AppIcons.Edit)
                                }
                            }
                            profile.prices.entries.sortedBy { it.key.ordinal }.forEach { (service, price) ->
                                InfoRow(service.label, rupees(price) + " a visit", labelWidth = WIDE_LABEL)
                            }
                            InfoRow("Hours", IstFormat.clock(profile.workStartHour, 0) + " to " + IstFormat.clock(profile.workEndHour, 0), labelWidth = WIDE_LABEL)
                            InfoRow(
                                "Days off",
                                profile.daysOff.sortedBy { it.ordinal }.joinToString(", ") { IstFormat.dayShort(it) }.ifEmpty { "None" },
                                labelWidth = WIDE_LABEL,
                            )
                            InfoRow(
                                "Boosted visits",
                                if (profile.openToBoosts) "Yes, outside their hours when a customer adds a boost" else "No",
                                labelWidth = WIDE_LABEL,
                            )
                            Caption("The professional changes these in the partner app. A change made here needs a reason and shows in their app at once.")
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                    SectionTitle("Jobs")
                    DataTable(
                        columns = listOf(TableColumn("When", 1.4f), TableColumn("Service", 1f), TableColumn("Status", 1.3f)),
                        rows = d.jobs.map { job ->
                            val (text, tone) = Labels.state(job)
                            listOf(TableCell(Labels.dateTime(job.start), job.customerName), TableCell(job.service.label), TableCell(text, tone = tone))
                        },
                        empty = "No jobs yet.",
                        onRowClick = { index -> navigator.open(Page.Booking(d.jobs[index].id)) },
                    )
                }
            }
        }
    }
    PartnerSheets(model)
    ScheduleSheet(schedule, detail?.row?.name ?: "the professional")
}

@Composable
private fun PartnerActions(detail: PartnerDetail, model: PartnerModel) {
    when (detail.row.status) {
        PartnerStatus.APPLIED -> {
            SmallButton("Approve", onClick = { model.open(PartnerSheet.Approve) }, icon = AppIcons.Check)
            SmallButton("Reject", onClick = { model.open(PartnerSheet.Reject) })
        }
        PartnerStatus.REJECTED -> SmallButton("Approve", onClick = { model.open(PartnerSheet.Approve) }, icon = AppIcons.Check)
        PartnerStatus.APPROVED -> SmallButton("Suspend", onClick = { model.open(PartnerSheet.Suspend) })
        PartnerStatus.SUSPENDED -> SmallButton("Reinstate", onClick = { model.open(PartnerSheet.Reinstate) })
        PartnerStatus.DELETED -> Unit
    }
    if (detail.row.status != PartnerStatus.DELETED) {
        SmallButton("Edit", onClick = { model.open(PartnerSheet.Edit) }, icon = AppIcons.Edit)
        SmallButton("Delete", onClick = { model.open(PartnerSheet.Delete) })
    }
}

@Composable
private fun PartnerSheets(model: PartnerModel) {
    val sheet by model.sheet.collectAsState()
    val kind = sheet.kind ?: return
    val name = model.data.collectAsState().value.valueOrNull?.row?.name ?: "this professional"
    when (kind) {
        PartnerSheet.Approve, PartnerSheet.Reinstate -> FormSheet(
            title = if (kind == PartnerSheet.Approve) "Approve $name?" else "Reinstate $name?",
            message = "They appear in customer search at once and can take bookings.",
            confirmLabel = if (kind == PartnerSheet.Approve) "Approve" else "Reinstate",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
        )
        PartnerSheet.Reject, PartnerSheet.Suspend -> FormSheet(
            title = if (kind == PartnerSheet.Reject) "Reject $name's application?" else "Suspend $name?",
            message = if (kind == PartnerSheet.Reject) {
                "They aren't listed for customers. You can still approve them later."
            } else {
                "They leave customer search and are signed out of the partner app. Jobs already booked stay with them: reassign those from each booking."
            },
            confirmLabel = if (kind == PartnerSheet.Reject) "Reject" else "Suspend",
            onConfirm = model::confirm,
            onDismiss = model::close,
            busy = sheet.busy,
            error = sheet.error,
            destructive = true,
        ) {
            AppTextField(sheet.reason, model::setReason, label = "Reason", placeholder = "For the activity log")
        }
        PartnerSheet.Edit -> {
            val form by model.form.collectAsState()
            FormSheet(
                title = "Edit $name's details",
                message = "Services, prices and hours are theirs to change in the partner app.",
                confirmLabel = "Save",
                onConfirm = model::confirm,
                onDismiss = model::close,
                busy = sheet.busy,
                error = sheet.error,
            ) {
                AppTextField(form.name, { v -> model.editForm { it.copy(name = v) } }, label = "Name", kind = FieldKind.Name)
                SearchableChoice(
                    choices = Cities.all.map { Choice(it.id, it.name, it.aliases + it.state) },
                    selectedId = form.cityId,
                    onPick = { c -> model.editForm { it.copy(cityId = c.id) } },
                    placeholder = "Search cities",
                    empty = "Not a city we serve.",
                )
                AppTextField(form.area, { v -> model.editForm { it.copy(area = v) } }, label = "Area", help = "The neighbourhood they live in.")
                AppTextField(form.languages, { v -> model.editForm { it.copy(languages = v) } }, label = "Languages", help = "Separate them with commas.")
                AppTextField(form.experience, { v -> model.editForm { it.copy(experience = v) } }, label = "Years of experience", kind = FieldKind.Number)
                AppTextField(form.bio, { v -> model.editForm { it.copy(bio = v) } }, label = "About them", help = "Customers read this before booking.")
            }
        }
        PartnerSheet.Delete -> {
            val check by model.deletion.collectAsState()
            DeleteSheet(
                title = "Delete $name's profile?",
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

/** Shared by professionals and customers: what deleting does, what blocks it, and a reason. */
@Composable
internal fun DeleteSheet(
    title: String,
    check: Load<com.maidondemand.core.model.DeletionCheck>,
    reason: String,
    onReason: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    busy: Boolean,
    error: String?,
) {
    val ready = check.valueOrNull
    FormSheet(
        title = title,
        message = "This can't be undone.",
        confirmLabel = "Delete",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        busy = busy,
        error = error ?: (check as? Load.Failed)?.message,
        destructive = true,
        confirmEnabled = ready?.allowed == true,
    ) {
        when {
            check is Load.Loading -> LoadingState(label = "Checking what's still open")
            ready != null -> {
                ready.blockers.forEach { Notice(title = "Sort this out first", message = it, tone = Tone.Negative) }
                Caption("Removed")
                ready.removed.forEach { BulletLine(it) }
                Caption("Kept")
                ready.kept.forEach { BulletLine(it) }
                if (ready.allowed) AppTextField(reason, onReason, label = "Reason", placeholder = "For the activity log")
            }
        }
    }
}
