package com.maidondemand.partner.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.core.format.rupees
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.partner.WorkSchedule
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.ActionBar
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.ScrollingRow
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.StepPager
import com.maidondemand.design.components.StepProgress
import com.maidondemand.design.components.Stepper
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TextAction
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import com.maidondemand.partner.AvailabilityPage
import com.maidondemand.partner.AvailabilityViewModel
import com.maidondemand.partner.ScheduleStep
import com.maidondemand.partner.backLeaves
import com.maidondemand.partner.canGoBack
import com.maidondemand.partner.offerSummary
import com.maidondemand.partner.daysSummary
import com.maidondemand.partner.hourText
import com.maidondemand.partner.hoursSummary
import com.maidondemand.partner.servicesSummary
import com.maidondemand.partner.step
import kotlinx.datetime.DayOfWeek

private const val PRICE_STEP = 25
internal const val NEW_SERVICE_PRICE = 399

/**
 * Availability. Once set up, a short summary: working days, hours, what's offered and prices, each opening the
 * steps at its own, and the boost switch. The first time (no days or no services yet) it walks through all four
 * steps instead.
 */
@Composable
fun AvailabilityScreen(viewModel: AvailabilityViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val schedule = state.schedule
    val step = state.page.step

    if (schedule != null && step != null) {
        ScheduleStepPage(
            step = step,
            schedule = schedule,
            setup = state.page is AvailabilityPage.Setup,
            onBack = if (state.page.canGoBack) viewModel::back else null,
            backLeaves = state.page.backLeaves,
            onNext = viewModel::next,
            onSaveNow = if (state.page is AvailabilityPage.Edit && state.changed) viewModel::saveNow else null,
            busy = state.saving,
            error = state.error,
            onToggleDay = viewModel::toggleDay,
            onFrom = viewModel::setFrom,
            onTo = viewModel::setTo,
            onToggleService = { viewModel.toggleService(it, NEW_SERVICE_PRICE) },
            onChangePrice = viewModel::changePrice,
        )
        return
    }

    AppScaffold(topBar = { AppTopBar("Availability") }) { padding ->
        PullToRefresh(state.refreshing, onRefresh = viewModel::pull, modifier = Modifier.fillMaxSize(), topInset = padding.calculateTopPadding()) {
            when {
                schedule == null && state.error != null ->
                    FailedState(offline = false, message = state.error!!, onRetry = viewModel::load, modifier = Modifier.padding(padding))
                schedule == null -> SummarySkeleton(Modifier.padding(padding.screen()))
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    if (state.changedByTeam) {
                        Notice("Updated by our team", "Our team changed your days, hours or prices. This is what's saved now.", Tone.Info) {
                            TextAction("Dismiss", onClick = viewModel::dismissTeamChange)
                        }
                    }
                    state.message?.let { Notice("Saved", it, Tone.Positive) }
                    state.error?.let { Notice("Couldn't save", it, Tone.Warning) }
                    SurfaceCard {
                        NavRow(ScheduleStep.DAYS.title, { viewModel.open(ScheduleStep.DAYS) }, AppIcons.Calendar, detail = schedule.daysSummary())
                        Hairline()
                        NavRow(ScheduleStep.HOURS.title, { viewModel.open(ScheduleStep.HOURS) }, AppIcons.History, detail = schedule.hoursSummary())
                        Hairline()
                        NavRow(ScheduleStep.SERVICES.title, { viewModel.open(ScheduleStep.SERVICES) }, AppIcons.Work, detail = schedule.offerSummary())
                        Hairline()
                        NavRow(ScheduleStep.PRICES.title, { viewModel.open(ScheduleStep.PRICES) }, AppIcons.Wallet, detail = schedule.servicesSummary())
                    }
                    SurfaceCard {
                        ToggleRow(
                            title = "Boosted visits",
                            subtitle = "When nobody is free in their usual hours, customers can add a boost. Turn this " +
                                "on to be asked outside your hours too. The boost is all yours.",
                            checked = schedule.openToBoosts,
                            onCheckedChange = viewModel::setBoosts,
                            enabled = !state.saving,
                        )
                    }
                    BodyText("Visits are 60 minutes and start on the hour. Bookings you already have stay as they are.", small = true)
                }
            }
        }
    }
}

/** The summary's shape while it loads. */
@Composable
private fun SummarySkeleton(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        Skeleton(Modifier.fillMaxWidth().height(272.dp))
        Skeleton(Modifier.fillMaxWidth().height(96.dp))
    }
}

