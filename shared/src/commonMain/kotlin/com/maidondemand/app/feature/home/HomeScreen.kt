package com.maidondemand.app.feature.home

import com.maidondemand.app.feature.rating.FavouritesViewModel
import com.maidondemand.app.feature.rating.PendingRatingPrompt
import com.maidondemand.app.feature.rating.RatingViewModel
import com.maidondemand.app.feature.rating.YourProfessionals
import com.maidondemand.app.feature.tracking.LiveVisitStrip
import com.maidondemand.app.feature.tracking.LiveVisitViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.datetime.TimeZone
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.feature.cart.CartViewModel
import com.maidondemand.app.feature.place.AddressSheet
import com.maidondemand.app.feature.place.NotServedNotice
import com.maidondemand.app.feature.place.PlaceViewModel
import com.maidondemand.app.ui.image
import com.maidondemand.app.ui.words
import com.maidondemand.core.store.StoreService
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.CartBar
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.HeaderButton
import com.maidondemand.design.components.ActionRow
import com.maidondemand.design.components.SignOffWordmark
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.HomeHero
import com.maidondemand.design.components.ServiceGridSkeleton
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.OfferCard
import com.maidondemand.design.components.SectionHeading
import com.maidondemand.design.components.TaskTile
import com.maidondemand.design.components.StepLabels
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing

