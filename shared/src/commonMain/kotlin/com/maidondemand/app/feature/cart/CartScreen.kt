package com.maidondemand.app.feature.cart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.feature.place.AddressSheet
import com.maidondemand.app.feature.place.PlaceViewModel
import com.maidondemand.app.feature.place.display
import com.maidondemand.app.store.Storefront
import androidx.compose.ui.platform.testTag
import com.maidondemand.app.ui.TestTags
import com.maidondemand.app.ui.image
import com.maidondemand.app.ui.words
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.StoreService
import com.maidondemand.design.components.ActionRow
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BillCard
import com.maidondemand.design.components.BillRow
import com.maidondemand.design.components.CartLine
import com.maidondemand.design.components.CheckLine
import com.maidondemand.design.components.CheckoutBar
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.InfoCard
import com.maidondemand.design.components.MessageState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PairCard
import com.maidondemand.design.components.SectionHeading
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SelectableCard
import com.maidondemand.design.components.Skeleton
import com.maidondemand.design.components.TipChip
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.StepLabels
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp

/**
 * The cart, as Pronto's: where, when (now or a slot), the tasks with their lengths, what goes well with
 * them, a tip, what's included, the bill, how to pay. Every word and figure is the server's.
 */
@Composable
fun CartScreen(
    viewModel: CartViewModel,
    places: PlaceViewModel,
    storefront: Storefront,
    onBack: () -> Unit,
    onOpenService: (String) -> Unit,
    onOpenMap: () -> Unit,
    onConfirmed: (String) -> Unit,
    onOpenPass: () -> Unit,
    onPickTime: () -> Unit,
    onOpenPayment: (PaymentMethod) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val placeState by places.state.collectAsStateWithLifecycle()
    val catalogues by storefront.catalogues.collectAsStateWithLifecycle()
    val t = words()
    var choosingAddress by rememberSaveable { mutableStateOf(false) }
    var showingAbout by rememberSaveable { mutableStateOf(false) }
    var choosingCoupon by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadSlots() }
    LaunchedEffect(state.checkout.step, state.checkout.confirmedBookingId) {
        val id = state.checkout.confirmedBookingId
        if (state.checkout.step == CheckoutStep.CONFIRMED && id != null) onConfirmed(id)
    }

    val cityId = state.address?.cityId ?: ""
    val catalogue = catalogues[cityId] ?: storefront.catalogue(cityId)
    val quote = state.quote

    if (choosingAddress) AddressSheet(places, placeState, onDismiss = { choosingAddress = false }, onOpenMap = onOpenMap)
    if (choosingCoupon) CouponSheet(viewModel, state, onDismiss = { choosingCoupon = false })
    if (showingAbout && catalogue != null) {
        AppBottomSheet(onDismiss = { showingAbout = false }, title = quote?.about?.title ?: t["cart.about"]) {
            state.items.mapNotNull { catalogue[it.serviceId] }.forEach { service ->
                SectionTitle(service.name)
                service.included.forEach { CheckLine(it, included = true) }
                service.excluded.forEach { CheckLine(it, included = false) }
            }
        }
    }

    AppScaffold(
        topBar = {
            AppTopBar(
                title = state.address?.display() ?: t["cart.noAddress"],
                subtitle = t["cart.where"],
                onBack = onBack,
                actions = { com.maidondemand.design.components.SmallButton(t["cart.changeAddress"], onClick = { choosingAddress = true }) },
            )
        },
        bottomBar = {
            if (!state.isEmpty) {
                CheckoutBar {
                    val step = state.checkout.step
                    val label = when (step) {
                        CheckoutStep.HOLDING_SLOT -> t["cart.step.booking"]
                        CheckoutStep.PAYING -> t["cart.step.paying"]
                        CheckoutStep.CONFIRMING -> t["cart.step.confirming"]
                        else -> t("cart.pay", "amount" to (quote?.total?.value ?: ""))
                    }
                    when {
                        state.address?.id.isNullOrBlank() -> AppButton(t["cart.addAddress"], onClick = { choosingAddress = true }, modifier = Modifier.fillMaxWidth())
                        state.needsTimeToRepeat || state.visit.mode == CartMode.SCHEDULED && state.visit.slot == null ->
                            AppButton(t["cart.pickTime"], onClick = onPickTime, modifier = Modifier.fillMaxWidth())
                        else -> AppButton(
                            label,
                            // UPI and card go through their page first; Money pays here.
                            onClick = {
                                val method = state.checkout.method
                                if (method == PaymentMethod.BALANCE) viewModel.pay() else if (viewModel.readyToPay()) onOpenPayment(method)
                            },
                            enabled = state.canPay,
                            busy = state.checkout.isBusy,
                            modifier = Modifier.fillMaxWidth().testTag(TestTags.CART_PAY),
                        )
                    }
                }
            }
        },
    ) { padding ->
        if (state.isEmpty) {
            MessageState(
                t["cart.empty.title"],
                t["cart.empty.body"],
                Modifier.padding(padding).fillMaxSize(),
                actionLabel = t["cart.empty.action"],
                onAction = onBack,
            )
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
            // When
            item {
                val instant = state.slots?.valueOrNull?.instant
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    SectionTitle(t["cart.when"])
                    SelectableCard(
                        title = instant?.title?.ifBlank { null } ?: t["cart.instant"],
                        subtitle = instant?.caption,
                        selected = state.visit.mode == CartMode.INSTANT,
                        onClick = viewModel::chooseInstant,
                        icon = AppIcons.Bolt,
                        enabled = instant?.available != false,
                    )
                    SelectableCard(
                        title = t["cart.schedule"],
                        subtitle = state.visit.slot?.let { "${state.visit.dayLabel.orEmpty()}, ${it.label}" } ?: t["cart.schedule.pick"],
                        selected = state.visit.mode == CartMode.SCHEDULED,
                        onClick = onPickTime,
                        icon = AppIcons.Calendar,
                    )
                }
            }
            // Weekly
            quote?.repeat?.takeIf { it.options.size > 1 }?.let { repeat ->
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        SectionTitle(t["cart.repeat"])
                        ChipGroup {
                            repeat.options.forEach { option ->
                                ChoiceChip(
                                    option.label,
                                    state.promo.repeat == option.visits,
                                    { viewModel.chooseRepeat(option.visits) },
                                    enabled = state.checkout.canPay,
                                )
                            }
                        }
                        val about = repeat.note ?: repeat.label.takeIf { repeat.visits > 1 }
                        about?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Palette.Muted) }
                    }
                }
            }
            // What
            item { SectionTitle(quote?.summary?.title ?: t["cart.items"]) }
            if (quote == null) {
                items(state.items.size) { Skeleton(Modifier.fillMaxWidth().height(52.dp)) }
            } else {
                items(quote.items, key = { it.serviceId }) { item ->
                    CartLine(
                        title = item.name,
                        image = image(item.image),
                        minutes = item.minutesLabel,
                        price = item.priceLabel,
                        wasPrice = item.mrpLabel,
                        canPlus = item.canAdd,
                        onMinus = { viewModel.shorter(item.serviceId) },
                        onPlus = { viewModel.longer(item.serviceId) },
                        stepLabels = StepLabels(t("service.less.named", "name" to item.name), t("service.more.named", "name" to item.name)),
                    )
                }
            }
            quote?.problem?.let { problem -> item { Notice(t["cart.problem"], problem, Tone.Warning) } }
            state.quoteError?.let { error -> item { Notice(t["cart.quoteFailed"], error, Tone.Warning) } }

            // Goes well with
            val inCart = state.items.map { it.serviceId }.toSet()
            val pairs: List<StoreService> = catalogue?.let { c ->
                state.items.flatMap { c[it.serviceId]?.pairsWith.orEmpty() }.distinct().filter { it !in inCart }.mapNotNull { c[it] }
            }.orEmpty()
            if (pairs.isNotEmpty()) {
                item { SectionHeading(t["service.pairs"]) }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                        items(pairs, key = { it.id }) { pair ->
                            PairCard(
                                title = pair.name,
                                image = image(pair.image),
                                price = pair.fromPriceLabel,
                                wasPrice = pair.fromMrpLabel,
                                added = false,
                                onAdd = { viewModel.add(pair) },
                                onOpen = { onOpenService(pair.id) },
                                addLabel = t("service.add.named", "name" to pair.name),
                            )
                        }
                    }
                }
            }

            // The professional asked for ("Book them again"): whether they're free, and taking it back.
            quote?.preferred?.takeIf { state.promo.preferredMaidId != null }?.let { preferred ->
                item {
                    InfoCard(
                        title = t("cart.preferred.title", "name" to preferred.name),
                        icon = AppIcons.Person,
                        subtitle = preferred.note,
                        trailing = {
                            com.maidondemand.design.components.SmallButton(t["cart.preferred.remove"], onClick = { viewModel.preferProfessional(null) })
                        },
                    )
                }
            }

            // Tip
            quote?.tips?.let { tips ->
                item {
                    InfoCard(title = tips.title, icon = AppIcons.ThumbUp, subtitle = tips.subtitle) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            tips.options.forEach { option ->
                                TipChip(
                                    option.label,
                                    selected = state.tip == option.amount,
                                    onClick = { viewModel.selectTip(option.amount) }, // again takes it off
                                    modifier = Modifier.weight(1f),
                                    tag = option.tag,
                                    enabled = state.checkout.canPay,
                                )
                            }
                        }
                    }
                }
            }

            // Coupon
            quote?.promo?.let { promo ->
                item {
                    val applied = promo.coupon
                    InfoCard(
                        title = applied?.let { t("cart.coupon.applied", "code" to it) } ?: t["cart.coupon.title"],
                        icon = AppIcons.Gift,
                        subtitle = promo.couponProblem ?: promo.couponNote ?: t["cart.coupon.subtitle"],
                        onClick = { choosingCoupon = true },
                        trailing = if (applied != null || promo.couponProblem != null) {
                            { com.maidondemand.design.components.SmallButton(t["cart.coupon.remove"], onClick = viewModel::removeCoupon) }
                        } else {
                            null
                        },
                    )
                }
                // The Pass: theirs to switch on, or one to get.
                promo.pass?.let { pass ->
                    item {
                        if (pass.owned) {
                            InfoCard(title = pass.title, icon = AppIcons.Star, subtitle = pass.problem ?: pass.caption) {
                                ToggleRow(
                                    t["cart.pass.use"],
                                    null,
                                    checked = state.promo.usePass,
                                    onCheckedChange = viewModel::usePass,
                                    enabled = state.checkout.canPay,
                                )
                            }
                        } else {
                            InfoCard(
                                title = pass.title,
                                icon = AppIcons.Star,
                                subtitle = pass.problem ?: pass.caption,
                                onClick = onOpenPass,
                            )
                        }
                    }
                }
            }

            // About
            quote?.about?.let { about ->
                item { InfoCard(about.title, AppIcons.Info, subtitle = about.caption, onClick = { showingAbout = true }) }
            }

            // Bill
            if (quote != null) {
                item {
                    BillCard(
                        rows = quote.lines.map { BillRow(it.label, it.value, it.strike, it.info) },
                        totalLabel = quote.total.label,
                        totalValue = quote.total.value,
                        headline = t("cart.bill.headline", "amount" to quote.total.value),
                        savings = quote.savings,
                    )
                }
            }

            // How to pay
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    SectionTitle(t["cart.payWith"])
                    ChipGroup {
                        PaymentMethod.entries.forEach { method ->
                            ChoiceChip(
                                t["cart.method.${method.name}"],
                                state.checkout.method == method,
                                { viewModel.selectMethod(method) },
                                enabled = state.checkout.canPay,
                            )
                        }
                    }
                    Text(t["cart.demoNote"], style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
                }
            }

            // What went wrong, if anything
            state.checkout.failure?.let { failure ->
                item {
                    Notice(
                        t["checkout.failure.${failure.name}.title"],
                        state.checkout.failureDetail ?: t["checkout.failure.${failure.name}.body"],
                        Tone.Negative,
                    ) {
                        if (failure.name == "PAYMENT_UNKNOWN") {
                            AppButton(t["cart.checkStatus"], onClick = { viewModel.checkStatus() })
                        }
                        if (failure.needsNewSlot) {
                            AppButton(t["cart.pickTime"], onClick = onPickTime)
                        }
                    }
                }
            }
        }
    }
}

