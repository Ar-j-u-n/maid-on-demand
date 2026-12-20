package com.maidondemand.app.feature.money

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.format.rupees
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.store.Copy
import com.maidondemand.core.store.GiftCard
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AmountChip
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.ButtonPair
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.CopyableCode
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.GiftCardPromo
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.Pill
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Gift cards on Money: buy one to share, or add a code someone shared, both in bottom sheets; then the cards this
 * customer bought, with their codes. [onRedeemed] runs after a code is added, so Money shows the new balance.
 */
@Composable
internal fun GiftCardsSection(viewModel: GiftCardsViewModel, zone: TimeZone, onRedeemed: () -> Unit) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.redemptions) { if (state.redemptions > 0) onRedeemed() }
    if (state.buy.open) BuyGiftCardSheet(state, viewModel)
    if (state.redeem.open) RedeemGiftCardSheet(state.redeem, viewModel)

    SectionTitle(t["giftCard.title"])
    GiftCardPromo(t["giftCard.face"], t["giftCard.body"]) {
        ButtonPair(
            primaryLabel = t["giftCard.buy"],
            onPrimary = viewModel::openBuy,
            secondaryLabel = t["giftCard.redeem"],
            onSecondary = viewModel::openRedeem,
            primaryEnabled = state.cards.valueOrNull?.terms?.amounts?.isNotEmpty() == true,
            primaryIcon = AppIcons.Gift,
        )
    }
    val cards = (state.cards as? Load.Ready)?.value?.cards.orEmpty()
    if (cards.isNotEmpty()) {
        Caption(t["giftCard.yours"])
        SurfaceCard {
            cards.forEachIndexed { i, card ->
                if (i > 0) Hairline()
                BoughtCard(t, card, zone)
            }
        }
    }
}

@Composable
private fun BoughtCard(t: Copy, card: GiftCard, zone: TimeZone) {
    val clipboard = LocalClipboardManager.current
    var copied by rememberSaveable(card.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row {
            InfoRow(t("giftCard.amount", "amount" to rupees(card.amount)), "", Modifier.weight(1f))
            Pill(t["giftCard.state.${card.state}"], if (card.unused) Tone.Positive else Tone.Neutral)
        }
        if (card.unused) {
            CopyableCode(card.code, if (copied) t["money.invite.copied"] else t["money.invite.copy"], onAction = {
                clipboard.setText(AnnotatedString(card.code))
                copied = true
            })
            day(card.expiresAt, zone)?.let { BodyText(t("giftCard.until", "date" to it), small = true) }
        }
    }
}

@Composable
private fun BuyGiftCardSheet(state: GiftCardsUiState, viewModel: GiftCardsViewModel) {
    val t = words()
    val buy = state.buy
    val bought = buy.bought
    if (bought != null) {
        BoughtSheet(t, bought, viewModel::closeBuy)
        return
    }
    val terms = state.cards.valueOrNull?.terms
    FormSheet(
        title = t["giftCard.buy.title"],
        message = terms?.let { t("giftCard.buy.message", "days" to it.validityDays) },
        confirmLabel = buy.amount?.let { t("giftCard.buy.pay", "amount" to rupees(it)) } ?: t["giftCard.buy.pick"],
        onConfirm = viewModel::pay,
        onDismiss = viewModel::closeBuy,
        busy = buy.busy,
        error = buy.error?.let { if (buy.uncertain) t("giftCard.buy.uncertain", "error" to it) else it },
        confirmEnabled = buy.canPay,
        dismissLabel = t["common.cancel"],
    ) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            terms?.amounts.orEmpty().chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    row.forEach { amount ->
                        AmountChip(
                            amount = rupees(amount),
                            selected = buy.amount == amount,
                            onClick = { viewModel.chooseAmount(amount) },
                            enabled = !buy.busy,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        Caption(t["money.add.payWith"])
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            listOf(PaymentMethod.UPI, PaymentMethod.CARD).forEach { method ->
                SelectableCard(
                    title = t["cart.method.${method.name}"],
                    subtitle = t["money.method.${method.name}.detail"],
                    selected = buy.method == method,
                    onClick = { viewModel.chooseMethod(method) },
                    enabled = !buy.busy,
                )
            }
        }
    }
}

/** The card just bought: its code to copy and share. */
@Composable
private fun BoughtSheet(t: Copy, card: GiftCard, onClose: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by rememberSaveable { mutableStateOf(false) }
    AppBottomSheet(onDismiss = onClose, title = t["giftCard.bought.title"], message = t("giftCard.bought.body", "amount" to rupees(card.amount))) { dismiss ->
        CopyableCode(card.code, if (copied) t["money.invite.copied"] else t["money.invite.copy"], onAction = {
            clipboard.setText(AnnotatedString(card.code))
            copied = true
        })
        BodyText(t["giftCard.bought.secret"], small = true)
        AppButton(t["common.close"], onClick = { dismiss {} }, kind = ButtonKind.Secondary)
    }
}

@Composable
private fun RedeemGiftCardSheet(redeem: GiftCardRedeem, viewModel: GiftCardsViewModel) {
    val t = words()
    if (redeem.added) {
        AppBottomSheet(onDismiss = viewModel::closeRedeem, title = t["giftCard.redeemed.title"]) { dismiss ->
            Notice(t["giftCard.redeemed.title"], t["giftCard.redeemed.body"], Tone.Positive)
            AppButton(t["common.close"], onClick = { dismiss {} }, kind = ButtonKind.Secondary, modifier = Modifier.fillMaxWidth())
        }
        return
    }
    FormSheet(
        title = t["giftCard.redeem.title"],
        message = t["giftCard.redeem.message"],
        confirmLabel = t["giftCard.redeem.confirm"],
        onConfirm = viewModel::redeem,
        onDismiss = viewModel::closeRedeem,
        busy = redeem.busy,
        confirmEnabled = redeem.code.length == GiftCardsViewModel.CODE_LENGTH,
        dismissLabel = t["common.cancel"],
    ) {
        AppTextField(
            redeem.code,
            viewModel::onCodeChange,
            t["giftCard.redeem.label"],
            placeholder = t["giftCard.redeem.placeholder"],
            error = redeem.error,
            enabled = !redeem.busy,
            onDone = viewModel::redeem,
        )
    }
}

private fun day(iso: String?, zone: TimeZone): String? =
    iso?.let { runCatching { Instant.parse(it) }.getOrNull() }?.let { IstFormat.date(it.toLocalDateTime(zone).date) }
