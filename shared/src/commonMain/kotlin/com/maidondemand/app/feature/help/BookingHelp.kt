package com.maidondemand.app.feature.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.format.money
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.support.BookingSupport
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.SupportKind
import com.maidondemand.design.components.ActionRow
import com.maidondemand.design.components.ActivityRow
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.ButtonPair
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.TimeZone

/**
 * On a booking: its reports and where each stands, and "Report a problem" while a visit can still be reported. Shows
 * nothing while loading, on a failure or when there is nothing to show, so the booking itself stays the page.
 */
@Composable
fun BookingHelpSection(viewModel: BookingHelpViewModel, zone: TimeZone) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val support = state.support.valueOrNull ?: return

    if (state.choosing) Chooser(viewModel, support, zone)
    val draft = state.draft
    val visit = state.visit
    if (draft != null && visit != null) ReportSheet(viewModel, state, support, zone)

    state.sent?.let { sent ->
        val refunded = sent.status == CaseStatus.RESOLVED
        Notice(
            t["support.sent.title"],
            if (refunded) SupportWords.caseStatus(t, sent) else t["support.sent.review"],
            if (refunded) Tone.Positive else Tone.Info,
        )
    }
    if (support.cases.isEmpty() && support.visits.isEmpty()) return
    SectionTitle(t["support.title"])
    SurfaceCard {
        support.cases.forEachIndexed { i, case ->
            if (i > 0) Hairline()
            ActivityRow(
                title = t["support.kind.${case.kind.name}"],
                detail = SupportWords.caseStatus(t, case),
                time = SupportWords.day(case.openedAt, zone),
                tone = SupportWords.caseTone(case),
            )
        }
        if (state.canReport) {
            if (support.cases.isNotEmpty()) Hairline()
            NavRow(
                t["support.report"],
                viewModel::choose,
                AppIcons.Help,
                detail = t("support.report.detail", "hours" to support.policy.reportHours),
            )
        }
    }
}

/** What went wrong, for each visit that can be reported now. */
@Composable
private fun Chooser(viewModel: BookingHelpViewModel, support: BookingSupport, zone: TimeZone) {
    val t = words()
    AppBottomSheet(onDismiss = viewModel::closeChooser, title = t["support.choose.title"]) { dismiss ->
        support.visits.forEach { visit ->
            if (support.visits.size > 1) Caption(SupportWords.at(t, visit.start, zone))
            visit.options.forEach { kind ->
                ActionRow(
                    title = t["support.kind.${kind.name}"],
                    subtitle = if (kind.instant && support.instantRefunds) t["support.instant"] else t["support.review"],
                    onClick = { dismiss { viewModel.start(visit, kind) } },
                )
            }
        }
    }
}

/** The report itself: what happened, the damage claimed, where an instant refund goes. */
@Composable
private fun ReportSheet(viewModel: BookingHelpViewModel, state: BookingHelpUiState, support: BookingSupport, zone: TimeZone) {
    val t = words()
    val draft = state.draft ?: return
    val visit = state.visit ?: return
    val cover = money(support.policy.damageCoverPaise)
    AppBottomSheet(
        onDismiss = viewModel::close,
        title = t["support.kind.${draft.kind.name}"],
        message = t["support.kind.${draft.kind.name}.detail"],
    ) { dismiss ->
        Caption(t("support.sheet.visit", "service" to visit.title, "when" to SupportWords.at(t, visit.start, zone)))
        if (draft.kind.needsDescription) {
            AppTextField(
                value = draft.description,
                onValueChange = viewModel::describe,
                label = t["support.description"],
                placeholder = t["support.description.placeholder"],
                error = state.fieldErrors["description"],
                enabled = !state.sending,
                imeAction = ImeAction.Default,
            )
        }
        if (draft.kind == SupportKind.DAMAGE) {
            AppTextField(
                value = state.claim,
                onValueChange = viewModel::claim,
                label = t["support.claim"],
                kind = FieldKind.Number,
                prefix = "₹",
                help = t("support.claim.help", "amount" to cover),
                error = state.fieldErrors["claimAmount"],
                enabled = !state.sending,
                imeAction = ImeAction.Done,
            )
        }
        if (draft.kind.instant && support.instantRefunds) {
            Caption(t["support.refundTo"])
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SelectableCard(
                    title = t["support.refundTo.BALANCE"],
                    subtitle = t["support.refundTo.BALANCE.detail"],
                    selected = draft.refundTo == RefundTo.BALANCE,
                    onClick = { viewModel.refundTo(RefundTo.BALANCE) },
                    enabled = !state.sending,
                    icon = AppIcons.Wallet,
                )
                SelectableCard(
                    title = t["support.refundTo.ORIGINAL"],
                    subtitle = t("support.refundTo.ORIGINAL.detail", "days" to support.policy.refundDays),
                    selected = draft.refundTo == RefundTo.ORIGINAL,
                    onClick = { viewModel.refundTo(RefundTo.ORIGINAL) },
                    enabled = !state.sending,
                    icon = AppIcons.History,
                )
            }
        }
        state.error?.let { Notice(t["support.failed"], it, Tone.Negative) }
        ButtonPair(
            primaryLabel = if (state.sending) t["support.sending"] else t["support.send"],
            onPrimary = {
                viewModel.send(t["support.description.short"], t("support.claim.invalid", "amount" to cover))
            },
            secondaryLabel = t["common.cancel"],
            onSecondary = { dismiss {} },
            secondaryEnabled = !state.sending,
            busy = state.sending,
        )
    }
}
