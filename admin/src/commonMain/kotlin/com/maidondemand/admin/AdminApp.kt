package com.maidondemand.admin

import com.maidondemand.core.admin.AdminRelationshipApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminMe
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.admin.PartnerStatus
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.SIGN_IN_CODE_LENGTH
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.SystemIstClock
import com.maidondemand.core.ui.CodeSignIn
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import com.maidondemand.design.components.ActivityRow
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BarItem
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.MessageState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SideNav
import com.maidondemand.design.components.SignInCodeEntry
import com.maidondemand.design.components.RemoteImages
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TextAction
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.WorkspaceLayout
import com.maidondemand.design.motion.MotionLogin
import com.maidondemand.design.theme.MaidTheme
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing

/**
 * The admin portal: sign-in, then the workspace with its side navigation. [navigator] keeps the page in the
 * address bar; [session] holds the admin's token for this browser tab; [clock] says which rule version is in force;
 * [mediaBase] is the server's address, which pictures' paths are relative to.
 */
@Composable
fun AdminApp(api: AdminApi, session: AdminSession, navigator: Navigator, mediaBase: String, clock: AppClock = SystemIstClock()) {
    RemoteImages("MaidOnDemandAdmin")
    MaidTheme {
        val signedIn by session.current.collectAsState()
        if (signedIn == null) {
            SignInScreen(api, session)
        } else {
            Workspace(api, session, navigator, mediaBase, clock)
        }
    }
}

@Composable
private fun SignInScreen(api: AdminApi, session: AdminSession) {
    val scope = rememberCoroutineScope()
    val flow = remember {
        CodeSignIn(
            scope = scope,
            clock = SystemIstClock(),
            request = { api.requestCode(it) },
            verify = { challenge, code -> session.save(api.verifyCode(challenge, code)) },
            message = { it.userMessage() },
        )
    }
    val state by flow.state.collectAsState()
    MotionLogin(
        videoUri = null,
        brand = "Maid on Demand Admin",
        title = "Operations sign-in",
        subtitle = "Review new professionals, help customers and fix bookings.",
    ) {
        if (!state.onCodeStep) {
            AppTextField(
                value = state.mobile,
                onValueChange = flow::onMobileChange,
                label = "Admin mobile number",
                kind = FieldKind.Phone,
                prefix = "+91 ",
                error = state.mobileError,
                help = "We'll text you a code to sign in.",
                enabled = !state.busy,
                onDone = flow::sendCode,
            )
            AppButton("Send code", onClick = flow::sendCode, busy = state.busy)
            BodyText("Demo: the admin number is 9000000099 and the code is $DEMO_SIGN_IN_CODE.", small = true)
        } else {
            SignInCodeEntry(
                sentTo = Labels.mobile(state.mobile),
                code = state.code,
                onCodeChange = flow::onCodeChange,
                onVerify = flow::verifyCode,
                onResend = flow::resend,
                onChangeNumber = flow::changeNumber,
                length = SIGN_IN_CODE_LENGTH,
                error = state.codeError,
                busy = state.busy,
                resendIn = state.resendIn,
                hint = "Demo: the code is $DEMO_SIGN_IN_CODE. The server logs it instead of sending an SMS.",
            )
        }
    }
}

/**
 * Asks the server who is signed in and what their role allows before showing the workspace: the navigation and
 * actions then match what the server lets them do.
 */
@Composable
private fun Workspace(api: AdminApi, session: AdminSession, navigator: Navigator, mediaBase: String, clock: AppClock) {
    val scope = rememberCoroutineScope()
    val meModel = remember { MeModel(api, scope) }
    LaunchedEffect(Unit) { meModel.refresh() }
    val me by meModel.data.collectAsState()
    when (val loaded = me) {
        Load.Loading -> LoadingState(Modifier.fillMaxSize())
        is Load.Failed -> MessageState(
            title = if (loaded.error is ApiError.Forbidden) "No admin role" else "Can't open the portal",
            message = loaded.message,
            modifier = Modifier.fillMaxSize(),
            actionLabel = "Try again",
            onAction = meModel::refresh,
            secondaryLabel = "Sign out",
            onSecondary = {
                val token = session.token()
                scope.launch {
                    if (token != null) runCatching { api.signOut(token) }
                    session.clear()
                }
            },
        )
        is Load.Ready -> CompositionLocalProvider(LocalAdminMe provides loaded.value) {
            RoleWorkspace(api, session, navigator, mediaBase, clock, loaded.value)
        }
    }
}

