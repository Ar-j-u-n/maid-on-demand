package com.maidondemand.app.feature.money

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.format.money
import com.maidondemand.core.format.rupees
import com.maidondemand.core.format.signedMoney
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.store.Copy
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.WalletEntry
import com.maidondemand.core.model.WalletEntryType
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ActionBar
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.AmountChip
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.CopyableCode
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.FeatureBadge
import com.maidondemand.design.components.TimelineStep
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.HeroAmountCard
import com.maidondemand.design.components.IconLine
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.LedgerRow
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.Pill
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Money, after the balance screens customers already know from home-services apps: the balance first, the top-up
 * offer, then adding to it (amount boxes that show their bonus), what it's good for, how it works, inviting
 * friends, and every movement. Opened from Profile, the Home header or the cart.
 */
@Composable
fun MoneyScreen(viewModel: MoneyViewModel, zone: TimeZone, onBack: (() -> Unit)?, giftCards: GiftCardsViewModel? = null) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()

    AppScaffold(
        topBar = {
            AppTopBar(t["money.title"], onBack = onBack)
        },
        bottomBar = { state.wallet.valueOrNull?.let { AddBar(state, it, viewModel) } },
    ) { padding ->
        PullToRefresh(state.refreshing, onRefresh = viewModel::pull, modifier = Modifier.fillMaxSize(), topInset = padding.calculateTopPadding()) {
            when (val w = state.wallet) {
                Load.Loading -> LoadingState(Modifier.padding(padding))
                is Load.Failed -> FailedState(w.isOffline, w.message, onRetry = viewModel::load, modifier = Modifier.padding(padding))
                is Load.Ready -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    Balance(w.value, zone)
                    TopUpNotices(state)
                    AddMoney(state, w.value, viewModel)
                    Benefits()
                    HowItWorks(w.value)
                    Referral(state, viewModel)
                    giftCards?.let { GiftCardsSection(it, zone, onRedeemed = viewModel::load) }
                    History(w.value, zone)
                    BodyText(t["money.simulated"], small = true)
                    Spacer(Modifier.padding(Spacing.s))
                }
            }
        }
    }
}

@Composable
private fun Balance(wallet: Wallet, zone: TimeZone) {
    val t = words()
    HeroAmountCard(
        label = t["money.balance"],
        amount = money(wallet.totalPaise),
        caption = when {
            wallet.bonusPaise > 0 -> t("money.balance.split", "cash" to money(wallet.cashPaise), "bonus" to money(wallet.bonusPaise))
            wallet.totalPaise == 0L -> t["money.balance.empty"]
            else -> t["money.balance.use"]
        },
        footer = wallet.nextExpiry?.let { next ->
            {
                val day = IstFormat.date(next.at.toLocalDateTime(zone).date)
                Pill(t("money.balance.expires", "amount" to money(next.paise), "date" to day), Tone.Warning)
            }
        },
    )
}

@Composable
private fun TopUpNotices(state: MoneyUiState) {
    val t = words()
    state.added?.let { done ->
        val message = if (done.bonusPaise > 0) {
            t("money.added.withBonus", "amount" to rupees(done.amount), "bonus" to money(done.bonusPaise), "days" to done.bonusDays)
        } else {
            t("money.added.body", "amount" to rupees(done.amount))
        }
        Notice(t["money.added.title"], message, Tone.Positive)
    }
    state.topUpError?.let { error ->
        if (state.topUpUncertain) {
            Notice(t["money.uncertain.title"], t("money.uncertain.body", "error" to error), Tone.Warning)
        } else {
            Notice(t["money.failed.title"], error, Tone.Negative)
        }
    }
}