/** Coupons: type a code, or pick one on offer. The bill then shows what it took off, or why it can't. */
@Composable
fun CouponSheet(viewModel: CartViewModel, state: CartUiState, onDismiss: () -> Unit) {
    val t = words()
    var code by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { viewModel.loadOffers() }
    AppBottomSheet(onDismiss = onDismiss, title = t["coupons.title"]) { dismiss ->
        AppTextField(
            value = code,
            onValueChange = { text -> code = text.filter(Char::isLetterOrDigit).uppercase().take(20) },
            label = t["coupons.code"],
            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
            onDone = { if (code.isNotBlank()) dismiss { viewModel.applyCoupon(code) } },
        )
        AppButton(
            t["coupons.apply"],
            onClick = { dismiss { viewModel.applyCoupon(code) } },
            enabled = code.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        when (val offers = state.offers) {
            null, is com.maidondemand.core.ui.Load.Loading -> Skeleton(Modifier.fillMaxWidth().height(56.dp))
            is com.maidondemand.core.ui.Load.Failed ->
                Notice(t["coupons.failed"], offers.error.message.orEmpty(), Tone.Warning) {
                    AppButton(t["common.retry"], onClick = viewModel::loadOffers)
                }
            is com.maidondemand.core.ui.Load.Ready -> {
                if (offers.value.isEmpty()) {
                    Text(t["coupons.none"], style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                } else {
                    SectionTitle(t["coupons.available"])
                    offers.value.forEach { offer ->
                        ActionRow(
                            title = "${offer.code}: ${offer.title}",
                            subtitle = listOfNotNull(offer.description?.ifBlank { null }, offer.conditions).joinToString(" "),
                            icon = AppIcons.Gift,
                            actionLabel = if (state.promo.coupon == offer.code) t["coupons.applied"] else t["coupons.apply"],
                            onAction = { dismiss { viewModel.applyCoupon(offer.code) } },
                        )
                    }
                }
            }
        }
    }
}
