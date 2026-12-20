package com.maidondemand.app.feature.pass

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.format.rupees
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.store.PassInfo
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ActionBar
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.HeroAmountCard
import com.maidondemand.design.components.IconLine
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.Pill
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * The Pass: services free on a few short visits for one price. Shows the customer's own (visits left, until when),
 * or what it costs, what it covers and buying it. Opened from Profile or the cart.
 */
@Composable
fun PassScreen(viewModel: PassViewModel, zone: TimeZone, onBack: () -> Unit) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()

    AppScaffold(
        topBar = {
            AppTopBar(t["pass.title"], onBack = onBack)
        },
        bottomBar = {
            val pass = state.pass.valueOrNull
            if (pass != null && pass.current == null && pass.onSale) {
                ActionBar(
                    actionLabel = if (state.buying) t["pass.buying"] else t("pass.buy", "amount" to rupees(pass.price)),
                    onAction = viewModel::buy,
                    title = rupees(pass.price),
                    caption = t("pass.bar.caption", "method" to t["cart.method.${state.method.name}"]),
                    enabled = state.canBuy,
                    busy = state.buying,
                )
            }
        },
    ) { padding ->
        PullToRefresh(state.refreshing, onRefresh = viewModel::pull, modifier = Modifier.fillMaxSize(), topInset = padding.calculateTopPadding()) {
            when (val p = state.pass) {
                Load.Loading -> LoadingState(Modifier.padding(padding))
                is Load.Failed -> FailedState(p.isOffline, p.message, onRetry = viewModel::load, modifier = Modifier.padding(padding))
                is Load.Ready -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    Summary(p.value, zone)
                    if (state.bought) Notice(t["pass.bought.title"], t["pass.bought.body"], Tone.Positive)
                    state.error?.let { error ->
                        if (state.uncertain) {
                            Notice(t["pass.uncertain.title"], t("pass.uncertain.body", "error" to error), Tone.Warning)
                        } else {
                            Notice(t["pass.failed.title"], error, Tone.Negative)
                        }
                    }
                    Covers(p.value)
                    if (p.value.current == null && p.value.onSale) PayWith(state, viewModel)
                    if (p.value.current == null && !p.value.onSale) Notice(t["pass.offSale.title"], t["pass.offSale.body"], Tone.Info)
                    BodyText(t["money.simulated"], small = true)
                }
            }
        }
    }
}

@Composable
private fun Summary(pass: PassInfo, zone: TimeZone) {
    val t = words()
    val current = pass.current
    if (current != null) {
        HeroAmountCard(
            label = t["pass.yours"],
            amount = t("pass.visitsLeft", "left" to current.visitsLeft, "of" to current.visits),
            caption = pass.caption,
            footer = {
                val until = runCatching { Instant.parse(current.expiresAt) }.getOrNull()
                until?.let { Pill(t("pass.until", "date" to IstFormat.date(it.toLocalDateTime(zone).date)), Tone.Info) }
            },
        )
    } else {
        HeroAmountCard(label = pass.title, amount = rupees(pass.price), caption = pass.caption)
    }
}

@Composable
private fun Covers(pass: PassInfo) {
    val t = words()
    SectionTitle(t["pass.covers.title"])
    SurfaceCard {
        IconLine(AppIcons.Star, t("pass.covers.visits", "visits" to pass.visits, "minutes" to pass.maxMinutes))
        IconLine(AppIcons.Wallet, t["pass.covers.pay"])
        IconLine(AppIcons.Calendar, t("pass.covers.days", "days" to pass.validityDays))
        IconLine(AppIcons.Refresh, t["pass.covers.cancel"])
    }
}

@Composable
private fun PayWith(state: PassUiState, viewModel: PassViewModel) {
    val t = words()
    SectionTitle(t["money.add.payWith"])
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        listOf(PaymentMethod.UPI, PaymentMethod.CARD, PaymentMethod.BALANCE).forEach { method ->
            SelectableCard(
                title = t["cart.method.${method.name}"],
                subtitle = t["pass.method.${method.name}.detail"],
                selected = state.method == method,
                onClick = { viewModel.chooseMethod(method) },
                enabled = !state.buying,
            )
        }
    }
}