/**
 * One step of the schedule as a page: "Step 2 of 4" with the step's name, a line on what to do, the step's
 * choices, and Back and Next side by side at the bottom (Save on the last step). Back on the step a summary row
 * opened reads Cancel and leaves without saving; on the first setup step there is only Next. [onSaveNow], on steps
 * opened from the summary once something changed, saves from the top bar without walking the rest. [onBack] also
 * answers the system back gesture. Each step fits a phone, so the page rarely scrolls.
 */
@Composable
internal fun ScheduleStepPage(
    step: ScheduleStep,
    schedule: WorkSchedule,
    setup: Boolean,
    onBack: (() -> Unit)?,
    backLeaves: Boolean,
    onNext: () -> Unit,
    onSaveNow: (() -> Unit)?,
    busy: Boolean,
    error: String?,
    onToggleDay: (DayOfWeek) -> Unit,
    onFrom: (Int) -> Unit,
    onTo: (Int) -> Unit,
    onToggleService: (ServiceType) -> Unit,
    onChangePrice: (ServiceType, Int) -> Unit,
) {
    val last = step == ScheduleStep.entries.last()
    AppScaffold(
        topBar = {
            AppTopBar(if (setup) "Set up your availability" else "Your availability", onBack = onBack) {
                if (onSaveNow != null && !last && !busy) TextAction("Save", onClick = onSaveNow)
            }
        },
        bottomBar = {
            ActionBar(
                if (last) "Save" else "Next",
                onAction = onNext,
                busy = busy,
                above = error?.let { problem -> { Notice("Check this step", problem, Tone.Warning) } },
                secondaryLabel = onBack?.let { if (backLeaves) "Cancel" else "Back" },
                onSecondary = onBack,
            )
        },
    ) { padding ->
        StepPager(step.ordinal, Modifier.fillMaxSize(), onBack = onBack) { shown ->
            val showing = ScheduleStep.entries[shown]
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                StepProgress(showing.ordinal, ScheduleStep.entries.size, label = showing.title)
                SectionTitle(showing.title)
                Caption(showing.hint)
                ScheduleStepContent(showing, schedule, onToggleDay, onFrom, onTo, onToggleService, onChangePrice)
            }
        }
    }
}

/** The choices of one schedule step. The application uses it too. */
@Composable
internal fun ColumnScope.ScheduleStepContent(
    step: ScheduleStep,
    schedule: WorkSchedule,
    onToggleDay: (DayOfWeek) -> Unit,
    onFrom: (Int) -> Unit,
    onTo: (Int) -> Unit,
    onToggleService: (ServiceType) -> Unit,
    onChangePrice: (ServiceType, Int) -> Unit,
) {
    when (step) {
        ScheduleStep.DAYS -> SurfaceCard {
            ChipGroup {
                DayOfWeek.entries.forEach { day ->
                    ChoiceChip(IstFormat.dayShort(day), day in schedule.days, { onToggleDay(day) })
                }
            }
            Caption(schedule.daysSummary())
        }
        ScheduleStep.HOURS -> SurfaceCard {
            Caption("First visit starts")
            ScrollingRow(Modifier.padding(vertical = Spacing.s), selectedIndex = schedule.fromHour - 6) {
                (6..22).forEach { h -> ChoiceChip(hourText(h), schedule.fromHour == h, { onFrom(h) }, numeric = true) }
            }
            Caption("Last visit ends")
            ScrollingRow(Modifier.padding(top = Spacing.s), selectedIndex = schedule.toHour - 7) {
                (7..23).forEach { h -> ChoiceChip(hourText(h), schedule.toHour == h, { onTo(h) }, numeric = true) }
            }
            Caption(schedule.hoursSummary())
        }
        ScheduleStep.SERVICES -> SurfaceCard {
            ChipGroup {
                ServiceType.entries.forEach { service ->
                    ChoiceChip(service.label, service in schedule.prices, { onToggleService(service) })
                }
            }
        }
        ScheduleStep.PRICES -> {
            val offered = ServiceType.entries.filter { it in schedule.prices }
            if (offered.isEmpty()) {
                Caption("Go back a step and pick at least one service.")
            } else {
                SurfaceCard {
                    offered.forEachIndexed { i, service ->
                        if (i > 0) Hairline()
                        Stepper(
                            rupees(schedule.prices.getValue(service)),
                            onMinus = { onChangePrice(service, -PRICE_STEP) },
                            onPlus = { onChangePrice(service, PRICE_STEP) },
                            label = service.label,
                        )
                    }
                }
                Caption("Prices move in steps of ${rupees(PRICE_STEP)}.")
            }
        }
    }
}