@Composable
private fun AddMoney(state: MoneyUiState, wallet: Wallet, viewModel: MoneyViewModel) {
    val t = words()
    val terms = wallet.terms
    val typed = state.customAmount.isNotEmpty()
    SurfaceCard {
        Text(t["money.add.title"], style = MaterialTheme.typography.titleMedium)
        // The top-up bonus, said once and quietly here; each amount chip shows its own extra too.
        if (terms.bonusPercent > 0) {
            Text(
                t("money.add.bonusHint", "percent" to terms.bonusPercent, "amount" to rupees(terms.bonusMinTopUp), "days" to terms.bonusExpiryDays),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Offer,
            )
        }
        Spacer(Modifier.height(Spacing.s))
        AppTextField(
            state.customAmount,
            viewModel::onCustomAmountChange,
            t["money.add.amount"],
            kind = FieldKind.Number,
            prefix = t["money.add.currency"],
            placeholder = t("money.add.range", "min" to terms.minTopUp, "max" to terms.maxTopUp),
            error = state.amountProblem?.let { problem ->
                t("money.amount.${problem.name}", "min" to rupees(terms.minTopUp), "max" to rupees(terms.maxTopUp))
            },
            help = state.amount?.let { amount ->
                if (state.bonusPaise > 0) t("money.add.youGet", "amount" to money(amount * 100L + state.bonusPaise)) else null
            },
            enabled = !state.adding,
        )
        Row(Modifier.selectableGroup().padding(vertical = Spacing.s), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            terms.topUpOptions.forEach { option ->
                AmountChip(
                    amount = rupees(option),
                    selected = !typed && state.amount == option,
                    onClick = { viewModel.chooseAmount(option) },
                    badge = terms.bonusPaiseFor(option).takeIf { it > 0 }?.let { t("money.chip.bonus", "bonus" to money(it)) },
                    enabled = !state.adding,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Caption(t["money.add.payWith"])
        Spacer(Modifier.height(Spacing.s))
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            listOf(PaymentMethod.UPI, PaymentMethod.CARD).forEach { method ->
                SelectableCard(
                    title = t["cart.method.${method.name}"],
                    subtitle = t["money.method.${method.name}.detail"],
                    selected = state.method == method,
                    onClick = { viewModel.chooseMethod(method) },
                    enabled = !state.adding,
                )
            }
        }
    }
}

@Composable
private fun AddBar(state: MoneyUiState, wallet: Wallet, viewModel: MoneyViewModel) {
    val t = words()
    val amount = state.amount
    ActionBar(
        actionLabel = when {
            state.adding -> t["money.bar.adding"]
            amount == null -> t["money.add.title"]
            else -> t("money.bar.add", "amount" to rupees(amount))
        },
        onAction = viewModel::addMoney,
        title = amount?.let { rupees(it) },
        caption = when {
            amount == null -> t["money.bar.pick"]
            state.bonusPaise > 0 -> t("money.bar.bonus", "bonus" to money(state.bonusPaise))
            else -> t("money.bar.paidWith", "method" to t["cart.method.${state.method.name}"])
        },
        enabled = state.canAdd,
        busy = state.adding,
    )
}

/** What Money is good for, at a glance. */
@Composable
private fun Benefits() {
    val t = words()
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.s), horizontalArrangement = Arrangement.SpaceEvenly) {
        FeatureBadge(AppIcons.Star, t["money.benefit.bonus"], Modifier.weight(1f))
        FeatureBadge(AppIcons.Bolt, t["money.benefit.checkout"], Modifier.weight(1f))
        FeatureBadge(AppIcons.Refresh, t["money.benefit.refunds"], Modifier.weight(1f))
    }
}

@Composable
private fun HowItWorks(wallet: Wallet) {
    val t = words()
    val terms = wallet.terms
    SectionTitle(t["money.how.title"])
    SurfaceCard {
        val steps = buildList {
            add(t["money.add.title"] to t("money.how.add", "min" to rupees(terms.minTopUp), "max" to rupees(terms.maxTopUp)))
            if (terms.bonusPercent > 0) {
                add(t("money.how.bonus.title", "percent" to terms.bonusPercent) to t("money.how.bonus.body", "amount" to rupees(terms.bonusMinTopUp)))
            }
            add(t["money.how.pay.title"] to t["money.how.pay.body"])
        }
        steps.forEachIndexed { i, (title, body) -> TimelineStep(i + 1, title, body, last = i == steps.lastIndex) }
    }
    SectionTitle(t["money.using.title"])
    SurfaceCard {
        IconLine(AppIcons.Wallet, t["money.using.pay"])
        if (terms.bonusPercent > 0) {
            IconLine(AppIcons.Star, t("money.using.bonus", "days" to terms.bonusExpiryDays))
        }
        IconLine(AppIcons.Refresh, t["money.using.refunds"])
    }
}

