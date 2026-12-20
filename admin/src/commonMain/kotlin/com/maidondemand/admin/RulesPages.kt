package com.maidondemand.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import com.maidondemand.core.admin.RuleVersion
import com.maidondemand.core.admin.Rules
import com.maidondemand.core.format.money
import com.maidondemand.core.format.rupees
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

/**
 * Prices and rules. With no [version], the newest version with an Edit button on each group, and every version
 * below it; with one, that version to read.
 */
@Composable
internal fun RulesPage(api: AdminApi, navigator: Navigator, clock: AppClock, version: Int?) {
    val scope = rememberCoroutineScope()
    val model = remember { RulesModel(api, scope, clock) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    val mayChange = canChange(AdminArea.RULES)
    val overview = data.valueOrNull
    val shown = overview?.let { o -> if (version == null) o.newest else o.versions.firstOrNull { it.version == version } }
    PageHeader(
        if (version == null) "Prices and rules" else "Version $version",
        subtitle = if (version == null) {
            "Each change is published as a new version. A booking keeps the version it was sold under."
        } else {
            shown?.let { RulesText.status(it, overview).first }
        },
        onBack = if (version == null) null else navigator::back,
    ) { RefreshButton(model::refresh) }
    PageBody {
        DoneNotice(notice, model::dismissNotice)
        Loaded(data, model::refresh) { o ->
            if (shown == null) {
                BodyText("There's no version $version.")
                return@Loaded
            }
            if (version == null) {
                o.scheduled?.let { next ->
                    Notice(
                        title = "Version ${next.version} starts ${Labels.dateTime(next.effectiveFrom)}",
                        message = "Version ${o.inForce?.version} is in force until then. A change you make now builds on version ${next.version}.",
                        tone = Tone.Info,
                    )
                }
            } else {
                SurfaceCard {
                    InfoRow("Starts", RulesText.starts(shown), labelWidth = WIDE_LABEL)
                    InfoRow("Published", RulesText.published(shown), labelWidth = WIDE_LABEL)
                    InfoRow("What changed", shown.note.ifBlank { "–" }, labelWidth = WIDE_LABEL)
                }
            }
            RuleCards(shown.rules, onEdit = if (version == null && mayChange) model::open else null)
            if (version == null) {
                SectionTitle("Versions")
                DataTable(
                    columns = listOf(TableColumn("Version", 2.4f), TableColumn("Starts", 1.3f), TableColumn("Published", 1.3f), TableColumn("Status", 1f)),
                    rows = o.versions.map { v ->
                        val (status, tone) = RulesText.status(v, o)
                        listOf(
                            TableCell("Version ${v.version}", v.note.ifBlank { null }),
                            TableCell(RulesText.starts(v)),
                            TableCell(RulesText.published(v)),
                            TableCell(status, tone = tone),
                        )
                    },
                    empty = "No versions yet.",
                    onRowClick = { index -> navigator.open(Page.RuleVersion(o.versions[index].version)) },
                )
            }
        }
    }
    if (version == null) RulesSheets(model)
}

/** Every group of [rules] in cards, with an Edit button on each when [onEdit] is given. */
@Composable
private fun RuleCards(rules: Rules, onEdit: ((RulesSheet) -> Unit)?) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
            RuleCard(RulesSheet.Prices, onEdit) {
                val p = rules.pricing
                InfoRow("Visit lengths", RulesText.lengths(p.durationsMinutes), labelWidth = WIDE_LABEL)
                InfoRow("GST", "${p.gstPercent}%, included in every price", labelWidth = WIDE_LABEL)
                InfoRow("Service fee", money(p.serviceFeePaise) + " a booking", labelWidth = WIDE_LABEL)
                InfoRow("Suggested tips", p.tipOptionsRupees.joinToString(", ") { rupees(it) }.ifEmpty { "None" }, labelWidth = WIDE_LABEL)
                InfoRow("Largest tip", rupees(p.maxTipRupees), labelWidth = WIDE_LABEL)
                InfoRow(
                    "Boost",
                    if (p.boostRupees == 0) "Off" else rupees(p.boostRupees) + ", all to the professional",
                    labelWidth = WIDE_LABEL,
                )
                Caption("A boost reaches professionals outside their usual hours when no one else is free.")
            }
            RuleCard(RulesSheet.Surcharges, onEdit) {
                if (rules.pricing.surcharges.isEmpty()) BodyText("None: every time costs the same.")
                rules.pricing.surcharges.forEach { s ->
                    InfoRow(s.label, RulesText.surcharge(s), labelWidth = WIDE_LABEL)
                }
                Caption("When more than one applies, only the largest is charged.")
            }
            RuleCard(RulesSheet.Times, onEdit) {
                val s = rules.slots
                InfoRow("Hours", RulesText.clock(s.firstStart) + " to " + RulesText.clock(s.lastEnd), labelWidth = WIDE_LABEL)
                InfoRow("Visits start", RulesText.every(s.startEveryMinutes), labelWidth = WIDE_LABEL)
                InfoRow("Minimum notice", RulesText.minutes(s.minLeadMinutes), labelWidth = WIDE_LABEL)
                InfoRow("Booking opens", if (s.daysAhead == 1) "Today only" else "${s.daysAhead} days ahead", labelWidth = WIDE_LABEL)
                InfoRow("Arrival window", RulesText.minutes(s.arrivalWindowMinutes) + " after the chosen time", labelWidth = WIDE_LABEL)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
            RuleCard(RulesSheet.Refunds, onEdit) {
                RulesText.refunds(rules.refunds).forEach { (notice, refund) -> InfoRow(notice, refund, labelWidth = WIDE_LABEL) }
                Caption("Tips and boosts are always refunded in full.")
            }
            RuleCard(RulesSheet.Professionals, onEdit) {
                InfoRow("Commission", "${rules.partner.commissionPercent}% of each visit", labelWidth = WIDE_LABEL)
                InfoRow("Time to accept", RulesText.minutes(rules.partner.acceptWithinMinutes), labelWidth = WIDE_LABEL)
                Caption("Tips and boosts are never commissioned. A booking not accepted in time is offered to the next professional.")
            }
            RuleCard(RulesSheet.Money, onEdit) {
                val m = rules.money
                InfoRow("Suggested top-ups", m.topUpOptions.joinToString(", ") { rupees(it) }.ifEmpty { "None" }, labelWidth = WIDE_LABEL)
                InfoRow("Top-ups", rupees(m.minTopUp) + " to " + rupees(m.maxTopUp), labelWidth = WIDE_LABEL)
                InfoRow(
                    "Top-up bonus",
                    if (m.topUpBonusPercent == 0) "None" else "${m.topUpBonusPercent}% on ${rupees(m.bonusMinTopUp)} or more, lasts ${RulesText.days(m.bonusExpiryDays)}",
                    labelWidth = WIDE_LABEL,
                )
                InfoRow("Bonus can pay", "Up to ${m.bonusMaxSharePercent}% of a payment", labelWidth = WIDE_LABEL)
                InfoRow(
                    "Referrals",
                    "${rupees(m.referrerReward)} to the customer who refers, ${rupees(m.refereeReward)} to their friend, lasts ${RulesText.days(m.referralExpiryDays)}",
                    labelWidth = WIDE_LABEL,
                )
            }
            RuleCard(RulesSheet.Pass, onEdit) {
                val p = rules.pass
                InfoRow("On sale", if (p.onSale) "Yes" else "No: passes already bought keep working", labelWidth = WIDE_LABEL)
                InfoRow("Price", rupees(p.priceRupees), labelWidth = WIDE_LABEL)
                InfoRow("Covers", "The services of ${p.visits} visits of up to ${RulesText.minutes(p.maxMinutes)}", labelWidth = WIDE_LABEL)
                InfoRow("Lasts", RulesText.days(p.validityDays) + " from buying", labelWidth = WIDE_LABEL)
                Caption("Customers still pay the fee, GST, tips and boosts. The platform pays the professional for the services.")
            }
        }
    }
}

