package com.maidondemand.app.feature.account

import com.maidondemand.app.feature.place.AddressFormSheet
import com.maidondemand.app.feature.place.AddressSheet
import com.maidondemand.app.feature.place.PlaceViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.maidondemand.app.AppGraph
import com.maidondemand.app.ui.words
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.format.money
import com.maidondemand.core.release.UpdateChecker
import com.maidondemand.design.components.AppVersionRow
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ConfirmSheet
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.Avatar
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing

/**
 * The Profile tab: who is signed in, then the account as one list: bookings, Money, saved addresses, help,
 * invites, and the developer tools. White, like every other page; the app version and "Check for updates" above sign-out.
 */
@Composable
fun AccountScreen(
    graph: AppGraph,
    places: PlaceViewModel,
    onOpenBookings: () -> Unit,
    onOpenMoney: () -> Unit,
    onOpenPass: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenDevTools: () -> Unit,
    onOpenDesignSystem: () -> Unit,
    onOpenMap: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    val t = words()
    val session by graph.session.session.collectAsStateWithLifecycle()
    // Read so the developer row follows a changed server address.
    val settings by graph.simulation.settings.collectAsStateWithLifecycle()
    val placeState by places.state.collectAsStateWithLifecycle()
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var addresses by rememberSaveable { mutableStateOf(false) }
    val deletion = viewModel { AccountDeletionViewModel(graph.relationshipApi) { graph.session.logout(tellServer = false) } }
    val deletionState by deletion.state.collectAsStateWithLifecycle()
    LaunchedEffect(deletionState.deleted) { if (deletionState.deleted) onLoggedOut() }
    AccountDeletionSheet(deletion)
    // The balance on the Money row: the last one seen at once, then a fresh one. A failure just leaves it out.
    var balance by remember { mutableStateOf(graph.wallets.cached()) }
    LaunchedEffect(session) {
        balance = try {
            graph.wallets.wallet()
        } catch (_: ApiError) {
            balance
        }
    }

    if (placeState.draft != null) {
        AddressFormSheet(places, placeState)
    } else if (addresses) {
        AddressSheet(places, placeState, onDismiss = { addresses = false }, onOpenMap = onOpenMap)
    }
    if (confirmLogout) {
        ConfirmSheet(
            title = t["account.logout.title"],
            message = t["account.logout.message"],
            confirmLabel = t["account.logout.confirm"],
            onConfirm = {
                graph.session.logout()
                onLoggedOut()
            },
            dismissLabel = t["account.logout.stay"],
            onDismiss = { confirmLogout = false },
            destructive = true,
        )
    }

    val mobile = session?.mobile.orEmpty()
    val savedCount = placeState.saved.valueOrNull?.size
    AppScaffold(topBar = { AppTopBar(t["account.title"]) }) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
            verticalArrangement = Arrangement.spacedBy(Spacing.l),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar("", size = 56.dp)
                Spacer(Modifier.width(Spacing.l))
                Column {
                    Text(t("account.mobile", "mobile" to mobile), style = MaterialTheme.typography.titleLarge, color = Palette.Ink)
                    Text(t["account.signedIn"], style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                }
            }
            SurfaceCard {
                NavRow(t["account.bookings"], onOpenBookings, AppIcons.Bookings)
                Hairline()
                NavRow(t["account.money"], onOpenMoney, AppIcons.Wallet, detail = balance?.let { t("account.money.balance", "amount" to money(it.totalPaise)) })
                Hairline()
                NavRow(t["account.pass"], onOpenPass, AppIcons.Star, detail = t["account.pass.detail"])
                Hairline()
                NavRow(
                    t["account.addresses"],
                    { places.refresh(); addresses = true },
                    AppIcons.Place,
                    detail = when (savedCount) {
                        null, 0 -> t["account.addresses.none"]
                        1 -> t["account.addresses.one"]
                        else -> t("account.addresses.many", "count" to savedCount)
                    },
                )
                Hairline()
                NavRow(t["account.invite"], onOpenMoney, AppIcons.Share, detail = t["account.invite.detail"])
                Hairline()
                NavRow(t["account.help.title"], onOpenHelp, AppIcons.Help)
            }
            if (graph.developerTools) {
                SurfaceCard {
                    NavRow(
                        t["account.devMenu"],
                        onOpenDevTools,
                        AppIcons.Developer,
                        detail = t("account.devMenu.detail", "url" to (settings.serverUrl ?: graph.defaultServerUrl)),
                    )
                    Hairline()
                    NavRow(t["dev.designSystem"], onOpenDesignSystem, AppIcons.Settings, detail = t["dev.designSystem.detail"])
                }
            }
            graph.updates?.let { AppVersionCard(it) }
            SurfaceCard {
                NavRow(t["account.logout.confirm"], { confirmLogout = true }, AppIcons.Logout, destructive = true)
                Hairline()
                NavRow(t["account.delete"], deletion::open, AppIcons.Close, destructive = true)
            }
        }
    }
}

/**
 * This build's version and "Check for updates". A newer release opens its prompt (the sheet, or the page that
 * blocks the app); otherwise the row says it is the latest, or that the check failed.
 */
@Composable
private fun AppVersionCard(updates: UpdateChecker) {
    val t = words()
    val state by updates.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val installed = updates.installed
    val check: () -> Unit = { scope.launch { updates.checkNow() } }
    val status = when (state.byHand) {
        UpdateChecker.ByHand.IDLE -> null
        UpdateChecker.ByHand.CHECKING -> t["update.checking"]
        UpdateChecker.ByHand.UP_TO_DATE -> t["update.latest"]
        UpdateChecker.ByHand.FAILED -> t["update.checkFailed"]
    }
    SurfaceCard {
        AppVersionRow(
            title = t["update.version"],
            version = t("update.version.detail", "version" to installed.version, "build" to installed.build),
            checkLabel = t["update.check"],
            onCheck = check.takeIf { state.byHand != UpdateChecker.ByHand.CHECKING },
            status = status,
        )
    }
}
