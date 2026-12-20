package com.maidondemand.app.feature.bookings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.model.Booking
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.today
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ActionSheet
import com.maidondemand.design.components.BookingListSkeleton
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.ArtKind
import com.maidondemand.design.components.ArtState
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.CodeDisplay
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.PullableFill
import com.maidondemand.design.components.SegmentedControl
import com.maidondemand.design.components.SheetAction
import com.maidondemand.design.theme.Spacing

/** The two lists; each tab's name is the copy key `bookings.tab.<name>`. */
private enum class BookingTab { UPCOMING, PAST }

/** The customer's bookings, upcoming and past. Long-press a booking for quick actions. */
@Composable
fun BookingsScreen(
    viewModel: BookingsViewModel,
    clock: AppClock,
    onOpen: (Booking) -> Unit,
    onBookAgain: (Booking) -> Unit,
    onBookNow: () -> Unit,
) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(BookingTab.UPCOMING) }
    var quick by remember { mutableStateOf<Booking?>(null) }
    var codeFor by remember { mutableStateOf<Booking?>(null) }
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose { }
    }

    quick?.let { booking ->
        val first = booking.professionalName.substringBefore(" ")
        ActionSheet(
            title = bookingTitle(booking),
            actions = buildList {
                add(SheetAction(t["bookings.action.details"], AppIcons.Info) { onOpen(booking) })
                if (showsStartCode(booking, clock.now())) add(SheetAction(t["bookings.action.startCode"], AppIcons.Lock) { codeFor = booking })
                add(SheetAction(t("bookings.action.bookAgain", "name" to first), AppIcons.Calendar) { onBookAgain(booking) })
            },
            onDismiss = { quick = null },
        )
    }
    codeFor?.let { booking ->
        AppBottomSheet(onDismiss = { codeFor = null }, title = t["bookings.startCode.title"]) { dismiss ->
            CodeDisplay(booking.startCode.orEmpty(), t("bookings.startCode.label", "name" to booking.professionalName.substringBefore(" ")))
            AppButton(t["bookings.startCode.done"], onClick = { dismiss {} }, kind = ButtonKind.Secondary)
        }
    }

    AppScaffold(
        topBar = { AppTopBar(t["bookings.title"]) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding() + Spacing.m)) {
            val lists = state.valueOrNull
            SegmentedControl(
                options = BookingTab.entries,
                selected = tab,
                label = { option ->
                    val name = t["bookings.tab.${option.name}"]
                    val count = when (option) {
                        BookingTab.UPCOMING -> lists?.upcoming?.size
                        BookingTab.PAST -> lists?.past?.size
                    }
                    if (count == null) name else t("bookings.tab.count", "tab" to name, "count" to count)
                },
                onSelect = { tab = it },
                modifier = Modifier.padding(horizontal = Spacing.screen),
            )
            val bottom = androidx.compose.foundation.layout.PaddingValues(bottom = padding.calculateBottomPadding())
            PullToRefresh(refreshing, onRefresh = viewModel::pull, modifier = Modifier.fillMaxSize().padding(top = Spacing.s)) {
                when (val s = state) {
                    Load.Loading -> PullableFill { BookingListSkeleton(Modifier.padding(bottom)) }
                    is Load.Failed -> PullableFill { FailedState(s.isOffline, s.message, onRetry = viewModel::load, modifier = Modifier.padding(bottom)) }
                    is Load.Ready -> {
                        val list = if (tab == BookingTab.UPCOMING) s.value.upcoming else s.value.past
                        when {
                            list.isEmpty() && tab == BookingTab.UPCOMING -> PullableFill {
                                ArtState(
                                    ArtKind.Home,
                                    t["bookings.empty.upcoming.title"],
                                    message = t["bookings.empty.upcoming.body"],
                                    actionLabel = t["bookings.empty.upcoming.action"],
                                    onAction = onBookNow,
                                    modifier = Modifier.padding(bottom),
                                )
                            }
                            list.isEmpty() -> PullableFill {
                                ArtState(
                                    ArtKind.Home,
                                    t["bookings.empty.past.title"],
                                    message = t["bookings.empty.past.body"],
                                    modifier = Modifier.padding(bottom),
                                )
                            }
                            else -> LazyColumn(
                                Modifier.fillMaxSize(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    start = Spacing.screen,
                                    end = Spacing.screen,
                                    top = Spacing.s,
                                    bottom = padding.calculateBottomPadding() + Spacing.xl,
                                ),
                            ) {
                                itemsIndexed(list, key = { _, booking -> booking.id }) { index, booking ->
                                    if (index > 0) Hairline()
                                    // One clear action a row: the start code while it's needed, else booking the same again.
                                    val upcoming = tab == BookingTab.UPCOMING
                                    val showCode = upcoming && showsStartCode(booking, clock.now())
                                    BookingSummary(
                                        booking,
                                        clock.now(),
                                        clock.zone,
                                        clock.today(),
                                        onClick = { onOpen(booking) },
                                        onLongClick = { quick = booking },
                                        action = when {
                                            showCode -> t["bookings.action.startCode"]
                                            !upcoming -> t["bookings.row.bookAgain"]
                                            else -> null
                                        },
                                        onAction = { if (showCode) codeFor = booking else onBookAgain(booking) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