@Composable
private fun RuleCard(kind: RulesSheet, onEdit: ((RulesSheet) -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    SurfaceCard {
        SectionTitle(kind.title) {
            onEdit?.let { edit -> SmallButton("Edit", onClick = { edit(kind) }, icon = AppIcons.Edit) }
        }
        content()
    }
}

// ---- Editing --------------------------------------------------------------------------------------------------

@Composable
private fun RulesSheets(model: RulesModel) {
    val sheet by model.sheet.collectAsState()
    val kind = sheet.kind ?: return
    val form by model.form.collectAsState()
    val next = (model.data.collectAsState().value.valueOrNull?.newest?.version ?: 0) + 1
    val edit = model::edit
    FormSheet(
        title = kind.action,
        message = "Publishes version $next. Bookings already made keep the rules they were sold under.",
        confirmLabel = "Publish",
        onConfirm = model::confirm,
        onDismiss = model::close,
        busy = sheet.busy,
        error = sheet.error,
    ) {
        when (kind) {
            RulesSheet.Prices -> PricesForm(form, edit)
            RulesSheet.Surcharges -> SurchargesForm(form, edit)
            RulesSheet.Times -> TimesForm(form, edit)
            RulesSheet.Refunds -> RefundsForm(form, edit)
            RulesSheet.Professionals -> {
                AppTextField(form.commission, { v -> edit { it.copy(commission = v) } }, label = "Commission (%)", kind = FieldKind.Number, help = "The platform's share of each visit.")
                AppTextField(form.acceptWithin, { v -> edit { it.copy(acceptWithin = v) } }, label = "Time to accept (minutes)", kind = FieldKind.Number, help = "Then the booking is offered to the next professional.")
            }
            RulesSheet.Money -> MoneyForm(form, edit)
            RulesSheet.Pass -> PassForm(form, edit)
        }
        Caption("Starts")
        ChipGroup {
            ChoiceChip("Now", selected = form.startDay == null, onClick = { edit { it.copy(startDay = null) } })
            model.startDays().forEach { day ->
                ChoiceChip(IstFormat.date(day), selected = form.startDay == day, onClick = { edit { it.copy(startDay = day) } })
            }
        }
        AppTextField(form.note, { v -> edit { it.copy(note = v.take(280)) } }, label = "What changed and why", placeholder = "For the version history")
    }
}

private typealias Edit = ((RulesForm) -> RulesForm) -> Unit

@Composable
private fun PassForm(form: RulesForm, edit: Edit) {
    ToggleRow(
        "On sale",
        if (form.passOnSale) "Customers can buy it." else "Not sold. Passes already bought keep working.",
        form.passOnSale,
        { on -> edit { it.copy(passOnSale = on) } },
    )
    FieldPair(
        { AppTextField(form.passPrice, { v -> edit { it.copy(passPrice = v) } }, label = "Price", prefix = "₹ ", kind = FieldKind.Number) },
        { AppTextField(form.passVisits, { v -> edit { it.copy(passVisits = v) } }, label = "Visits it covers", kind = FieldKind.Number) },
    )
    AppTextField(form.passDays, { v -> edit { it.copy(passDays = v) } }, label = "Lasts (days)", kind = FieldKind.Number, help = "From when it's bought.")
    Caption("Longest visit it covers")
    ChipGroup {
        RulesForm.PASS_MINUTES.forEach { minutes ->
            ChoiceChip(RulesText.minutes(minutes), selected = form.passMinutes == minutes, onClick = { edit { it.copy(passMinutes = minutes) } })
        }
    }
    Caption("A change applies to passes bought from then on. Passes already bought keep their terms.")
}

@Composable
private fun PricesForm(form: RulesForm, edit: Edit) {
    Caption("Visit lengths customers can choose")
    ChipGroup {
        RulesForm.LENGTHS.forEach { minutes ->
            ChoiceChip(RulesText.minutes(minutes), selected = minutes in form.lengths, onClick = {
                edit { it.copy(lengths = if (minutes in it.lengths) it.lengths - minutes else it.lengths + minutes) }
            })
        }
    }
    FieldPair(
        { AppTextField(form.serviceFee, { v -> edit { it.copy(serviceFee = v) } }, label = "Service fee", prefix = "₹ ", help = "On every booking.") },
        { AppTextField(form.gst, { v -> edit { it.copy(gst = v) } }, label = "GST (%)", kind = FieldKind.Number, help = "Included in every price.") },
    )
    FieldPair(
        { AppTextField(form.tips, { v -> edit { it.copy(tips = v) } }, label = "Suggested tips", help = "Rupees, separated by commas.") },
        { AppTextField(form.maxTip, { v -> edit { it.copy(maxTip = v) } }, label = "Largest tip", prefix = "₹ ", kind = FieldKind.Number) },
    )
    AppTextField(
        form.boost, { v -> edit { it.copy(boost = v) } }, label = "Boost", prefix = "₹ ", kind = FieldKind.Number,
        help = "All of it goes to the professional. 0 turns boosts off.",
    )
}

@Composable
private fun SurchargesForm(form: RulesForm, edit: Edit) {
    if (form.surcharges.isEmpty()) BodyText("No busy-time charges: every time costs the same.")
    form.surcharges.forEachIndexed { i, s ->
        SectionTitle("Charge ${i + 1}") {
            SmallButton("Remove", onClick = { edit { f -> f.copy(surcharges = f.surcharges.filterIndexed { j, _ -> j != i }) } }, icon = AppIcons.Remove)
        }
        AppTextField(s.label, { v -> edit { it.withSurcharge(i) { c -> c.copy(label = v) } } }, label = "Name customers see", placeholder = "Weekend morning")
        ChipGroup {
            DayOfWeek.entries.forEach { day ->
                ChoiceChip(IstFormat.dayShort(day), selected = day in s.days, onClick = {
                    edit { it.withSurcharge(i) { c -> c.copy(days = if (day in c.days) c.days - day else c.days + day) } }
                })
            }
        }
        Caption(if (s.days.isEmpty()) "No days chosen: every day." else "Only on the days chosen.")
        FieldPair(
            { AppTextField(s.from, { v -> edit { it.withSurcharge(i) { c -> c.copy(from = v) } } }, label = "From", help = "24-hour, like 08:00.") },
            { AppTextField(s.until, { v -> edit { it.withSurcharge(i) { c -> c.copy(until = v) } } }, label = "Until", help = "Starts from here on aren't charged.") },
        )
        AppTextField(s.amount, { v -> edit { it.withSurcharge(i) { c -> c.copy(amount = v) } } }, label = "Amount", prefix = "₹ ", help = "GST included.")
    }
    SmallButton("Add a charge", onClick = { edit { it.copy(surcharges = it.surcharges + SurchargeForm()) } }, icon = AppIcons.Add)
}

@Composable
private fun TimesForm(form: RulesForm, edit: Edit) {
    FieldPair(
        { AppTextField(form.firstStart, { v -> edit { it.copy(firstStart = v) } }, label = "First visit starts", help = "24-hour, like 07:00.") },
        { AppTextField(form.lastEnd, { v -> edit { it.copy(lastEnd = v) } }, label = "Last visit ends by", help = "24-hour, like 21:00.") },
    )
    Caption("Visits start")
    ChipGroup {
        RulesForm.START_EVERY.forEach { minutes ->
            ChoiceChip(RulesText.every(minutes), selected = form.startEvery == minutes, onClick = { edit { it.copy(startEvery = minutes) } })
        }
    }
    FieldPair(
        { AppTextField(form.minLead, { v -> edit { it.copy(minLead = v) } }, label = "Minimum notice (minutes)", kind = FieldKind.Number) },
        { AppTextField(form.daysAhead, { v -> edit { it.copy(daysAhead = v) } }, label = "Days bookable ahead", kind = FieldKind.Number) },
    )
    AppTextField(
        form.arrival, { v -> edit { it.copy(arrival = v) } }, label = "Arrival window (minutes)", kind = FieldKind.Number,
        help = "How long after the chosen time the professional may arrive.",
    )
}

@Composable
private fun RefundsForm(form: RulesForm, edit: Edit) {
    form.tiers.forEachIndexed { i, t ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            AppTextField(t.hours, { v -> edit { it.withTier(i) { c -> c.copy(hours = v) } } }, label = "Hours before", kind = FieldKind.Number, modifier = Modifier.weight(1f))
            AppTextField(t.percent, { v -> edit { it.withTier(i) { c -> c.copy(percent = v) } } }, label = "Refund (%)", kind = FieldKind.Number, modifier = Modifier.weight(1f))
            SmallButton("Remove", onClick = { edit { f -> f.copy(tiers = f.tiers.filterIndexed { j, _ -> j != i }) } }, icon = AppIcons.Remove)
        }
    }
    SmallButton("Add a tier", onClick = { edit { it.copy(tiers = it.tiers + TierForm()) } }, icon = AppIcons.Add)
    Caption("With less notice than every tier, nothing is refunded. Less notice can't refund more. Tips and boosts are always refunded.")
}

