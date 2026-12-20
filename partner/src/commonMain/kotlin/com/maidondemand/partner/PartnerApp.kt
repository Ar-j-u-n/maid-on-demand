package com.maidondemand.partner

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.navigation.NavBackStackEntry
import com.maidondemand.design.components.hiddenFromAccessibility
import com.maidondemand.design.motion.PageMotion
import com.maidondemand.core.partner.HouseholdRatingApi
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.maidondemand.core.partner.PartnerStage
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.design.catalogue.ComponentCatalogue
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.BarItem
import com.maidondemand.design.components.BottomNavLayout
import com.maidondemand.design.components.BottomNav
import com.maidondemand.design.theme.MaidTheme
import com.maidondemand.partner.camera.VisitCamera
import com.maidondemand.partner.location.PositionSource
import com.maidondemand.partner.resources.Res
import com.maidondemand.partner.screens.AvailabilityScreen
import com.maidondemand.partner.screens.EarningsScreen
import com.maidondemand.partner.screens.JobsScreen
import com.maidondemand.partner.screens.JoinScreen
import com.maidondemand.partner.screens.PartnerAccountScreen
import com.maidondemand.partner.screens.PartnerLoginScreen
import com.maidondemand.partner.screens.VisitScreen
import kotlinx.serialization.Serializable

@Serializable data object SignInRoute
@Serializable data object JoinRoute
@Serializable data object JobsRoute
@Serializable data class VisitRoute(val bookingId: String)
@Serializable data object AvailabilityRoute
@Serializable data object EarningsRoute
@Serializable data object AccountRoute
@Serializable data object DesignSystemRoute

private fun NavDestination?.tabKey(): String? = when {
    this == null -> null
    hasRoute<JobsRoute>() -> "jobs"
    hasRoute<AvailabilityRoute>() -> "availability"
    hasRoute<EarningsRoute>() -> "earnings"
    hasRoute<AccountRoute>() -> "account"
    else -> null
}

// Page transitions: see PageMotion. Tabs cross-fade; every other page slides, for the gesture too.
private fun AnimatedContentTransitionScope<NavBackStackEntry>.betweenTabs() =
    initialState.destination.tabKey() != null && targetState.destination.tabKey() != null

/**
 * The partner app: the same design system and glass tab bar as the customer app. [positions] is the phone's location
 * (from the activity or view controller, which own the permission prompt): shared with the customer while on the way,
 * and sent with "I've arrived" and each visit photo. [camera] takes the visit's before and after photos.
 */
@Composable
fun PartnerApp(
    graph: PartnerGraph,
    positions: PositionSource = PositionSource.Unavailable,
    camera: VisitCamera = VisitCamera.Unavailable,
) {
    // Live updates only while the app is on screen.
    LifecycleResumeEffect(graph) {
        graph.setOnScreen(true)
        onPauseOrDispose { graph.setOnScreen(false) }
    }
    MaidTheme {
        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val tab = entry?.destination.tabKey()
        val newCount = remember { graph.newJobs }.collectAsStateWithLifecycle().value

        val blocked = graph.updates?.state?.collectAsStateWithLifecycle()?.value?.blocking == true
        Box(Modifier.fillMaxSize()) {
            // Behind a hard update the app is out of reach: the page stops taps, this stops screen readers.
            BottomNavLayout(
                showBar = tab != null,
                modifier = Modifier.hiddenFromAccessibility(blocked),
                bar = {
                    BottomNav(
                        items = listOf(
                            BarItem("jobs", "Jobs", AppIcons.Jobs, badge = newCount.takeIf { it > 0 }?.toString()),
                            BarItem("availability", "Availability", AppIcons.Calendar),
                            BarItem("earnings", "Earnings", AppIcons.Star),
                            BarItem("account", "Account", AppIcons.Account),
                        ),
                        selectedKey = tab ?: "",
                        onSelect = { nav.openTab(it.key) },
                    )
                },
            ) {
                PartnerNavHost(graph, nav, positions, camera)
            }
            // Over everything, the tab bar included: an app too old to work must say so wherever it is.
            graph.updates?.let { PartnerUpdatePrompts(it, onEndPretend = { graph.setPretendUpdate(UpdateKind.NONE) }) }
        }
    }
}

