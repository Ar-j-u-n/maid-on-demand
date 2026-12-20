package com.maidondemand.app.feature.cart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.store.CartSlots
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.CheckoutBar
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.ScrollingRow
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SegmentStyle
import com.maidondemand.design.components.SegmentedControl
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.SlotChip
import com.maidondemand.design.components.SlotGrid
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing

/**
 * "Schedule for later" as a page of its own: the day along the top, then a card with the part of the day and
 * the start times, and one button to confirm. Only times someone can come are listed; the visit's length comes
 * from the cart. [onDone] runs once a time is chosen.
 */
@Composable
fun ScheduleScreen(viewModel: CartViewModel, onBack: () -> Unit, onDone: () -> Unit) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadSlots() }

    val slots = state.slots?.valueOrNull
    // Open on the time already chosen, if any, else the first day and its first part.
    val chosen = state.visit.slot?.start
    val start = slots?.let { where(it, chosen) }
    var day by rememberSaveable(start) { mutableStateOf(start?.first ?: 0) }
    var period by rememberSaveable(start) { mutableStateOf(start?.second ?: 0) }
    var picked by rememberSaveable { mutableStateOf(chosen) }

    AppScaffold(
        topBar = { AppTopBar(t["slots.title"], onBack = onBack) },
        bottomBar = {
            if (slots != null && slots.days.isNotEmpty()) {
                CheckoutBar {
                    AppButton(
                        t["slots.confirm"],
                        enabled = picked != null,
                        onClick = {
                            val found = slots.days.firstNotNullOfOrNull { d ->
                                d.periods.flatMap { it.slots }.firstOrNull { it.start == picked }?.let { d to it }
                            }
                            if (found != null) {
                                viewModel.chooseSlot(found.second, found.first.label)
                                onDone()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(vertical = Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            val failed = state.slots as? Load.Failed
            when {
                failed != null -> Notice(
                    t["slots.failed"],
                    failed.error.message.orEmpty(),
                    Tone.Warning,
                    Modifier.padding(horizontal = Spacing.screen),
                ) { AppButton(t["common.retry"], onClick = viewModel::loadSlots) }

                slots == null -> Column(
                    Modifier.padding(horizontal = Spacing.screen),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    Skeleton(Modifier.fillMaxWidth().height(40.dp))
                    Skeleton(Modifier.fillMaxWidth().height(260.dp))
                }

                slots.days.isEmpty() -> Notice(t["slots.none"], slots.notice.orEmpty(), Tone.Info, Modifier.padding(horizontal = Spacing.screen))

                else -> {
                    val d = slots.days.getOrElse(day) { slots.days.first() }
                    ScrollingRow(Modifier.padding(horizontal = Spacing.screen), selectedIndex = day) {
                        slots.days.forEachIndexed { i, each -> ChoiceChip(each.label, i == day, { day = i; period = 0 }) }
                    }
                    slots.notice?.let { Notice(t["slots.notice"], it, Tone.Info, Modifier.padding(horizontal = Spacing.screen)) }
                    SurfaceCard(Modifier.padding(horizontal = Spacing.screen)) {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                            SectionTitle(t["slots.startTime"])
                            val p = d.periods.getOrNull(period) ?: d.periods.firstOrNull()
                            if (d.periods.size > 1) {
                                SegmentedControl(
                                    options = d.periods.indices.toList(),
                                    selected = d.periods.indexOf(p),
                                    label = { d.periods[it].label },
                                    onSelect = { period = it },
                                    style = SegmentStyle.Leaf,
                                    icon = { periodIcon(d.periods[it].id) },
                                )
                            }
                            SlotGrid(p?.slots.orEmpty()) { slot, cell ->
                                SlotChip(slot.label, picked == slot.start, { picked = slot.start }, cell, extra = slot.tag)
                            }
                        }
                    }
                    Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        slots.note?.let { BodyText(it, small = true) }
                        slots.boostNote?.let { BodyText(it, small = true) }
                    }
                }
            }
        }
    }
}

/** The day and part of the day holding [start], as indexes; null when it isn't on offer (or none was chosen). */
private fun where(slots: CartSlots, start: String?): Pair<Int, Int>? {
    if (start == null) return null
    slots.days.forEachIndexed { d, day ->
        day.periods.forEachIndexed { p, period -> if (period.slots.any { it.start == start }) return d to p }
    }
    return null
}

private fun periodIcon(id: String) = when (id) {
    "morning" -> AppIcons.Morning
    "afternoon" -> AppIcons.Afternoon
    "evening" -> AppIcons.Evening
    else -> null
}