@Composable
private fun MoneyForm(form: RulesForm, edit: Edit) {
    AppTextField(form.topUps, { v -> edit { it.copy(topUps = v) } }, label = "Suggested top-ups", help = "Rupees, separated by commas.")
    FieldPair(
        { AppTextField(form.minTopUp, { v -> edit { it.copy(minTopUp = v) } }, label = "Smallest top-up", prefix = "₹ ", kind = FieldKind.Number) },
        { AppTextField(form.maxTopUp, { v -> edit { it.copy(maxTopUp = v) } }, label = "Largest top-up", prefix = "₹ ", kind = FieldKind.Number) },
    )
    FieldPair(
        { AppTextField(form.bonusPercent, { v -> edit { it.copy(bonusPercent = v) } }, label = "Top-up bonus (%)", kind = FieldKind.Number) },
        { AppTextField(form.bonusFrom, { v -> edit { it.copy(bonusFrom = v) } }, label = "On top-ups from", prefix = "₹ ", kind = FieldKind.Number) },
    )
    FieldPair(
        { AppTextField(form.bonusDays, { v -> edit { it.copy(bonusDays = v) } }, label = "Bonus lasts (days)", kind = FieldKind.Number) },
        { AppTextField(form.bonusShare, { v -> edit { it.copy(bonusShare = v) } }, label = "Bonus can pay up to (%)", kind = FieldKind.Number) },
    )
    FieldPair(
        { AppTextField(form.referrer, { v -> edit { it.copy(referrer = v) } }, label = "Reward for referring", prefix = "₹ ", kind = FieldKind.Number) },
        { AppTextField(form.referee, { v -> edit { it.copy(referee = v) } }, label = "Reward for the friend", prefix = "₹ ", kind = FieldKind.Number) },
    )
    AppTextField(form.referralDays, { v -> edit { it.copy(referralDays = v) } }, label = "Referral rewards last (days)", kind = FieldKind.Number)
}

