package com.maidondemand.app.feature.payment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.testTag
import com.maidondemand.app.ui.TestTags
import com.maidondemand.app.ui.words
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.checkout.CheckoutSnapshot
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.CardField
import com.maidondemand.core.payment.DemoPayments
import com.maidondemand.core.payment.TestCardOutcome
import com.maidondemand.core.store.Copy
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.CardCodeField
import com.maidondemand.design.components.CardExpiryField
import com.maidondemand.design.components.CardNameField
import com.maidondemand.design.components.CardNumberField
import com.maidondemand.design.components.CheckoutBar
import com.maidondemand.design.components.CountdownRing
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PaymentCardPreview
import com.maidondemand.design.components.ScanViewfinder
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TestCardRow
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.UpiIdField
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing

/**
 * The simulated card or UPI page, opened from the cart or from review and pay with [amount] to pay. [checkout] is
 * the opening page's checkout: this page shows its progress and failures, and goes on to the confirmation
 * ([onConfirmed]) once paid. A failure that needs a new time goes back ([onBack]), where the time is picked again.
 */
@Composable
fun PaymentScreen(
    viewModel: PaymentViewModel,
    amount: String,
    checkout: CheckoutSnapshot,
    onBack: () -> Unit,
    onConfirmed: (bookingId: String) -> Unit,
    onCheckStatus: () -> Unit,
) {
    val t = words()
    LaunchedEffect(checkout.step, checkout.confirmedBookingId) {
        val id = checkout.confirmedBookingId
        if (checkout.step == CheckoutStep.CONFIRMED && id != null) onConfirmed(id)
    }
    val list = rememberLazyListState()
    LaunchedEffect(checkout.failure) {
        if (checkout.failure != null) {
            viewModel.paymentEnded()
            // The notice goes in above the card; bring it into view, or a decline would look like nothing happened.
            list.animateScrollToItem(0)
        }
    }

    val card = viewModel.method == PaymentMethod.CARD
    val upi by viewModel.upi.collectAsStateWithLifecycle()
    val waiting = !card && upi.stage != UpiStage.CHOOSE

    AppScaffold(
        topBar = { AppTopBar(t[if (card) "pay.card.title" else "pay.upi.title"], subtitle = t("pay.page.amount", "amount" to amount), onBack = onBack) },
        bottomBar = {
            if (card) {
                CheckoutBar {
                    AppButton(
                        progressLabel(t, checkout) ?: t("cart.pay", "amount" to amount),
                        onClick = { viewModel.payByCard() },
                        enabled = checkout.canPay,
                        busy = checkout.isBusy,
                        icon = AppIcons.Lock,
                        modifier = Modifier.fillMaxWidth().testTag(TestTags.CARD_PAY),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(
                start = Spacing.screen, end = Spacing.screen,
                top = padding.calculateTopPadding() + Spacing.m, bottom = padding.calculateBottomPadding() + Spacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            checkout.failure?.let { failure ->
                item(key = "failure") { FailureNotice(t, failure, checkout.failureDetail, onBack, onCheckStatus) }
            }
            when {
                card -> cardPage(viewModel, t)
                waiting -> item(key = "waiting") { WaitingForApproval(viewModel, upi, amount, checkout, t) }
                else -> upiChoice(viewModel, upi, amount, checkout.canPay, t)
            }
            item(key = "demo") { Caption(t["pay.demo.note"]) }
        }
    }
}

private fun progressLabel(t: Copy, checkout: CheckoutSnapshot): String? = when (checkout.step) {
    CheckoutStep.HOLDING_SLOT -> t["pay.step.holding"]
    CheckoutStep.PAYING -> t["cart.step.paying"]
    CheckoutStep.CONFIRMING -> t["cart.step.confirming"]
    else -> null
}

@Composable
private fun FailureNotice(t: Copy, failure: CheckoutFailure, detail: String?, onBack: () -> Unit, onCheckStatus: () -> Unit) {
    Notice(t["checkout.failure.${failure.name}.title"], detail ?: t["checkout.failure.${failure.name}.body"], Tone.Negative) {
        when {
            failure == CheckoutFailure.PAYMENT_UNKNOWN -> AppButton(t["cart.checkStatus"], onClick = onCheckStatus)
            failure.needsNewSlot -> AppButton(t["pay.pickAnother"], onClick = onBack)
        }
    }
}

// ---- Card ----

private fun androidx.compose.foundation.lazy.LazyListScope.cardPage(viewModel: PaymentViewModel, t: Copy) {
    item(key = "card") {
        val s by viewModel.card.collectAsStateWithLifecycle()
        val f = s.form
        if (s.scanning || s.scanned) ScanSheet(viewModel, s.scanned, t)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            PaymentCardPreview(f.number, f.expiry, f.name, tag = t["pay.card.tag"], nameHint = t["pay.card.nameHint"])
            AppButton(t["pay.scan.action"], onClick = viewModel::startScan, kind = ButtonKind.Secondary, icon = AppIcons.Scan)
            if (s.refusedRealCard) Notice(t["pay.card.notTest.title"], t["pay.card.notTest.body"], Tone.Warning)
            CardNumberField(
                f.number, viewModel::setNumber, t["pay.card.number"],
                error = s.problem(CardField.NUMBER)?.let { t["pay.card.problem.${it.name}"] },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                CardExpiryField(
                    f.expiry, viewModel::setExpiry, t["pay.card.expiry"], Modifier.weight(1f),
                    error = s.problem(CardField.EXPIRY)?.let { t["pay.card.problem.${it.name}"] },
                )
                CardCodeField(
                    f.cvv, viewModel::setCvv, t["pay.card.cvv"], Modifier.weight(1f),
                    error = s.problem(CardField.CVV)?.let { t["pay.card.problem.${it.name}"] },
                )
            }
            CardNameField(
                f.name, viewModel::setName, t["pay.card.name"],
                error = s.problem(CardField.NAME)?.let { t["pay.card.problem.${it.name}"] },
            )
        }
    }
    item(key = "testCards") {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            SectionTitle(t["pay.card.testCards"])
            DemoPayments.TEST_CARDS.forEach { c ->
                TestCardRow(
                    DemoPayments.grouped(c.number),
                    t["pay.card.outcome.${c.outcome.name}"],
                    t["pay.card.use"],
                    onClick = { viewModel.useTestCard(c) },
                    modifier = Modifier.testTag(TestTags.testCard(c.outcome)),
                )
            }
            Caption(t["pay.card.testCards.note"])
        }
    }
}

@Composable
private fun ScanSheet(viewModel: PaymentViewModel, scanned: Boolean, t: Copy) {
    val demo = DemoPayments.SCANNED_CARD
    AppBottomSheet(
        onDismiss = { if (scanned) viewModel.scanShown() else viewModel.cancelScan() },
        title = t["pay.scan.title"],
        message = t["pay.scan.body"],
    ) { dismiss ->
        LaunchedEffect(scanned) { if (scanned) dismiss {} }
        ScanViewfinder(scanning = !scanned, description = t["pay.scan.viewfinder"]) {
            PaymentCardPreview(demo.number, viewModel.demoExpiry(), DemoPayments.SCANNED_NAME, tag = t["pay.card.tag"])
        }
        Caption(t["pay.scan.demo"])
        AppButton(t["common.cancel"], onClick = { dismiss { viewModel.cancelScan() } }, kind = ButtonKind.Secondary)
    }
}

// ---- UPI ----

private fun androidx.compose.foundation.lazy.LazyListScope.upiChoice(
    viewModel: PaymentViewModel,
    upi: UpiPageState,
    amount: String,
    canPay: Boolean,
    t: Copy,
) {
    if (upi.expired) item(key = "expired") { Notice(t["pay.upi.expired.title"], t["pay.upi.expired.body"], Tone.Warning) }
    item(key = "app") {
        SurfaceCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SectionTitle(t["pay.upi.app.title"])
                BodyText(t["pay.upi.app.body"], small = true)
                AppButton(t["pay.upi.app.action"], onClick = { viewModel.payWithUpiApp() }, enabled = canPay)
            }
        }
    }
    item(key = "id") {
        SurfaceCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                SectionTitle(t["pay.upi.id.title"])
                UpiIdField(
                    upi.id, viewModel::setUpiId, t["pay.upi.id.label"],
                    placeholder = t["pay.upi.id.placeholder"],
                    error = upi.problem?.let { t["pay.upi.problem.${it.name}"] },
                    help = t("pay.upi.id.help", "id" to HttpMaidApi.DEMO_UPI_ID).takeIf { upi.problem == null },
                    onDone = { viewModel.payWithUpiId() },
                )
                SmallButton(t["pay.upi.id.useDemo"], onClick = viewModel::useDemoUpiId)
                AppButton(
                    t("pay.upi.id.action", "amount" to amount),
                    onClick = { viewModel.payWithUpiId() },
                    enabled = canPay && upi.id.isNotBlank(),
                    kind = ButtonKind.Secondary,
                )
            }
        }
    }
}

@Composable
private fun WaitingForApproval(viewModel: PaymentViewModel, upi: UpiPageState, amount: String, checkout: CheckoutSnapshot, t: Copy) {
    val approved = upi.stage == UpiStage.APPROVED
    Column(
        Modifier.fillMaxWidth().padding(top = Spacing.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
    ) {
        CountdownRing(
            fraction = if (approved) 1f else upi.fraction,
            text = if (approved) t["pay.upi.approved"] else clockText(upi.secondsLeft),
            caption = if (approved) null else t["pay.upi.expiresIn"],
        )
        Text(
            t[if (approved) "pay.upi.approved.title" else "pay.upi.waiting.title"],
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center,
        )
        Text(
            if (approved) progressLabel(t, checkout) ?: t["cart.step.paying"] else t("pay.upi.waiting.body", "amount" to amount),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Muted,
            textAlign = TextAlign.Center,
        )
        if (!approved) {
            Caption(t["pay.upi.waiting.demo"])
            AppButton(t["pay.upi.cancel"], onClick = viewModel::cancelRequest, kind = ButtonKind.Secondary)
        }
    }
}

/** 283 seconds as "4:43". */
internal fun clockText(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
