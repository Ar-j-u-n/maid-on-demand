package com.maidondemand.app

import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.animation.AnimatedContentTransitionScope
import com.maidondemand.design.components.hiddenFromAccessibility
import com.maidondemand.design.motion.PageMotion
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.maidondemand.app.feature.tracking.LiveVisitViewModel
import com.maidondemand.app.feature.tracking.VisitTrackingViewModel
import com.maidondemand.app.feature.account.AccountScreen
import com.maidondemand.app.feature.bookings.BookingDetailScreen
import com.maidondemand.app.feature.bookings.BookingChangesViewModel
import com.maidondemand.app.feature.bookings.BookingDetailViewModel
import com.maidondemand.app.feature.bookings.BookingsScreen
import com.maidondemand.app.feature.bookings.BookingsViewModel
import com.maidondemand.app.feature.cart.CartScreen
import com.maidondemand.app.feature.cart.CartViewModel
import com.maidondemand.app.feature.cart.ScheduleScreen
import com.maidondemand.app.feature.confirmation.ConfirmationScreen
import com.maidondemand.app.feature.confirmation.ConfirmationViewModel
import com.maidondemand.app.feature.devtools.DevToolsScreen
import com.maidondemand.app.feature.help.BookingHelpSection
import com.maidondemand.app.feature.help.BookingHelpViewModel
import com.maidondemand.app.feature.help.HelpScreen
import com.maidondemand.app.feature.help.HelpViewModel
import com.maidondemand.app.feature.home.HomeScreen
import com.maidondemand.app.feature.home.HomeViewModel
import com.maidondemand.app.feature.login.LoginScreen
import com.maidondemand.app.feature.login.LoginViewModel
import com.maidondemand.app.feature.money.GiftCardsViewModel
import com.maidondemand.app.feature.rating.FavouritesViewModel
import com.maidondemand.app.feature.rating.RatingViewModel
import com.maidondemand.app.feature.money.MoneyScreen
import com.maidondemand.app.feature.money.MoneyViewModel
import com.maidondemand.app.feature.pass.PassScreen
import com.maidondemand.app.feature.pass.PassViewModel
import com.maidondemand.app.feature.place.LocationScreen
import com.maidondemand.app.feature.place.PlaceViewModel
import com.maidondemand.app.feature.pros.ProfessionalScreen
import com.maidondemand.app.feature.pros.ProfessionalViewModel
import com.maidondemand.app.feature.pros.ResultsScreen
import com.maidondemand.app.feature.pros.ResultsViewModel
import com.maidondemand.app.feature.pros.ReviewPayScreen
import com.maidondemand.app.feature.pros.ReviewPayViewModel
import com.maidondemand.app.feature.pros.SearchScreen
import com.maidondemand.app.feature.pros.SearchViewModel
import com.maidondemand.app.feature.pros.serviceOrNull
import com.maidondemand.app.feature.pros.toQuery
import com.maidondemand.app.feature.pros.toRoute
import com.maidondemand.app.feature.service.ServiceScreen
import com.maidondemand.app.feature.update.UpdatePrompts
import com.maidondemand.app.navigation.AccountRoute
import com.maidondemand.app.navigation.BookingDetailRoute
import com.maidondemand.app.navigation.BookingsRoute
import com.maidondemand.app.navigation.CartRoute
import com.maidondemand.app.navigation.ConfirmationRoute
import com.maidondemand.app.navigation.DesignSystemRoute
import com.maidondemand.app.navigation.DevToolsRoute
import com.maidondemand.app.navigation.FindRoute
import com.maidondemand.app.navigation.HelpRoute
import com.maidondemand.app.navigation.HomeRoute
import com.maidondemand.app.navigation.LocationRoute
import com.maidondemand.app.navigation.LoginRoute
import com.maidondemand.app.navigation.MoneyRoute
import com.maidondemand.app.navigation.PassRoute
import com.maidondemand.app.navigation.ProfessionalRoute
import com.maidondemand.app.navigation.ResultsRoute
import com.maidondemand.app.navigation.ReviewPayRoute
import com.maidondemand.app.navigation.ScheduleRoute
import com.maidondemand.app.navigation.PaymentRoute
import com.maidondemand.app.feature.payment.PaymentScreen
import com.maidondemand.app.feature.payment.PaymentViewModel
import com.maidondemand.core.format.rupees
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.app.navigation.ServiceRoute
import com.maidondemand.app.ui.LocalCopy
import com.maidondemand.app.ui.LocalImages
import com.maidondemand.app.ui.components.StatusBanners
import com.maidondemand.app.ui.words
import com.maidondemand.core.location.PlaceFinder
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.Copy
import com.maidondemand.core.store.MapConfig
import com.maidondemand.design.catalogue.ComponentCatalogue
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.BarItem
import com.maidondemand.design.components.BottomNav
import com.maidondemand.design.components.BottomNavLayout
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.MessageState
import com.maidondemand.design.components.RemoteImages
import com.maidondemand.design.theme.MaidTheme
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