@Composable
private fun RoleWorkspace(api: AdminApi, session: AdminSession, navigator: Navigator, mediaBase: String, clock: AppClock, me: AdminMe) {
    val page by navigator.page.collectAsState()
    val admin by session.current.collectAsState()
    var waiting by remember { mutableStateOf<Int?>(null) }
    var changes by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(page, changes) {
        waiting = runCatching { api.partners(PartnerStatus.APPLIED, "").size }.getOrNull() ?: waiting
    }
    WorkspaceLayout(
        nav = {
            SideNav(
                brand = "Maid on Demand",
                caption = "Admin portal",
                items = me.sections().map { section ->
                    BarItem(
                        key = section.key,
                        label = section.label,
                        icon = when (section) {
                            Section.Dashboard -> AppIcons.Dashboard
                            Section.Partners -> AppIcons.Jobs
                            Section.Customers -> AppIcons.People
                            Section.Bookings -> AppIcons.Bookings
                            Section.Support -> AppIcons.Help
                            Section.Catalogue -> AppIcons.Cart
                            Section.Coupons -> AppIcons.Gift
                            Section.GiftCards -> AppIcons.Wallet
                            Section.Rules -> AppIcons.Settings
                            Section.Activity -> AppIcons.History
                            Section.Admins -> AppIcons.Shield
                        },
                        badge = if (section == Section.Partners) waiting?.takeIf { it > 0 }?.toString() else null,
                    )
                },
                selected = page.section.key,
                onSelect = { key ->
                    navigator.open(
                        when (Section.entries.first { it.key == key }) {
                            Section.Dashboard -> Page.Dashboard
                            Section.Partners -> Page.Partners()
                            Section.Customers -> Page.Customers
                            Section.Bookings -> Page.Bookings()
                            Section.Support -> Page.Support()
                            Section.Catalogue -> Page.Catalogue
                            Section.Coupons -> Page.Coupons
                            Section.GiftCards -> Page.GiftCards
                            Section.Rules -> Page.Rules
                            Section.Activity -> Page.Activity
                            Section.Admins -> Page.Admins
                        },
                    )
                },
                account = "Signed in as " + (admin?.name ?: Labels.mobile(admin?.mobile)) + ", ${me.roleLabel}",
                footer = {
                    SmallButton("Sign out", onClick = {
                        // Ends the session on the server first; the tab forgets it either way.
                        val token = session.token()
                        scope.launch {
                            if (token != null) runCatching { api.signOut(token) }
                            session.clear()
                        }
                    }, icon = AppIcons.Logout)
                },
            )
        },
    ) {
        key(page) {
            if (!me.canRead(page.section.area)) {
                MessageState(
                    title = "Not part of your role",
                    message = "Your role (${me.roleLabel}) can't open ${page.section.label}. Ask an owner if you need it.",
                    modifier = Modifier.fillMaxSize(),
                    actionLabel = "Go to the dashboard",
                    onAction = { navigator.open(Page.Dashboard) },
                )
                return@key
            }
            when (val current = page) {
                Page.Dashboard -> DashboardPage(api, navigator)
                is Page.Partners -> PartnersPage(api, navigator, current.status)
                is Page.Partner -> PartnerPage(api, navigator, current.maidId, onChanged = { changes++ })
                Page.Customers -> CustomersPage(api, navigator)
                is Page.Customer -> CustomerPage(api, navigator, current.accountId)
                is Page.Bookings -> BookingsPage(api, navigator, current.day)
                is Page.Booking -> BookingPage(api, navigator, current.bookingId)
                is Page.Support -> SupportPage(api, navigator, current.status)
                Page.Catalogue -> CataloguePage(api, mediaBase)
                Page.Coupons -> CouponsPage(api, clock)
                Page.GiftCards -> GiftCardsPage(api as? AdminRelationshipApi)
                Page.Rules -> RulesPage(api, navigator, clock, version = null)
                is Page.RuleVersion -> RulesPage(api, navigator, clock, current.version)
                Page.Activity -> ActivityPage(api, navigator)
                Page.Admins -> AdminsPage(api)
            }
        }
    }
}

// ---- Shared page pieces ---------------------------------------------------------------------------------------

/** Labels in a detail card's rows: wider than on a phone, so they stay on one line. */
internal val WIDE_LABEL = 170.dp

/** A page's scrolling body, with the width kept readable on very wide screens. */
@Composable
internal fun PageBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
    ) {
        Column(Modifier.widthIn(max = 1240.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.l), content = content)
    }
}

/** Loading, failed with a retry, or the loaded [content]. */
@Composable
internal fun <T> Loaded(load: Load<T>, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    when (load) {
        Load.Loading -> LoadingState(Modifier.fillMaxWidth().height(240.dp))
        is Load.Failed -> FailedState(load.isOffline, load.message, onRetry)
        is Load.Ready -> content(load.value)
    }
}

/** The result of the last change, until dismissed. */
@Composable
internal fun DoneNotice(text: String?, onDismiss: () -> Unit) {
    if (text == null) return
    Notice(title = "Done", message = text, tone = Tone.Positive) {
        TextAction("Dismiss", onClick = onDismiss)
    }
}

@Composable
internal fun RefreshButton(onClick: () -> Unit) = SmallButton("Refresh", onClick = onClick, icon = AppIcons.Refresh)

// ---- Activity -------------------------------------------------------------------------------------------------

@Composable
private fun ActivityPage(api: AdminApi, navigator: Navigator) {
    val scope = rememberCoroutineScope()
    val model = remember { ActivityModel(api, scope) }
    LaunchedEffect(Unit) { model.refresh() }
    val data by model.data.collectAsState()
    PageHeader("Activity", subtitle = "Who changed what, newest first. Nothing here can be edited or removed.") {
        RefreshButton(model::refresh)
    }
    PageBody {
        Loaded(data, model::refresh) { lines ->
            SurfaceCard {
                if (lines.isEmpty()) BodyText("Nothing has happened yet.")
                lines.forEach { line ->
                    ActivityRow(
                        title = Labels.action(line),
                        detail = listOfNotNull(Labels.who(line.actorRole), Labels.target(line)).joinToString(", "),
                        time = Labels.dateTime(line.at),
                        tone = Labels.tone(line),
                    )
                }
            }
        }
    }
}