/**
 * Home, as Pronto's: the address and the wallet, gift and profile buttons on green; "One professional, n
 * home services"; Instant and Schedule; every task with an add button; the greyed-out sign-off; and the cart bar.
 * All of it is the server's.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    cart: CartViewModel,
    places: PlaceViewModel,
    onOpenService: (String) -> Unit,
    onOpenCart: () -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenMoney: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenMap: () -> Unit,
    ratings: RatingViewModel? = null,
    favourites: FavouritesViewModel? = null,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    /** The visit in motion, for the live bar; null leaves the bar out. */
    live: LiveVisitViewModel? = null,
    onOpenBooking: (bookingId: String) -> Unit = {},
    /** "Choose your professional": search, see who's free and book one yourself. Null leaves the entry out. */
    onOpenFind: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val cartState by cart.state.collectAsStateWithLifecycle()
    val placeState by places.state.collectAsStateWithLifecycle()
    val t = words()
    val rateState = ratings?.state?.collectAsStateWithLifecycle()?.value
    val favState = favourites?.state?.collectAsStateWithLifecycle()?.value
    val liveVisit = live?.visit?.collectAsStateWithLifecycle()?.value
    var picking by rememberSaveable { mutableStateOf(false) }
    var hint by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refresh()
        ratings?.load()
        favourites?.load()
    }
    // Back on Home: who is coming may have changed; the bar follows them only while Home is on screen.
    LifecycleResumeEffect(live) {
        live?.load()
        live?.setVisible(true)
        onPauseOrDispose { live?.setVisible(false) }
    }
    LaunchedEffect(placeState.current) { picking = false }
    LaunchedEffect(cartState.items.isEmpty()) { if (cartState.items.isNotEmpty()) hint = false }

    if (picking) AddressSheet(places, placeState, onDismiss = { picking = false }, onOpenMap = onOpenMap)

    val home = state.home.valueOrNull
    val catalogue = state.catalogue
    val noPlace = state.place == null

    AppScaffold(
        topBar = {},
        bottomBar = {
            val quote = cartState.quote
            // Both float over the page, slim and stacked: the visit in motion above the cart.
            if (liveVisit != null || !cartState.isEmpty) Column(
                Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                liveVisit?.let { LiveVisitStrip(it, onOpenBooking) }
                if (!cartState.isEmpty) CartBar(
                    title = quote?.summary?.title ?: t["cart.bar.loading"],
                    subtitle = quote?.summary?.subtitle,
                    image = image(quote?.items?.firstOrNull()?.image ?: catalogue?.get(cartState.items.first().serviceId)?.image),
                    action = t["cart.go"],
                    onAction = { onOpenCart() },
                )
            }
        },
    ) { padding ->
        PullToRefresh(state.refreshing, onRefresh = { viewModel.pull(); live?.load() }, modifier = Modifier.fillMaxSize(), underStatusBar = true) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + Spacing.l),
                verticalArrangement = Arrangement.spacedBy(Spacing.l),
            ) {
                item(key = "hero") {
                    HomeHero(
                        title = if (noPlace) t["home.noPlace.title"] else home?.header?.title ?: state.place?.title.orEmpty(),
                        subtitle = if (noPlace) t["home.noPlace.subtitle"] else home?.header?.subtitle ?: state.place?.subtitle,
                        onAddressClick = { picking = true },
                        addressClickLabel = t["home.changeAddress"],
                        headline = home?.hero?.title.orEmpty(),
                        actions = {
                            HeaderButton(AppIcons.Wallet, t["home.wallet"], onOpenMoney, badge = home?.wallet?.badge)
                            HeaderButton(AppIcons.Gift, t["home.gift"], onOpenMoney, badge = home?.gift?.badge)
                            HeaderButton(AppIcons.Person, t["home.profile"], onOpenProfile)
                        },
                        offers = {
                            val instant = home?.instant
                            OfferCard(
                                title = instant?.title ?: t["home.instant"],
                                icon = AppIcons.Bolt,
                                caption = instant?.caption,
                                enabled = instant?.available == true,
                                onClick = { if (cartState.isEmpty) hint = true else { cart.chooseInstant(); onOpenCart() } },
                                modifier = Modifier.weight(1f),
                            )
                            OfferCard(
                                title = home?.schedule?.title ?: t["home.schedule"],
                                icon = AppIcons.Calendar,
                                action = home?.schedule?.action,
                                onClick = { if (cartState.isEmpty) hint = true else onOpenSchedule() },
                                modifier = Modifier.weight(1f),
                            )
                        },
                    )
                }
                if (hint) {
                    item(key = "hint") { Notice(t["home.hint.title"], t["home.hint.body"], Tone.Info, Modifier.padding(horizontal = Spacing.screen)) }
                }
                // After a visit: rate it, and book favourite professionals again.
                if (ratings != null && (rateState?.pending?.isNotEmpty() == true || rateState?.thanked == true || rateState?.draft != null)) {
                    item(key = "rate") {
                        Column(Modifier.padding(horizontal = Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            PendingRatingPrompt(ratings)
                        }
                    }
                }
                if (favourites != null && favState?.favourites?.isNotEmpty() == true) {
                    item(key = "favourites") {
                        Column(Modifier.padding(horizontal = Spacing.screen)) {
                            YourProfessionals(favourites, zone) { pro ->
                                cart.replaceWith(pro.lastItems)
                                cart.preferProfessional(pro.maidId)
                                onOpenCart()
                            }
                        }
                    }
                }
                // Choosing a professional yourself, besides the cart (which lets the server pick): where we serve.
                if (onOpenFind != null && home != null && home.notice == null) {
                    item(key = "find") {
                        SurfaceCard(Modifier.padding(horizontal = Spacing.screen)) {
                            ActionRow(
                                title = t["home.find.title"],
                                subtitle = t["home.find.subtitle"],
                                icon = AppIcons.People,
                                onClick = onOpenFind,
                            )
                        }
                    }
                }
                home?.notice?.let { notice ->
                    item(key = "notice") {
                        val address = state.place
                        NotServedNotice(
                            title = notice.title,
                            body = notice.body,
                            action = notice.action,
                            waitlisted = places.onWaitlist(address?.cityId, address?.pincode.orEmpty()),
                            error = placeState.waitlistError,
                            onNotify = { places.notifyMe(address?.cityId, address?.pincode.orEmpty()) },
                            modifier = Modifier.padding(horizontal = Spacing.screen),
                        )
                    }
                }
                val failed = state.home as? Load.Failed
                if (failed != null && home == null) {
                    item(key = "failed") {
                        FailedState(failed.isOffline, failed.message, onRetry = viewModel::refresh, modifier = Modifier.padding(Spacing.screen))
                    }
                }
                if (home == null || catalogue == null) {
                    if (failed == null) item(key = "loading") { ServiceGridSkeleton() }
                } else {
                    home.sections.forEachIndexed { index, section ->
                        item(key = "section-$index") {
                            SectionHeading(section.title, Modifier.padding(horizontal = Spacing.screen), subtitle = section.subtitle)
                        }
                        val services = section.serviceIds.mapNotNull { catalogue[it] }
                        items(services.chunked(3), key = { row -> "row-$index-${row.first().id}" }) { row ->
                            TaskRow(row, cart, cartState.items.associate { it.serviceId to it.minutes }, onOpenService)
                        }
                    }
                    home.signOff?.let { signOff ->
                        item(key = "sign-off") {
                            SignOffWordmark(signOff.wordmark, Modifier.padding(horizontal = Spacing.screen))
                        }
                    }
                }
            }
        }
    }
}

/** Three tasks side by side, each with its add button or length stepper. */
@Composable
private fun TaskRow(row: List<StoreService>, cart: CartViewModel, inCart: Map<String, Int>, onOpenService: (String) -> Unit) {
    val t = words()
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.screen), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
        row.forEach { service ->
            val minutes = inCart[service.id]
            val chosen = minutes?.let { m -> service.durations.firstOrNull { it.minutes == m } }
            TaskTile(
                title = service.name,
                image = image(service.image),
                price = chosen?.priceLabel ?: service.fromPriceLabel,
                wasPrice = chosen?.mrpLabel ?: service.fromMrpLabel,
                rating = service.ratingLabel,
                badge = service.badge,
                minutes = minutes?.toString(),
                minutesCaption = t["home.minutes"],
                canPlus = minutes == null || cart.canLengthen(service),
                onOpen = { onOpenService(service.id) },
                onAdd = { cart.add(service) },
                onMinus = { cart.shorter(service) },
                onPlus = { cart.longer(service) },
                addLabel = t("service.add.named", "name" to service.name),
                modifier = Modifier.weight(1f),
                stepLabels = StepLabels(t("service.less.named", "name" to service.name), t("service.more.named", "name" to service.name)),
            )
        }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

