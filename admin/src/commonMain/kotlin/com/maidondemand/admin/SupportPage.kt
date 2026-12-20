package com.maidondemand.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminSupportCase
import com.maidondemand.core.format.money
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.SupportKind
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.Tone

/**
 * Support: customers' reports about their visits. Instant refunds (a professional who didn't arrive, different or
 * unfinished work) settle themselves and show here for the record; complaints and damage claims wait for a decision.
 */
@Composable
internal fun SupportPage(api: AdminApi, navigator: Navigator, status: CaseStatus?) {
    val scope = rememberCoroutineScope()
    val model = remember(status) { SupportModel(api, scope, status) }
    LaunchedEffect(model) { model.refresh() }
    val data by model.data.collectAsState()
    val notice by model.notice.collectAsState()
    PageHeader("Support", subtitle = "Reports about visits: refunds, complaints and damage claims. Every decision is in the activity log.") {
        RefreshButton(model::refresh)
    }
    PageBody {
        ChipGroup {
            listOf(CaseStatus.OPEN, CaseStatus.RESOLVED, CaseStatus.REJECTED, null).forEach { s ->
                ChoiceChip(SupportText.status(s), status == s, { navigator.open(Page.Support(s)) })
            }
        }
        DoneNotice(notice, model::dismissNotice)
        Loaded(data, model::refresh) { cases ->
            DataTable(
                columns = listOf(
                    TableColumn("Report", 2.2f),
                    TableColumn("Customer", 1.4f),
                    TableColumn("Visit", 1.6f),
                    TableColumn("Amount", 1f),
                    TableColumn("Status", 1.4f),
                ),
                rows = cases.map { c ->
                    listOf(
                        TableCell(SupportText.kind(c.case.kind), c.case.description.ifBlank { null }?.take(80)),
                        TableCell(c.customerName ?: "–", Labels.mobile(c.customerMobile)),
                        TableCell(c.case.title, c.case.visitStart?.let(Labels::dateTime)),
                        TableCell(money(c.case.claimPaise ?: c.paidPaise), if (c.case.claimPaise != null) "Claimed" else "Paid"),
                        statusCell(c),
                    )
                },
                empty = when (status) {
                    CaseStatus.OPEN -> "No reports waiting. Instant refunds settle themselves."
                    else -> "No reports here."
                },
                onRowClick = { index -> model.open(cases[index].case.id) },
            )
        }
    }
    DecisionSheet(model)
}

private fun statusCell(c: AdminSupportCase): TableCell = when (c.case.status) {
    CaseStatus.OPEN -> TableCell("Open", "Since " + Labels.dateTime(c.case.openedAt), tone = Tone.Warning)
    CaseStatus.RESOLVED -> TableCell("Settled", SupportText.result(c), tone = Tone.Positive)
    CaseStatus.REJECTED -> TableCell("Turned down", c.case.resolution?.note, tone = Tone.Neutral)
}

@Composable
private fun DecisionSheet(model: SupportModel) {
    val sheet by model.sheet.collectAsState()
    if (!sheet.open) return
    val c = model.opened() ?: return
    val form by model.form.collectAsState()
    val edit = model::edit
    val open = c.case.status == CaseStatus.OPEN
    FormSheet(
        title = SupportText.kind(c.case.kind),
        message = if (open) "Settle it in one step. The customer sees the decision and the note in Help and on the booking." else SupportText.result(c),
        confirmLabel = if (open) "Settle" else "Close",
        onConfirm = if (open) model::confirm else model::close,
        onDismiss = model::close,
        busy = sheet.busy,
        error = sheet.error,
        dismissLabel = if (open) "Cancel" else "Back",
    ) {
        InfoRow("Customer", (c.customerName ?: "–") + ", " + Labels.mobile(c.customerMobile))
        InfoRow("Visit", c.case.title + (c.case.visitStart?.let { ", " + Labels.dateTime(it) }.orEmpty()))
        InfoRow("Professional", c.professionalName ?: "–")
        InfoRow("Reported", Labels.dateTime(c.case.openedAt))
        if (c.case.description.isNotBlank()) InfoRow("They said", c.case.description)
        c.case.claimPaise?.let { InfoRow("Claimed", money(it)) }
        InfoRow("Paid", money(c.paidPaise))
        InfoRow("Refundable", if (c.refundablePaise > 0) money(c.refundablePaise) else "Already refunded")
        if (c.case.kind == SupportKind.DAMAGE) InfoRow("Cover left", money(c.damageLeftPaise))
        c.case.resolution?.note?.let { InfoRow("Note", it) }
        // What the home looked like before and after, with where and when each photo was taken.
        Caption("Visit photos")
        VisitPhotosPanel(c.photos)
        if (!open) return@FormSheet

        Caption("Settle with")
        ChipGroup {
            DecisionForm.options(c).forEach { o ->
                ChoiceChip(SupportText.outcome(o), form.outcome == o, { edit { it.copy(outcome = o, amount = "") } })
            }
        }
        when (form.outcome) {
            CaseOutcome.REFUND -> {
                AppTextField(
                    form.amount, { v -> edit { it.copy(amount = v.filter(Char::isDigit).take(6)) } },
                    label = "Amount", prefix = "₹ ", kind = FieldKind.Number,
                    help = "Leave empty to refund ${money(c.refundablePaise)} in full. A part refund is less.",
                )
                Caption("Refund to")
                ChipGroup {
                    ChoiceChip("Where they asked", form.refundTo == null, { edit { it.copy(refundTo = null) } })
                    ChoiceChip("How they paid", form.refundTo == RefundTo.ORIGINAL, { edit { it.copy(refundTo = RefundTo.ORIGINAL) } })
                    ChoiceChip("Money", form.refundTo == RefundTo.BALANCE, { edit { it.copy(refundTo = RefundTo.BALANCE) } })
                }
                BodyText("A refund comes out of the professional's pay for the visit.", small = true)
            }
            CaseOutcome.CREDITS -> {
                AppTextField(
                    form.amount, { v -> edit { it.copy(amount = v.filter(Char::isDigit).take(6)) } },
                    label = "Credits", prefix = "₹ ", kind = FieldKind.Number,
                    help = "Added to the customer's Money. The professional's pay is not touched.",
                )
            }
            CaseOutcome.REPEAT_VISIT -> BodyText(
                "${money(c.visitValuePaise)}, the visit's full value, goes into the customer's Money to book the visit again.",
                small = true,
            )
            CaseOutcome.DAMAGE_COVER -> AppTextField(
                form.amount, { v -> edit { it.copy(amount = v.filter(Char::isDigit).take(6)) } },
                label = "Cover to pay", prefix = "₹ ", kind = FieldKind.Number,
                help = "Leave empty to pay the claim, up to the ${money(c.damageLeftPaise)} left. Paid into their Money.",
            )
            CaseOutcome.NONE -> Unit
        }
        AppTextField(
            form.note, { v -> edit { it.copy(note = v.take(300)) } },
            label = if (form.outcome == CaseOutcome.NONE) "Why, for the customer" else "Note for the customer",
            help = if (form.outcome == CaseOutcome.NONE) "Needed. They see it with the decision." else "Optional. They see it with the decision.",
        )
    }
}