@Composable
private fun Referral(state: MoneyUiState, viewModel: MoneyViewModel) {
    val t = words()
    val referral = state.referral ?: return
    SectionTitle(t["money.invite.title"])
    when (referral) {
        Load.Loading -> SurfaceCard { BodyText(t["money.invite.loading"], small = true) }
        is Load.Failed -> Notice(t["money.invite.failed"], referral.message, Tone.Info)
        is Load.Ready -> ReferralCard(referral.value)
    }
    state.codeApplied?.let { applied ->
        val message = applied.reward?.let { t("money.code.applied.body", "amount" to rupees(it)) } ?: t["money.code.applied.welcome"]
        Notice(t["money.code.applied.title"], message, Tone.Positive)
    }
    referral.valueOrNull?.takeIf { it.canUseCode }?.let { FriendCode(state, it, viewModel) }
}

@Composable
private fun ReferralCard(status: ReferralStatus) {
    val t = words()
    val clipboard = LocalClipboardManager.current
    var copied by rememberSaveable { mutableStateOf(false) }
    val friendGets = rupees(status.refereeReward)
    val youGet = rupees(status.referrerReward)
    SurfaceCard {
        val code = status.code
        if (code != null) {
            CopyableCode(code, if (copied) t["money.invite.copied"] else t["money.invite.copy"], onAction = {
                clipboard.setText(AnnotatedString(code))
                copied = true
            })
            BodyText(t("money.invite.rewards", "friend" to friendGets, "you" to youGet), small = true)
            if (status.friendsJoined > 0) {
                Hairline()
                InfoRow(t["money.invite.joined"], status.friendsJoined.toString())
                InfoRow(t["money.invite.earned"], money(status.earnedPaise))
            }
        } else {
            BodyText(t("money.invite.locked", "friend" to friendGets, "you" to youGet), small = true)
        }
    }
}

@Composable
private fun FriendCode(state: MoneyUiState, status: ReferralStatus, viewModel: MoneyViewModel) {
    val t = words()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        AppTextField(
            state.code,
            viewModel::onCodeChange,
            t["money.code.label"],
            placeholder = t["money.code.placeholder"],
            error = state.codeError,
            help = t("money.code.help", "amount" to rupees(status.refereeReward)),
            enabled = !state.applying,
            onDone = viewModel::applyCode,
        )
        AppButton(
            if (state.applying) t["money.code.applying"] else t["money.code.apply"],
            onClick = viewModel::applyCode,
            kind = ButtonKind.Secondary,
            enabled = state.code.isNotBlank(),
            busy = state.applying,
        )
    }
}

@Composable
private fun History(wallet: Wallet, zone: TimeZone) {
    val t = words()
    SectionTitle(t["money.history.title"])
    if (wallet.entries.isEmpty()) {
        SurfaceCard { BodyText(t["money.history.empty"], small = true) }
        return
    }
    SurfaceCard {
        wallet.entries.take(30).forEachIndexed { i, entry ->
            if (i > 0) Hairline()
            LedgerRow(
                title = t["money.entry.${entry.type.name}"],
                subtitle = whenAndWhat(t, entry, zone),
                amount = signedMoney(entry.amountPaise),
                incoming = entry.amountPaise > 0,
                icon = iconFor(entry.type),
                tag = tagFor(t, entry, zone),
            )
        }
    }
    if (wallet.expiredPaise > 0) BodyText(t("money.history.expired", "amount" to money(wallet.expiredPaise)), small = true)
}

private fun whenAndWhat(t: Copy, entry: WalletEntry, zone: TimeZone): String {
    val at = t("money.entry.at", "date" to IstFormat.date(entry.at.toLocalDateTime(zone).date), "time" to IstFormat.time(entry.at, zone))
    return if (entry.note.isBlank()) at else t("money.entry.withNote", "at" to at, "note" to entry.note)
}

private fun tagFor(t: Copy, entry: WalletEntry, zone: TimeZone): String? {
    if (!entry.bonus) return null
    val until = entry.expiresAt?.takeIf { entry.amountPaise > 0 } ?: return t["money.entry.bonus"]
    return t("money.entry.bonusUntil", "date" to IstFormat.date(until.toLocalDateTime(zone).date))
}

private fun iconFor(type: WalletEntryType) = when (type) {
    WalletEntryType.TOP_UP -> AppIcons.Add
    WalletEntryType.TOP_UP_BONUS, WalletEntryType.WELCOME_REWARD, WalletEntryType.GOODWILL -> AppIcons.Star
    WalletEntryType.PAYMENT -> AppIcons.Calendar
    WalletEntryType.REFUND -> AppIcons.Refresh
    WalletEntryType.REFERRAL_REWARD -> AppIcons.Share
    WalletEntryType.ADJUSTMENT -> AppIcons.Edit
    WalletEntryType.GIFT_CARD -> AppIcons.Gift
}