private fun NavDestination?.tabKey(): String? = when {
    this == null -> null
    hasRoute<HomeRoute>() -> "home"
    hasRoute<BookingsRoute>() -> "bookings"
    hasRoute<AccountRoute>() -> "profile"
    else -> null
}

/**
 * The customer app. Everything it says and sells comes from the maid-booking server; until the server's
 * words have arrived once, it shows a short start-up screen. [placeFinder] is the platform's "where am I".
 */
@Composable
fun App(graph: AppGraph, placeFinder: PlaceFinder = PlaceFinder.Unavailable) {
    // Live updates only while the app is on screen.
    LifecycleResumeEffect(graph) {
        graph.setOnScreen(true)
        onPauseOrDispose { graph.setOnScreen(false) }
    }
    MaidTheme {
        val boot by graph.storefront.bootstrap.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        var bootFailed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            bootFailed = runCatching { graph.storefront.refreshBootstrap() }.isFailure && graph.storefront.bootstrap.value == null
        }
        val map = boot?.config?.map ?: MapConfig()
        RemoteImages(map.userAgent)
        CompositionLocalProvider(
            LocalCopy provides (boot?.copy?.let(::Copy) ?: Copy.Offline),
            LocalImages provides graph.storefront::image,
        ) {
            val blocked = graph.updates?.state?.collectAsStateWithLifecycle()?.value?.blocking == true
            Box(Modifier.fillMaxSize()) {
                // Behind a hard update the app is out of reach: the page stops taps, this stops screen readers.
                Box(Modifier.fillMaxSize().hiddenFromAccessibility(blocked)) {
                    when {
                        boot != null -> Shop(graph, placeFinder, map)
                        bootFailed -> MessageState(
                            Copy.Offline["boot.unreachable.title"],
                            Copy.Offline["boot.unreachable.body"],
                            Modifier.fillMaxSize(),
                            actionLabel = Copy.Offline["boot.retry"],
                            onAction = {
                                bootFailed = false
                                scope.launch { bootFailed = runCatching { graph.storefront.refreshBootstrap() }.isFailure }
                            },
                        )
                        else -> LoadingState(Modifier.fillMaxSize())
                    }
                }
                // Over everything, start-up and failure included: an app too old to work must still say so.
                graph.updates?.let { UpdatePrompts(it, onEndPretend = { graph.simulation.setUpdatePrompt(null) }) }
            }
        }
    }
}

/**
 * Review and pay's ViewModel, kept on its own back stack [entry]: the payment page above it asks for the same one.
 * Null when the route can't be read.
 */
