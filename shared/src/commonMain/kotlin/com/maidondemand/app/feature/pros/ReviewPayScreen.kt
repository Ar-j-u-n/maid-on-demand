package com.maidondemand.app.feature.pros

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.api.QuoteLine
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.format.rupees
import com.maidondemand.core.format.rupeesAndPaise
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.today
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BillCard
import com.maidondemand.design.components.BillRow
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.CheckoutBar
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.DetailSkeleton
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.MobileNumberField
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TipChip
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing

/** The payment methods offered here: simulated UPI and card only (no SDK; the card page takes test cards only). */
private val METHODS = listOf(PaymentMethod.UPI, PaymentMethod.CARD)

/**
 * Step 4 of choosing a professional: the visit, who the professional meets and where, a tip, the server's bill and
 * cancellation terms, how to pay, then Pay. Goes to the confirmation ([onConfirmed]) once paid. When the time was
 * taken meanwhile or the hold ran out, [onPickAnother] goes back to the professional's times.
 */
@Composable
fun ReviewPayScreen(
    viewModel: ReviewPayViewModel,
    clock: AppClock,
    onBack: () -> Unit,
    onConfirmed: (bookingId: String) -> Unit,
    onPickAnother: () -> Unit,
    onOpenPayment: (PaymentMethod) -> Unit,
) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val checkout = state.checkout
    LaunchedEffect(checkout.step, checkout.confirmedBookingId) {
        val id = checkout.confirmedBookingId
        if (checkout.step == CheckoutStep.CONFIRMED && id != null) onConfirmed(id)
    }
    val quote = state.quote.valueOrNull
    val detail = state.detail.valueOrNull

    AppScaffold(
        topBar = { AppTopBar(t["pay.title"], onBack = onBack) },
        bottomBar = {
            if (detail != null) {
                CheckoutBar {
                    val label = when (checkout.step) {
                        CheckoutStep.HOLDING_SLOT -> t["pay.step.holding"]
                        CheckoutStep.PAYING -> t["cart.step.paying"]
                        CheckoutStep.CONFIRMING -> t["cart.step.confirming"]
                        else -> t("cart.pay", "amount" to (quote?.let { rupees(it.total) } ?: ""))
                    }
                    AppButton(label, onClick = { if (viewModel.readyToPay()) onOpenPayment(checkout.method) }, enabled = state.canPay, busy = checkout.isBusy, modifier = Modifier.fillMaxWidth())
                }
            }
        },
    ) { padding ->
        val failed = state.detail as? Load.Failed
        if (failed != null) {
            FailedState(failed.isOffline, failed.message, onRetry = viewModel::load, modifier = Modifier.fillMaxSize().padding(padding))
            return@AppScaffold
        }
        if (detail == null) {
            DetailSkeleton(Modifier.padding(top = padding.calculateTopPadding() + Spacing.m))
            return@AppScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.screen, end = Spacing.screen,
                top = padding.calculateTopPadding() + Spacing.m, bottom = padding.calculateBottomPadding() + Spacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            // What went wrong, first, where it's seen.
            checkout.failure?.let { failure ->
                item(key = "failure") {
                    Notice(
                        t["checkout.failure.${failure.name}.title"],
                        checkout.failureDetail ?: t["checkout.failure.${failure.name}.body"],
                        Tone.Negative,
                    ) {
                        when {
                            failure == CheckoutFailure.PAYMENT_UNKNOWN -> AppButton(t["cart.checkStatus"], onClick = { viewModel.checkStatus() })
                            failure.needsNewSlot -> AppButton(t["pay.pickAnother"], onClick = onPickAnother)
                        }
                    }
                }
            }
            item(key = "visit") {
                SurfaceCard {
                    Column {
                        SectionTitle(t["pay.visit"])
                        InfoRow(t["pay.visit.professional"], detail.professional.name)
                        InfoRow(t["pay.visit.service"], t["booking.service.${state.service.name}"])
                        InfoRow(t["pay.visit.when"], IstFormat.visit(state.start, state.start + Booking.VISIT_LENGTH, clock.zone, clock.today()))
                        InfoRow(t["pay.visit.length"], t["pay.visit.length.value"])
                        quote?.let { InfoRow(t["pay.visit.arrive"], t("pay.visit.arrive.value", "start" to IstFormat.time(state.start, clock.zone), "by" to IstFormat.time(it.arriveBy, clock.zone))) }
                    }
                }
            }
            item(key = "contact") {
                SurfaceCard {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        SectionTitle(t["pay.contact"])
                        val c = state.contact
                        val show = state.showErrors
                        AppTextField(
                            value = c.name,
                            onValueChange = viewModel::setName,
                            label = t["pay.name"],
                            kind = FieldKind.Name,
                            error = t["pay.name.error"].takeIf { show && c.nameInvalid },
                            enabled = !state.locked,
                        )
                        MobileNumberField(
                            value = c.mobile,
                            onValueChange = viewModel::setMobile,
                            label = t["pay.mobile"],
                            error = t["pay.mobile.error"].takeIf { show && c.mobileInvalid },
                            help = t["pay.mobile.help"],
                            enabled = !state.locked,
                        )
                        AppTextField(
                            value = c.address,
                            onValueChange = viewModel::setAddress,
                            label = t["pay.address"],
                            kind = FieldKind.Address,
                            error = t["pay.address.error"].takeIf { show && c.addressInvalid },
                            help = t["pay.address.help"],
                            enabled = !state.locked,
                        )
                    }
                }
            }
            item(key = "tip") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    SectionTitle(t["cart.tips.title"])
                    if (quote == null) {
                        Skeleton(Modifier.fillMaxWidth().height(40.dp))
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            quote.tipOptions.forEach { amount ->
                                TipChip(rupees(amount), state.tip == amount, { viewModel.selectTip(amount) }, Modifier.weight(1f), enabled = !state.locked)
                            }
                        }
                    }
                    Caption(t["cart.tips.note"])
                }
            }
            item(key = "bill") {
                when (val q = state.quote) {
                    Load.Loading -> Skeleton(Modifier.fillMaxWidth().height(180.dp))
                    is Load.Failed -> Notice(t["pay.quote.failed"], q.message, Tone.Warning) {
                        AppButton(t["common.retry"], onClick = viewModel::load)
                    }
                    is Load.Ready -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        BillCard(
                            rows = q.value.lines.map { BillRow(it.label, rupees(it.amount), info = t["pay.line.tip.note"].takeIf { _ -> it.kind == QuoteLine.Kind.TIP }) },
                            totalLabel = t["pay.total"],
                            totalValue = rupees(q.value.total),
                        )
                        Caption(t("pay.gst", "percent" to q.value.gstPercent, "amount" to rupeesAndPaise(q.value.gstIncluded)))
                    }
                }
            }
            quote?.let { q ->
                item(key = "cancel") {
                    SurfaceCard {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            SectionTitle(t["pay.cancellation"])
                            BodyText(q.cancellationPolicy, small = true)
                            refundsAhead(q, clock.now()).forEach { step ->
                                BodyText(
                                    t("pay.refund.step", "when" to slotWhen(t, step.until, clock), "amount" to rupees(step.refund)),
                                    small = true,
                                )
                            }
                        }
                    }
                }
            }
            item(key = "method") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    SectionTitle(t["cart.payWith"])
                    ChipGroup {
                        METHODS.forEach { method ->
                            ChoiceChip(t["cart.method.${method.name}"], checkout.method == method, { viewModel.selectMethod(method) }, enabled = checkout.canPay)
                        }
                    }
                    Caption(t["cart.demoNote"])
                }
            }
        }
    }
}
