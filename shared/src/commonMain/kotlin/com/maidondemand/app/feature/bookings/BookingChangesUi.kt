package com.maidondemand.app.feature.bookings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.maidondemand.app.ui.words
import com.maidondemand.core.changes.ChangeTimes
import com.maidondemand.core.changes.ExtensionStatus
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.RecoveryChoice
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.store.Copy
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.ConfirmSheet
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PriceLine
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.SlotChip
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.TimeZone

/**
 * What the customer can do with a booking after making it, shown on the booking page: where the professional is,
 * moving the visit, more time for one under way, and the choice after a visit we couldn't serve. The server decides
 * what is allowed and words the reasons; this only shows them.
 */
@Composable
fun BookingChangesSection(
    viewModel: BookingChangesViewModel,
    state: BookingChangesUiState,
    zone: TimeZone,
    /** The visit tracker shows above, with the professional's progress: don't say it twice. */
    tracked: Boolean = false,
) {
    val t = words()
    val changes = state.ready ?: return
    var confirming by rememberSaveable { mutableStateOf<RecoveryChoice?>(null) }

    state.done?.let { done -> Notice(t["changes.done.${done.name}.title"], t["changes.done.${done.name}.body"], Tone.Positive) }
    if (state.sheet == null) state.error?.let { Notice(t["changes.failed"], it, Tone.Negative) }

    if (!tracked) changes.progress.firstOrNull()?.let { progress ->
        val at = (if (progress.step == ProgressStep.ARRIVED) progress.arrivedAt else progress.onTheWayAt)
            ?.let { t("changes.progress.at", "time" to IstFormat.time(it, zone)) }.orEmpty()
        Notice(progress.label, at, if (progress.step == ProgressStep.ARRIVED) Tone.Positive else Tone.Info)
    }

    changes.recovery?.let { recovery ->
        SurfaceCard {
            SectionTitle(recovery.title)
            BodyText(recovery.message, small = true)
            if (recovery.open) {
                var choice by rememberSaveable { mutableStateOf(RecoveryChoice.NEW_TIME) }
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    recovery.choices.forEach { option ->
                        SelectableCard(
                            title = option.title,
                            subtitle = option.detail,
                            selected = choice == option.choice,
                            onClick = { choice = option.choice },
                            icon = when (option.choice) {
                                RecoveryChoice.NEW_TIME -> AppIcons.Calendar
                                RecoveryChoice.REFUND -> AppIcons.Refresh
                                RecoveryChoice.CREDITS -> AppIcons.Wallet
                            },
                        )
                    }
                }
                AppButton(
                    t["changes.recovery.continue"],
                    onClick = { if (choice == RecoveryChoice.NEW_TIME) viewModel.openNewTime() else confirming = choice },
                    busy = state.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    changes.extension?.let { extension ->
        extension.latest?.let { latest ->
            val tone = when (latest.status) {
                ExtensionStatus.PENDING -> Tone.Info
                ExtensionStatus.ACCEPTED -> Tone.Positive
                ExtensionStatus.DECLINED, ExtensionStatus.LAPSED -> Tone.Warning
            }
            Notice(t["changes.moreTime.status.${latest.status.name}"], latest.label, tone)
        }
        if (extension.allowed) {
            SurfaceCard {
                NavRow(t["changes.moreTime.open"], viewModel::openMoreTime, AppIcons.Add, detail = t["changes.moreTime.detail"])
            }
        }
    }

    changes.reschedule?.let { move ->
        SurfaceCard {
            if (move.allowed) {
                NavRow(t["changes.move.open"], viewModel::openMove, AppIcons.Calendar, detail = t["changes.move.detail"])
            } else {
                SectionTitle(t["changes.move.closed"])
                move.reason?.let { BodyText(it, small = true) }
            }
        }
    }

    confirming?.let { choice ->
        val option = changes.recovery?.choices?.firstOrNull { it.choice == choice }
        ConfirmSheet(
            title = option?.title.orEmpty(),
            message = t["changes.recovery.confirm.${choice.name}"],
            confirmLabel = t["changes.recovery.confirm"],
            onConfirm = { viewModel.choose(choice) },
            dismissLabel = t["changes.recovery.notYet"],
            onDismiss = { confirming = null },
        )
    }

    when (state.sheet) {
        ChangeSheet.MOVE -> MoveSheet(viewModel, state, t)
        ChangeSheet.MORE_TIME -> MoreTimeSheet(viewModel, state, t)
        ChangeSheet.NEW_TIME -> NewTimeSheet(viewModel, state, t)
        null -> Unit
    }
}

@Composable
private fun MoveSheet(viewModel: BookingChangesViewModel, state: BookingChangesUiState, t: Copy) {
    AppBottomSheet(onDismiss = viewModel::closeSheet, title = t["changes.move.title"], message = t["changes.move.message"]) { _ ->
        TimePicker(state.times, state.picked, enabled = !state.inDoubt && !state.busy, onPick = viewModel::pickTime, t = t)
        when (val quote = state.quote) {
            null -> Unit
            Load.Loading -> Skeleton(Modifier.fillMaxWidth().height(48.dp))
            is Load.Failed -> Notice(t["changes.move.quoteFailed"], quote.message, Tone.Warning)
            is Load.Ready -> {
                PriceLine(quote.value.whenLabel, quote.value.differenceLabel, strong = true)
                quote.value.note?.let { BodyText(it, small = true) }
                if (quote.value.payNeeded) PaymentChoice(state, viewModel::chooseMethod, t)
            }
        }
        SheetError(state, t)
        AppButton(
            if (state.inDoubt) t["common.retry"] else t["changes.move.confirm"],
            onClick = viewModel::confirm,
            enabled = state.inDoubt || state.quote is Load.Ready,
            busy = state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MoreTimeSheet(viewModel: BookingChangesViewModel, state: BookingChangesUiState, t: Copy) {
    val options = state.ready?.extension?.options.orEmpty()
    AppBottomSheet(onDismiss = viewModel::closeSheet, title = t["changes.moreTime.title"], message = t["changes.moreTime.message"]) { _ ->
        ChipGroup {
            options.forEach { option ->
                ChoiceChip(option.label, state.minutes == option.minutes, { viewModel.pickMinutes(option.minutes) },
                    enabled = !state.inDoubt && !state.busy)
            }
        }
        PaymentChoice(state, viewModel::chooseMethod, t)
        SheetError(state, t)
        AppButton(
            if (state.inDoubt) t["common.retry"] else t["changes.moreTime.confirm"],
            onClick = viewModel::confirm,
            enabled = state.minutes != null,
            busy = state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun NewTimeSheet(viewModel: BookingChangesViewModel, state: BookingChangesUiState, t: Copy) {
    AppBottomSheet(onDismiss = viewModel::closeSheet, title = t["changes.newTime.title"], message = t["changes.newTime.message"]) { _ ->
        TimePicker(state.times, state.picked, enabled = !state.busy, onPick = viewModel::pickTime, t = t)
        SheetError(state, t)
        AppButton(
            t["changes.newTime.confirm"],
            onClick = viewModel::confirm,
            enabled = state.picked != null,
            busy = state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SheetError(state: BookingChangesUiState, t: Copy) {
    state.error?.let { Notice(if (state.inDoubt) t["changes.inDoubt"] else t["changes.failed"], it, if (state.inDoubt) Tone.Warning else Tone.Negative) }
}

/** UPI, a card or Money, as at checkout. Every payment is simulated. */
@Composable
private fun PaymentChoice(state: BookingChangesUiState, onChoose: (PaymentMethod) -> Unit, t: Copy) {
    Caption(t["cart.payWith"])
    ChipGroup {
        PaymentMethod.entries.forEach { method ->
            ChoiceChip(t["cart.method.${method.name}"], state.method == method, { onChoose(method) }, enabled = !state.inDoubt && !state.busy)
        }
    }
    BodyText(t["cart.demoNote"], small = true)
}

/**
 * The cart's time picker: a day, a part of the day, a time. Only times someone can come are listed, as the server
 * sends them, in the cart's shape.
 */
@Composable
private fun TimePicker(times: Load<ChangeTimes>?, picked: String?, enabled: Boolean, onPick: (String) -> Unit, t: Copy) {
    var day by rememberSaveable { mutableStateOf(0) }
    var period by rememberSaveable { mutableStateOf(0) }
    when (times) {
        null, Load.Loading -> {
            Skeleton(Modifier.fillMaxWidth().height(40.dp))
            Skeleton(Modifier.fillMaxWidth().height(96.dp))
        }
        is Load.Failed -> Notice(t["slots.failed"], times.message, Tone.Warning)
        is Load.Ready -> {
            val days = times.value.days
            if (days.isEmpty()) {
                Notice(t["slots.none"], times.value.note.orEmpty(), Tone.Info)
                return
            }
            val d = days.getOrElse(day) { days.first() }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                items(days.size) { i -> ChoiceChip(days[i].label, i == day, { day = i; period = 0 }) }
            }
            ChipGroup {
                d.periods.forEachIndexed { i, p -> ChoiceChip(p.label, i == period, { period = i }) }
            }
            val p = d.periods.getOrNull(period) ?: d.periods.firstOrNull()
            ChipGroup {
                p?.slots?.forEach { slot ->
                    SlotChip(slot.label, picked == slot.start, { onPick(slot.start) }, extra = slot.tag, enabled = enabled || picked == slot.start)
                }
            }
            times.value.note?.let { BodyText(it, small = true) }
        }
    }
}