@Composable
private fun reviewPayViewModel(graph: AppGraph, entry: NavBackStackEntry): ReviewPayViewModel? {
    val route = entry.toRoute<ReviewPayRoute>()
    val service = serviceOrNull(route.service)
    val start = runCatching { Instant.parse(route.start) }.getOrNull()
    if (service == null || start == null) return null
    return viewModel(viewModelStoreOwner = entry) {
        ReviewPayViewModel(
            route.professionalId, service, start, graph.catalog, graph.bookings, graph.session, graph.place,
            graph.ids, graph.connectivity, graph.clock, createSavedStateHandle(),
        )
    }
}

@Composable
private fun Shop(graph: AppGraph, placeFinder: PlaceFinder, map: MapConfig) {
    val nav = rememberNavController()
    val t = words()
    // App-wide: Home, service pages, the cart and Profile share one address book and one cart.
    val places: PlaceViewModel = viewModel {
        PlaceViewModel(graph.places, graph.place, placeFinder, graph.storeApi) { map.fallback }
    }
    val cart: CartViewModel = viewModel {
        CartViewModel(graph.cart, graph.storefront, graph.storeApi, graph.place, graph.bookings, graph.ids, graph.connectivity)
    }
    val signedIn by graph.session.session.collectAsStateWithLifecycle()
    LaunchedEffect(signedIn?.customerId) { if (signedIn != null) places.refresh() }
    val settings by graph.simulation.settings.collectAsStateWithLifecycle()
    val entry by nav.currentBackStackEntryAsState()
    val tab = entry?.destination.tabKey()
    val showBanner = settings.offline || !settings.isQuiet || settings.latency == Latency.SLOW
    val tabs = listOf(
        BarItem("home", t["nav.home"], AppIcons.Home),
        BarItem("bookings", t["nav.bookings"], AppIcons.Bookings),
        BarItem("profile", t["nav.profile"], AppIcons.Person),
    )

    BottomNavLayout(
        showBar = tab != null,
        bar = { BottomNav(items = tabs, selectedKey = tab ?: "", onSelect = { nav.openTab(it.key) }) },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (showBanner) {
                Box(Modifier.statusBarsPadding()) {
                    StatusBanners(settings, serverUrl = graph.serverUrl, onOpenDevTools = { nav.navigate(DevToolsRoute) { launchSingleTop = true } })
                }
            }
            AppNavHost(
                graph, nav, places, cart, map,
                if (showBanner) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier,
            )
        }
    }
}

/** Tabs keep their own back stacks: switching away and back returns to where you were. */
private fun NavHostController.openTab(key: String) {
    when (key) {
        "home" -> if (!popBackStack<HomeRoute>(inclusive = false)) navigate(HomeRoute)
        "bookings" -> navigate(BookingsRoute) { tabOptions() }
        "profile" -> navigate(AccountRoute) { tabOptions() }
    }
}

private fun androidx.navigation.NavOptionsBuilder.tabOptions() {
    popUpTo<HomeRoute> { saveState = true }
    launchSingleTop = true
    restoreState = true
}

// Page transitions: see PageMotion. Tabs cross-fade; every other page slides, for the gesture too.
private fun AnimatedContentTransitionScope<NavBackStackEntry>.betweenTabs() =
    initialState.destination.tabKey() != null && targetState.destination.tabKey() != null