/** Two fields side by side. */
@Composable
internal fun FieldPair(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Column(Modifier.weight(1f)) { left() }
        Column(Modifier.weight(1f)) { right() }
    }
}

// ---- Words ----------------------------------------------------------------------------------------------------

/** The rules in words, for the cards and the versions table. */
internal object RulesText {
    fun minutes(n: Int): String = when {
        n % 60 == 0 && n >= 60 -> if (n == 60) "1 hour" else "${n / 60} hours"
        n > 60 -> "${n / 60} h ${n % 60} min"
        else -> "$n min"
    }

    fun days(n: Int) = if (n == 1) "1 day" else "$n days"

    fun every(minutes: Int) = if (minutes == 60) "Every hour" else "Every $minutes minutes"

    fun clock(time: LocalTime) = IstFormat.clock(time.hour, time.minute)

    fun lengths(all: List<Int>) = all.joinToString(", ") { minutes(it) }

    /** "Sat, Sun, 8:00 AM to 11:00 AM: +₹20". */
    fun surcharge(s: Rules.Surcharge): String {
        val days = if (s.days.isEmpty() || s.days.size == 7) "Every day" else s.days.sortedBy { it.ordinal }.joinToString(", ") { IstFormat.dayShort(it) }
        return "$days, ${clock(s.from)} to ${clock(s.until)}: +${money(s.amountPaise)}"
    }

    /** Each tier as (notice, refund), then what less notice gets. */
    fun refunds(tiers: List<Rules.RefundTier>): List<Pair<String, String>> {
        if (tiers.isEmpty()) return listOf("Any notice" to "No refund")
        val rows = tiers.map { t ->
            (if (t.hoursBefore == 0) "Until the visit starts" else "${minutes(t.hoursBefore * 60)} or more before") to "${t.refundPercent}% refund"
        }
        return if (tiers.last().hoursBefore == 0) rows else rows + ("Less notice" to "No refund")
    }

    fun starts(v: RuleVersion) = if (v.effectiveFrom.epochSeconds == 0L) "From the start" else Labels.dateTime(v.effectiveFrom)

    fun published(v: RuleVersion) = if (v.createdBy == "system") "With the service" else Labels.dateTime(v.createdAt)

    /** In force, starting later, or replaced by a newer version. */
    fun status(v: RuleVersion, overview: RulesOverview?): Pair<String, Tone> = when {
        overview == null -> "" to Tone.Neutral
        v.version == overview.inForce?.version -> "In force" to Tone.Positive
        v.version > (overview.inForce?.version ?: 0) -> "Starts later" to Tone.Info
        else -> "Replaced" to Tone.Neutral
    }
}
