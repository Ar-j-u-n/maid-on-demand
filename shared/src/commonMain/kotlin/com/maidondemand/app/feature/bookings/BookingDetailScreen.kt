package com.maidondemand.app.feature.bookings

import com.maidondemand.app.feature.rating.BookingRatingSection
import com.maidondemand.app.feature.rating.FavouritesViewModel
import com.maidondemand.app.feature.rating.RatingViewModel
import com.maidondemand.app.feature.tracking.VisitTrackerSection
import com.maidondemand.app.feature.tracking.VisitTrackingViewModel
import com.maidondemand.app.feature.tracking.followable
import com.maidondemand.core.store.MapConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.format.money
import com.maidondemand.core.store.Copy
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ActionBar
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.DetailSkeleton
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.ConfirmSheet
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.TimeZone

/**
 * One booking: its facts, what the professional is doing about it, the start code, the visit's before and after
 * photos, and cancelling.
 * The cancel sheet states the backend's own refund for cancelling now, so it never promises more.
 */
@Composable
fun BookingDetailScreen(
    viewModel: BookingDetailViewModel,
    zone: TimeZone,
    onBack: () -> Unit,
    /** Reports about this booking's visits and reporting a problem; shown under the booking. */
    help: @Composable () -> Unit = {},
    ratings: RatingViewModel? = null,
    favourites: FavouritesViewModel? = null,
    changes: BookingChangesViewModel? = null,
    /** Following the visit (steps, live map); null shows the booking without it. */
    tracking: VisitTrackingViewModel? = null,
    map: MapConfig = MapConfig(),
) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val changeState = changes?.state?.collectAsStateWithLifecycle()?.value
    val followed = tracking?.tracking?.collectAsStateWithLifecycle()?.value?.takeIf { it.followable }
    // Moved, or a choice made after we couldn't serve it: the booking itself changed.
    LaunchedEffect(changeState?.revision) { if ((changeState?.revision ?: 0) > 0) viewModel.load() }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var refundTo by rememberSaveable { mutableStateOf(RefundTo.BALANCE) }
    val booking = state.booking.valueOrNull
    // The server decides whether a booking can be cancelled (the same rule its cancel call uses); we only show it.
    val canCancel = booking?.cancel?.allowed == true
    // What was paid, if anything; the refund itself comes from the server's preview.
    val paid = if (booking?.status == BookingStatus.CONFIRMED) booking.pricePaise else 0L
    // The professional may accept, start or finish while this is open elsewhere: refresh on return.
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        ratings?.load()
        changes?.load()
        tracking?.load()
        // The map refreshes only while this page is on screen.
        tracking?.setVisible(true)
        onPauseOrDispose { tracking?.setVisible(false) }
    }

    // Also after a restore with the sheet open: the refund is asked for afresh each time it shows.
    LaunchedEffect(confirming) { if (confirming) viewModel.previewRefund() }

    if (confirming && booking != null && canCancel) {
        val visit = whenText(booking, zone)
        val paidWith = booking.payment?.method
        val refunds = paid > 0 && state.refundPreview?.valueOrNull != 0L
        // A Money payment always goes back to Money; a card or UPI refund may go there instead, at once.
        val canChoose = refunds && paidWith != null && paidWith != PaymentMethod.BALANCE
        ConfirmSheet(
            title = t["booking.cancel.title"],
            message = when {
                paid == 0L -> t["booking.cancel.noCharge"]
                else -> {
                    val wontCome = t("booking.cancel.wontCome", "name" to booking.professionalName, "when" to visit)
                    val refund = refundSentence(t, state.refundPreview, paid = paid)
                    if (paidWith == PaymentMethod.BALANCE) {
                        t("booking.cancel.message.balance", "wontCome" to wontCome, "refund" to refund)
                    } else {
                        t("booking.cancel.message", "wontCome" to wontCome, "refund" to refund)
                    }
                }
            },
            confirmLabel = t["booking.cancel.confirm"],
            onConfirm = { viewModel.cancel(if (canChoose) refundTo else RefundTo.ORIGINAL) },
            dismissLabel = t["booking.cancel.keep"],
            onDismiss = { confirming = false },
            destructive = true,
            content = if (canChoose) {
                {
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        Caption(t["booking.cancel.refundTo"])
                        SelectableCard(
                            title = t["cart.method.BALANCE"],
                            subtitle = t["booking.cancel.refundTo.balance"],
                            selected = refundTo == RefundTo.BALANCE,
                            onClick = { refundTo = RefundTo.BALANCE },
                            icon = AppIcons.Wallet,
                        )
                        SelectableCard(
                            title = t["cart.method.${paidWith!!.name}"],
                            subtitle = t["booking.cancel.refundTo.original"],
                            selected = refundTo == RefundTo.ORIGINAL,
                            onClick = { refundTo = RefundTo.ORIGINAL },
                        )
                    }
                }
            } else {
                null
            },
        )
    }

    AppScaffold(
        topBar = { AppTopBar(t["booking.detail.title"], onBack = onBack) },
        bottomBar = {
            if (booking != null && canCancel) {
                ActionBar(
                    if (state.cancelling) t["booking.cancel.cancelling"] else t["booking.cancel.confirm"],
                    onAction = { confirming = true },
                    busy = state.cancelling,
                    kind = ButtonKind.Destructive,
                )
            }
        },
    ) { padding ->
        PullToRefresh(state.refreshing, onRefresh = { viewModel.pull(); tracking?.load() }, modifier = Modifier.fillMaxSize(), topInset = padding.calculateTopPadding()) {
            when (val b = state.booking) {
                Load.Loading -> DetailSkeleton(Modifier.padding(padding))
                is Load.Failed -> FailedState(b.isOffline, b.message, onRetry = viewModel::load, modifier = Modifier.padding(padding))
                is Load.Ready -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    if (state.justCancelled) {
                        Notice(t["booking.cancelled.title"], cancelledSentence(t, b.value), Tone.Positive)
                    }
                    state.cancelError?.let { Notice(t["booking.cancel.failed"], it, Tone.Negative) }
                    // The tracker says where the visit is; the notices below then leave out what it already says.
                    followed?.let { VisitTrackerSection(it, map, zone) }
                    // While the customer chooses after a visit we couldn't serve, the choice says what happens to the money.
                    if (changeState?.ready?.recovery == null) PartnerNotice(b.value, state.now, tracked = followed != null)
                    if (changes != null && changeState != null) BookingChangesSection(changes, changeState, zone, tracked = followed != null)
                    BookingCard(b.value, state.now, zone)
                    VisitPhotosSection(b.value, zone)
                    if (ratings != null && favourites != null) BookingRatingSection(ratings, favourites, zone)
                    cancelNote(b.value, state.now)?.let { BodyText(t["booking.cancelDenied.${it.name}"], small = true) }
                    help()
                }
            }
        }
    }
}

/** What happened to the money, once cancelled. */
private fun cancelledSentence(t: Copy, booking: com.maidondemand.core.model.Booking): String {
    val refund = booking.refundPaise?.takeIf { it > 0 } ?: return t["booking.cancelled.free"]
    return when (booking.refundedTo) {
        RefundTo.BALANCE -> t("booking.cancelled.toBalance", "amount" to money(refund))
        else -> t("booking.cancelled.refunding", "amount" to money(refund))
    }
}

/** The refund for cancelling now, in the server's words. [paid] is what the customer paid. */
private fun refundSentence(t: Copy, preview: Load<Long>?, paid: Long): String = when (preview) {
    is Load.Ready -> when (val refund = preview.value) {
        paid -> t("booking.cancel.refund.full", "amount" to money(paid))
        0L -> t["booking.cancel.refund.none"]
        else -> t("booking.cancel.refund.part", "amount" to money(refund), "paid" to money(paid))
    }
    is Load.Failed -> t["booking.cancel.refund.unknown"]
    else -> t["booking.cancel.refund.checking"]
}