@Composable
private fun AppNavHost(
    graph: AppGraph,
    nav: NavHostController,
    places: PlaceViewModel,
    cart: CartViewModel,
    map: MapConfig,
    modifier: Modifier,
) {
    val start: Any = remember { if (graph.session.session.value != null) HomeRoute else LoginRoute }
    val zone = graph.clock.zone
    val session by graph.session.session.collectAsStateWithLifecycle()
    // Signed out from elsewhere (the server ended the session): back to sign-in, with nothing behind it.
    LaunchedEffect(session) {
        if (session == null && nav.currentDestination?.hasRoute<LoginRoute>() == false) {
            nav.navigate(LoginRoute) { popUpTo(0) { inclusive = true } }
        }
    }

    NavHost(
        nav,
        startDestination = start,
        modifier = modifier,
        enterTransition = { PageMotion.enter(betweenTabs()) },
        exitTransition = { PageMotion.exit(betweenTabs()) },
        popEnterTransition = { PageMotion.popEnter(betweenTabs()) },
        popExitTransition = { PageMotion.popExit(betweenTabs()) },
        predictivePopEnterTransition = { PageMotion.popEnter(betweenTabs()) },
        predictivePopExitTransition = { PageMotion.popExit(betweenTabs()) },
    ) {
        composable<LoginRoute> {
            LoginScreen(
                viewModel { LoginViewModel(graph.session, graph.clock, createSavedStateHandle()) },
                onLoggedIn = { nav.navigate(HomeRoute) { popUpTo<LoginRoute> { inclusive = true } } },
            )
        }
        composable<HomeRoute> {
            HomeScreen(
                viewModel { HomeViewModel(graph.storefront, graph.storeApi, graph.place, graph.connectivity) },
                cart = cart,
                places = places,
                onOpenService = { nav.navigate(ServiceRoute(it)) },
                onOpenCart = { nav.navigate(CartRoute) },
                onOpenSchedule = { nav.navigate(ScheduleRoute(thenCart = true)) },
                onOpenMoney = { nav.navigate(MoneyRoute) },
                onOpenProfile = { nav.openTab("profile") },
                onOpenMap = { nav.navigate(LocationRoute) { launchSingleTop = true } },
                ratings = viewModel { RatingViewModel(graph.relationshipApi) },
                favourites = viewModel { FavouritesViewModel(graph.relationshipApi) },
                zone = zone,
                live = viewModel { LiveVisitViewModel(graph.bookingChanges, graph.liveChanges) },
                onOpenBooking = { nav.navigate(BookingDetailRoute(it)) },
                onOpenFind = { nav.navigate(FindRoute()) },
            )
        }
        composable<ServiceRoute> { entry ->
            val route = entry.toRoute<ServiceRoute>()
            ServiceScreen(
                serviceId = route.serviceId,
                cityId = graph.place.cityId,
                storefront = graph.storefront,
                cart = cart,
                onBack = { nav.popBackStack() },
                onOpenService = { nav.navigate(ServiceRoute(it)) },
                onOpenCart = { nav.navigate(CartRoute) },
                onFindProfessionals = { service -> nav.navigate(FindRoute(service)) },
            )
        }
        // Choosing a professional yourself: search, who matches, their profile, review and pay.
        composable<FindRoute> { entry ->
            val route = entry.toRoute<FindRoute>()
            SearchScreen(
                viewModel { SearchViewModel(graph.place, graph.clock, createSavedStateHandle(), route.service?.let(::serviceOrNull)) },
                onBack = { nav.popBackStack() },
                onSearch = { nav.navigate(it.toRoute()) },
            )
        }
        composable<ResultsRoute> { entry ->
            val query = entry.toRoute<ResultsRoute>().toQuery()
            if (query == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
                return@composable
            }
            ResultsScreen(
                viewModel { ResultsViewModel(query, graph.catalog, graph.connectivity) },
                clock = graph.clock,
                onBack = { nav.popBackStack() },
                onOpen = { id -> nav.navigate(ProfessionalRoute(id, query.service.name, query.date.toString())) },
            )
        }
        composable<ProfessionalRoute> { entry ->
            val route = entry.toRoute<ProfessionalRoute>()
            val service = serviceOrNull(route.service)
            val date = runCatching { LocalDate.parse(route.date) }.getOrNull()
            if (service == null || date == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
                return@composable
            }
            ProfessionalScreen(
                viewModel { ProfessionalViewModel(route.id, service, date, graph.catalog, graph.clock, graph.connectivity, createSavedStateHandle()) },
                clock = graph.clock,
                onBack = { nav.popBackStack() },
                onPickTime = { start -> nav.navigate(ReviewPayRoute(route.id, service.name, start.toString())) },
            )
        }
        composable<ReviewPayRoute> { entry ->
            val viewModel = reviewPayViewModel(graph, entry)
            if (viewModel == null) {
                LaunchedEffect(Unit) { nav.popBackStack() }
                return@composable
            }
            ReviewPayScreen(
                viewModel,
                clock = graph.clock,
                onBack = { nav.popBackStack() },
                onConfirmed = { id -> nav.navigate(ConfirmationRoute(id)) { popUpTo<HomeRoute>() } },
                onPickAnother = { nav.popBackStack() },
                onOpenPayment = { method -> nav.navigate(PaymentRoute(method.name, PaymentRoute.FROM_REVIEW)) { launchSingleTop = true } },
            )
        }
        // The simulated card or UPI page, paying for the cart's checkout or review and pay's.
        composable<PaymentRoute> { entry ->
            val route = entry.toRoute<PaymentRoute>()
            val method = PaymentMethod.entries.firstOrNull { it.name == route.method && it != PaymentMethod.BALANCE }
            val review = if (route.from == PaymentRoute.FROM_REVIEW) {
                remember(entry) { runCatching { nav.getBackStackEntry<ReviewPayRoute>() }.getOrNull() }?.let { reviewPayViewModel(graph, it) }
            } else {
                null
            }
            if (method == null || (route.from == PaymentRoute.FROM_REVIEW && review == null)) {
                LaunchedEffect(Unit) { nav.popBackStack() }
                return@composable
            }
            val pay: (PaymentInstrument) -> Boolean = review?.let { r -> r::payWith } ?: cart::payWith
            val payment = viewModel { PaymentViewModel(method, graph.clock, pay) }
            val onConfirmed: (String) -> Unit = { id -> nav.navigate(ConfirmationRoute(id)) { popUpTo<HomeRoute>() } }
            if (review != null) {
                val state by review.state.collectAsStateWithLifecycle()
                PaymentScreen(
                    payment,
                    amount = state.quote.valueOrNull?.let { rupees(it.total) } ?: "",
                    checkout = state.checkout,
                    onBack = { nav.popBackStack() },
                    onConfirmed = onConfirmed,
                    onCheckStatus = { review.checkStatus() },
                )
            } else {
                val state by cart.state.collectAsStateWithLifecycle()
                PaymentScreen(
                    payment,
                    amount = state.quote?.total?.value ?: "",
                    checkout = state.checkout,
                    onBack = { nav.popBackStack() },
                    onConfirmed = onConfirmed,
                    onCheckStatus = { cart.checkStatus() },
                )
            }
        }
        composable<CartRoute> {
            CartScreen(
                viewModel = cart,
                places = places,
                storefront = graph.storefront,
                onBack = { nav.popBackStack() },
                onOpenService = { nav.navigate(ServiceRoute(it)) },
                onOpenMap = { nav.navigate(LocationRoute) { launchSingleTop = true } },
                onConfirmed = { id -> nav.navigate(ConfirmationRoute(id)) { popUpTo<HomeRoute>() } },
                onOpenPass = { nav.navigate(PassRoute) },
                onPickTime = { nav.navigate(ScheduleRoute(thenCart = false)) },
                onOpenPayment = { method -> nav.navigate(PaymentRoute(method.name, PaymentRoute.FROM_CART)) { launchSingleTop = true } },
            )
        }
        composable<ScheduleRoute> { entry ->
            val route = entry.toRoute<ScheduleRoute>()
            ScheduleScreen(
                viewModel = cart,
                onBack = { nav.popBackStack() },
                onDone = {
                    if (route.thenCart) nav.navigate(CartRoute) { popUpTo<ScheduleRoute> { inclusive = true } }
                    else nav.popBackStack()
                },
            )
        }
        composable<LocationRoute> {
            LocationScreen(places, map, onBack = { nav.popBackStack() })
        }
        composable<ConfirmationRoute> { entry ->
            val route = entry.toRoute<ConfirmationRoute>()
            LaunchedEffect(Unit) { cart.finished() }
            ConfirmationScreen(
                viewModel { ConfirmationViewModel(route.bookingId, graph.bookings, graph.liveChanges) },
                clock = graph.clock,
                onViewBookings = { nav.openTab("bookings") },
                onDone = { nav.popBackStack<HomeRoute>(inclusive = false) },
            )
        }
        composable<BookingsRoute> {
            BookingsScreen(
                viewModel { BookingsViewModel(graph.bookings, graph.connectivity, graph.clock, graph.liveChanges) },
                clock = graph.clock,
                onOpen = { nav.navigate(BookingDetailRoute(it.id)) },
                onBookAgain = { booking ->
                    if (booking.tasks.isNotEmpty()) {
                        cart.replaceWith(booking.tasks.map { CartItem(it.serviceId, it.minutes) })
                        nav.navigate(CartRoute)
                    } else {
                        nav.openTab("home")
                    }
                },
                onBookNow = { nav.openTab("home") },
            )
        }
        composable<BookingDetailRoute> { entry ->
            val route = entry.toRoute<BookingDetailRoute>()
            BookingDetailScreen(
                viewModel { BookingDetailViewModel(route.bookingId, graph.bookings, graph.ids, graph.clock, createSavedStateHandle(), graph.liveChanges) },
                zone = zone,
                onBack = { nav.popBackStack() },
                help = {
                    BookingHelpSection(
                        viewModel { BookingHelpViewModel(route.bookingId, graph.support, graph.ids, createSavedStateHandle()) },
                        zone,
                    )
                },
                ratings = viewModel { RatingViewModel(graph.relationshipApi, route.bookingId) },
                favourites = viewModel { FavouritesViewModel(graph.relationshipApi) },
                changes = viewModel { BookingChangesViewModel(route.bookingId, graph.bookingChanges, graph.ids, createSavedStateHandle(), graph.liveChanges) },
                tracking = viewModel { VisitTrackingViewModel(route.bookingId, graph.bookingChanges, graph.liveChanges) },
                map = map,
            )
        }
        composable<HelpRoute> {
            HelpScreen(
                viewModel { HelpViewModel(graph.support) },
                zone = zone,
                onBack = { nav.popBackStack() },
                onOpenBooking = { nav.navigate(BookingDetailRoute(it)) },
            )
        }
        composable<AccountRoute> {
            AccountScreen(
                graph,
                places = places,
                onOpenBookings = { nav.openTab("bookings") },
                onOpenMoney = { nav.navigate(MoneyRoute) },
                onOpenPass = { nav.navigate(PassRoute) },
                onOpenHelp = { nav.navigate(HelpRoute) },
                onOpenDevTools = { nav.navigate(DevToolsRoute) },
                onOpenDesignSystem = { nav.navigate(DesignSystemRoute) },
                onOpenMap = { nav.navigate(LocationRoute) { launchSingleTop = true } },
                onLoggedOut = { nav.navigate(LoginRoute) { popUpTo(0) { inclusive = true } } },
            )
        }
        composable<MoneyRoute> {
            MoneyScreen(
                viewModel { MoneyViewModel(graph.wallets, graph.ids, createSavedStateHandle()) },
                zone = zone,
                onBack = { nav.popBackStack() },
                giftCards = viewModel { GiftCardsViewModel(graph.relationshipApi, graph.ids, createSavedStateHandle()) },
            )
        }
        composable<PassRoute> {
            PassScreen(
                viewModel { PassViewModel(graph.storeApi, graph.ids, createSavedStateHandle()) },
                zone = zone,
                onBack = { nav.popBackStack() },
            )
        }
        composable<DevToolsRoute> {
            DevToolsScreen(graph, onBack = { nav.popBackStack() }, onOpenDesignSystem = { nav.navigate(DesignSystemRoute) })
        }
        composable<DesignSystemRoute> {
            ComponentCatalogue(onBack = { nav.popBackStack() })
        }
    }
}