private fun NavHostController.openTab(key: String) {
    if (key == "jobs") {
        popBackStack<JobsRoute>(inclusive = false)
        return
    }
    val route: Any = when (key) {
        "availability" -> AvailabilityRoute
        "earnings" -> EarningsRoute
        else -> AccountRoute
    }
    navigate(route) {
        popUpTo<JobsRoute> { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun PartnerNavHost(graph: PartnerGraph, nav: NavHostController, positions: PositionSource, camera: VisitCamera) {
    val session = graph.session
    val start: Any = remember {
        when {
            session.maidId.value != null -> JobsRoute
            session.signedIn.value -> JoinRoute
            else -> SignInRoute
        }
    }
    val signedIn by session.signedIn.collectAsStateWithLifecycle()
    val maidId by session.maidId.collectAsStateWithLifecycle()
    val profile by session.profile.collectAsStateWithLifecycle()
    val home by session.home.collectAsStateWithLifecycle()
    // After a cold start: where the application stands (an approved professional may since have been paused).
    LaunchedEffect(signedIn) { if (signedIn && home == null) runCatching { session.loadHome() } }
    // Fill in the profile (name, hours) after a cold start; the screens work from the id meanwhile.
    LaunchedEffect(maidId) { if (maidId != null && profile == null) runCatching { session.refresh() } }
    // Signed out from elsewhere (the server ended the session, or the account was deleted): back to sign-in.
    LaunchedEffect(signedIn) {
        if (!signedIn && nav.currentDestination?.hasRoute<SignInRoute>() == false) {
            nav.navigate(SignInRoute) { popUpTo(0) { inclusive = true } }
        }
    }
    // No longer approved (paused): the jobs tabs close and the status shows instead.
    LaunchedEffect(home?.stage) {
        val stage = home?.stage ?: return@LaunchedEffect
        if (signedIn && stage != PartnerStage.APPROVED && nav.currentDestination?.tabKey() != null) {
            nav.navigate(JoinRoute) { popUpTo(0) { inclusive = true } }
        }
    }

    NavHost(
        nav,
        startDestination = start,
        enterTransition = { PageMotion.enter(betweenTabs()) },
        exitTransition = { PageMotion.exit(betweenTabs()) },
        popEnterTransition = { PageMotion.popEnter(betweenTabs()) },
        popExitTransition = { PageMotion.popExit(betweenTabs()) },
        predictivePopEnterTransition = { PageMotion.popEnter(betweenTabs()) },
        predictivePopExitTransition = { PageMotion.popExit(betweenTabs()) },
    ) {
        composable<SignInRoute> {
            PartnerLoginScreen(
                viewModel { PartnerLoginViewModel(session, graph.clock) },
                graph,
                onSignedIn = {
                    val next: Any = if (session.maidId.value != null) JobsRoute else JoinRoute
                    nav.navigate(next) { popUpTo<SignInRoute> { inclusive = true } }
                },
            )
        }
        composable<JoinRoute> {
            JoinScreen(
                viewModel { JoinViewModel(graph.api, session) },
                viewModel { AccountViewModel(graph.api, session) },
                session,
                graph.clock,
                onApproved = { nav.navigate(JobsRoute) { popUpTo(0) { inclusive = true } } },
                onSignedOut = { nav.navigate(SignInRoute) { popUpTo(0) { inclusive = true } } },
                papers = viewModel { PapersViewModel(graph.api, ownMobile = { session.mobile }, readSample = { Res.readBytes(it) }) },
            )
        }
        composable<JobsRoute> {
            val id = maidId ?: return@composable
            val vm = viewModel { JobsViewModel(graph.api, id, graph.clock, changes = graph.liveChanges) }
            val jobs by vm.state.collectAsStateWithLifecycle()
            LaunchedEffect(jobs.jobs) { graph.publishNewJobs(jobs.jobs.valueOrNull?.new?.size ?: 0) }
            JobsScreen(
                vm,
                graph.clock,
                greeting = profile?.let { "Hi, ${it.firstName}" } ?: "Jobs",
                onOpen = { nav.navigate(VisitRoute(it.bookingId)) },
            )
        }
        composable<VisitRoute> { e ->
            val id = maidId ?: return@composable
            val route = e.toRoute<VisitRoute>()
            VisitScreen(
                viewModel { VisitViewModel(graph.api, id, route.bookingId, graph.clock, graph.liveChanges) },
                graph.clock,
                commissionNote = "After the platform's commission. Withdraw it from Earnings (simulated).",
                onBack = { nav.popBackStack() },
                household = (graph.api as? HouseholdRatingApi)?.let { api -> viewModel { HouseholdRatingViewModel(api, id, route.bookingId) } },
                changes = viewModel { VisitChangesViewModel(graph.visitChanges, route.bookingId, graph.liveChanges, positions) },
                photos = viewModel { VisitPhotosViewModel(graph.api, route.bookingId, camera, positions) },
            )
        }
        composable<AvailabilityRoute> {
            AvailabilityScreen(viewModel { AvailabilityViewModel(graph.api, session, graph.liveChanges) })
        }
        composable<EarningsRoute> {
            val id = maidId ?: return@composable
            EarningsScreen(viewModel { EarningsViewModel(graph.api, id, graph.clock) }, graph.clock, viewModel { UpiViewModel(graph.api, id) })
        }
        composable<AccountRoute> {
            PartnerAccountScreen(
                graph,
                profile,
                viewModel { AccountViewModel(graph.api, session) },
                onOpenDesignSystem = { nav.navigate(DesignSystemRoute) },
                onSignedOut = { nav.navigate(SignInRoute) { popUpTo(0) { inclusive = true } } },
                upi = maidId?.let { id -> viewModel { UpiViewModel(graph.api, id) } },
            )
        }
        composable<DesignSystemRoute> {
            ComponentCatalogue(onBack = { nav.popBackStack() })
        }
    }
}
