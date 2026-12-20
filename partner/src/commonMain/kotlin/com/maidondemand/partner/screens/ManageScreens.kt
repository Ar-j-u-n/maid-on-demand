package com.maidondemand.partner.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.core.format.money
import com.maidondemand.core.format.ratingText
import com.maidondemand.core.format.signedMoney
import com.maidondemand.core.model.DELETE_CONFIRM_WORD
import com.maidondemand.core.partner.PartnerSession
import com.maidondemand.core.partner.PayoutStatement
import com.maidondemand.core.partner.StatementKind
import com.maidondemand.core.partner.StatementLine
import com.maidondemand.core.release.UpdateChecker
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.AppVersionRow
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ConfirmSheet
import com.maidondemand.design.components.DeletionSheet
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.HeroAmountCard
import com.maidondemand.design.components.LedgerRow
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.MessageState
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.RatingBadge
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SegmentedControl
import com.maidondemand.design.components.PriceLine
import com.maidondemand.design.components.Stat
import com.maidondemand.design.components.StatStrip
import com.maidondemand.design.components.SummaryCard
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TextAction
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import com.maidondemand.partner.AccountViewModel
import com.maidondemand.partner.EarningsPeriod
import com.maidondemand.partner.EarningsViewModel
import com.maidondemand.partner.PeriodSummary
import com.maidondemand.partner.isBlank
import com.maidondemand.partner.nothingYet
import com.maidondemand.partner.PartnerGraph
import com.maidondemand.partner.UpiViewModel
import com.maidondemand.partner.parsePaise
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime

/**
 * Earnings as a statement: what is ready to withdraw, what a period earned, and every visit, fee and payout.
 * Withdrawals go to the professional's UPI and are simulated.
 */
@Composable
fun EarningsScreen(viewModel: EarningsViewModel, clock: AppClock, upi: UpiViewModel? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose { }
    }
    if (upi != null) {
        UpiSheet(upi)
        // A UPI ID was just saved: the statement says where payouts go now.
        val upiSaved = upi.state.collectAsStateWithLifecycle().value.message
        LaunchedEffect(upiSaved) { if (upiSaved != null) viewModel.load() }
    }
    val statement = state.statement.valueOrNull
    if (state.withdrawing && statement != null) {
        val typed = parsePaise(state.amount)?.takeIf { it > 0 }
        FormSheet(
            title = "Withdraw to your UPI",
            message = "Usually there within a day. This is simulated: no real money moves.",
            confirmLabel = typed?.let { "Withdraw ${money(it)}" } ?: "Withdraw",
            onConfirm = viewModel::withdraw,
            onDismiss = viewModel::closeWithdraw,
            busy = state.sending,
            error = state.error,
        ) {
            AppTextField(
                state.amount,
                viewModel::setAmount,
                label = "Amount",
                kind = FieldKind.Number,
                prefix = "₹",
                help = if (statement.availablePaise < statement.minimumPaise) "All of it: ${money(statement.availablePaise)}"
                else "From ${money(statement.minimumPaise)} up to ${money(statement.availablePaise)}",
                onDone = viewModel::withdraw,
            )
        }
    }

    AppScaffold(topBar = { AppTopBar("Earnings") }) { padding ->
        when (val loaded = state.statement) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> FailedState(loaded.isOffline, loaded.message, onRetry = viewModel::load, modifier = Modifier.padding(padding))
            is Load.Ready -> LazyColumn(
                Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
                contentPadding = PaddingValues(Spacing.screen, Spacing.m, Spacing.screen, padding.calculateBottomPadding() + Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                val s = loaded.value
                val onAddUpi = upi?.let { it::open }
                state.message?.let { item { Notice("Withdrawal sent", it, Tone.Positive) } }
                if (s.isBlank) {
                    // Nothing yet: one clear line on what to do, not a page of ₹0.
                    item {
                        MessageState(
                            "No earnings yet",
                            "Finish your first visit and what you're paid for it shows here, ready to withdraw. " +
                                "Tips are all yours.",
                            actionLabel = if (s.payTo == null && onAddUpi != null) "Add UPI ID" else null,
                            onAction = onAddUpi,
                            // Centred in the page, as the other empty pages are.
                            modifier = Modifier.fillParentMaxHeight(0.85f),
                        )
                    }
                    return@LazyColumn
                }
                item { Balance(s, onWithdraw = viewModel::openWithdraw) }
                if (s.payTo == null) item { PayoutPrompt(onAddUpi) }
                item { SegmentedControl(EarningsPeriod.entries, state.period, { it.label }, viewModel::select) }
                item {
                    val summary = viewModel.summary() ?: PeriodSummary(0, 0)
                    StatStrip(
                        listOf(
                            Stat(money(summary.earnedPaise), "Earned"),
                            Stat(summary.visits.toString(), if (summary.visits == 1) "Visit" else "Visits"),
                            Stat(money(summary.tipsPaise), "Tips"),
                        ),
                        footnote = "Earned is after ${s.commissionPercent}% commission. Tips are all yours.",
                        empty = if (summary.isEmpty) state.period.nothingYet else null,
                    )
                }
                item { SectionTitle("Statement") }
                items(s.lines, key = { it.id }) { line -> SurfaceCard { StatementRow(line, clock) } }
            }
        }
    }
}

/** What can be withdrawn, large, with what was earned and paid out in all as label and value rows under it. */
@Composable
private fun Balance(statement: PayoutStatement, onWithdraw: () -> Unit) {
    HeroAmountCard(label = "Ready to withdraw", amount = money(statement.availablePaise)) {
        PriceLine("Earned in all", money(statement.earnedPaise))
        PriceLine("Paid out", money(statement.paidOutPaise))
        statement.payTo?.let { PriceLine("Payouts go to", it) }
        if (statement.payTo != null && statement.availablePaise > 0) {
            Spacer(Modifier.height(Spacing.s))
            AppButton("Withdraw to UPI", onClick = onWithdraw)
        }
    }
}

/** No UPI ID yet: where payouts would go, asked for on its own rather than inside the balance. */
@Composable
private fun PayoutPrompt(onAddUpi: (() -> Unit)?) {
    Notice(
        "Add a UPI ID to withdraw",
        if (onAddUpi != null) "Payouts go to it. You can change it any time." else "Add one in Account. Payouts go to it.",
        Tone.Info,
    ) {
        if (onAddUpi != null) TextAction("Add UPI ID", onClick = onAddUpi)
    }
}

@Composable
private fun StatementRow(line: StatementLine, clock: AppClock) {
    val day = IstFormat.date(line.at.toLocalDateTime(clock.zone).date)
    when (line.kind) {
        StatementKind.VISIT -> LedgerRow(
            title = "${line.service?.label ?: "Visit"} visit",
            subtitle = buildString {
                append(day)
                line.paidPaise?.let { append(", customer paid ${money(it)}") }
                line.commissionPaise?.takeIf { it > 0 }?.let { append(", ${money(it)} commission") }
            },
            amount = signedMoney(line.amountPaise),
            incoming = true,
            icon = AppIcons.Done,
            tag = line.tipPaise?.takeIf { it > 0 }?.let { "incl. ${money(it)} tip" },
        )
        StatementKind.CANCELLATION_FEE -> LedgerRow(
            title = "Late cancellation fee",
            subtitle = "$day, the customer cancelled late",
            amount = signedMoney(line.amountPaise),
            incoming = true,
            icon = AppIcons.Close,
        )
        StatementKind.PAYOUT -> LedgerRow(
            title = "Payout",
            // The server's note says where it went: "Sent to asha@okaxis (simulated)".
            subtitle = line.note?.let { "$day, ${it.replaceFirstChar { c -> c.lowercaseChar() }}" } ?: "$day, simulated",
            amount = signedMoney(line.amountPaise),
            incoming = false,
            icon = AppIcons.Share,
        )
    }
}

/** Who is signed in, the server, the design catalogue, signing out and deleting the account. */
@Composable
fun PartnerAccountScreen(
    graph: PartnerGraph,
    profile: PartnerSession?,
    viewModel: AccountViewModel,
    onOpenDesignSystem: () -> Unit,
    onSignedOut: () -> Unit,
    /** Where payouts go: approved professionals only. */
    upi: UpiViewModel? = null,
) {
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    if (upi != null) UpiSheet(upi)
    var editServer by rememberSaveable { mutableStateOf(false) }
    var server by rememberSaveable { mutableStateOf(graph.serverUrl) }
    val deletion by viewModel.deletion.collectAsStateWithLifecycle()

    if (editServer) ServerSheet(graph, onDismiss = { editServer = false; server = graph.serverUrl })
    if (confirmSignOut) {
        ConfirmSheet(
            title = "Sign out?",
            message = "You won't get new requests on this phone until you sign in again.",
            confirmLabel = "Sign out",
            onConfirm = {
                graph.session.signOut()
                onSignedOut()
            },
            dismissLabel = "Stay signed in",
            onDismiss = { confirmSignOut = false },
            destructive = true,
        )
    }
    if (deletion.open) PartnerDeletionSheet(viewModel)

    AppScaffold(topBar = { AppTopBar("Account") }) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            if (profile != null) {
                val pro = profile.professional
                SummaryCard(
                    title = pro.name,
                    subtitle = "${pro.place}, ${pro.experienceYears} yrs experience\n+91 ${profile.mobile}",
                    avatarName = pro.name,
                    meta = { RatingBadge(ratingText(pro.rating), pro.reviewCount) },
                )
            }
            if (upi != null) {
                upi.state.collectAsStateWithLifecycle().value.message?.let { saved ->
                    Notice("Saved", saved, Tone.Positive) { TextAction("Dismiss", onClick = upi::dismissMessage) }
                }
                SurfaceCard { UpiRow(upi) }
            }
            if (graph.developerTools) {
                SurfaceCard {
                    NavRow("Server", { editServer = true }, AppIcons.Settings, detail = server)
                    Hairline()
                    NavRow("Design system", onOpenDesignSystem, AppIcons.Developer, detail = "Every shared component, live")
                }
            }
            graph.updates?.let { PartnerVersionCard(graph, it) }
            SurfaceCard {
                NavRow("Sign out", { confirmSignOut = true }, AppIcons.Logout, destructive = true)
                Hairline()
                NavRow("Delete account", viewModel::openDeletion, AppIcons.Close, destructive = true)
            }
            BodyText("Tip: long-press a job for quick answers.", small = true)
        }
    }
}

/**
 * This build's version and "Check for updates"; in a debug build, a pretend update to see the prompts. A newer
 * release opens its prompt; otherwise the row says it is the latest, or that the check failed.
 */
@Composable
private fun PartnerVersionCard(graph: PartnerGraph, updates: UpdateChecker) {
    val state by updates.state.collectAsStateWithLifecycle()
    val pretend by graph.pretendUpdate.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val installed = updates.installed
    val check: () -> Unit = { scope.launch { updates.checkNow() } }
    SurfaceCard {
        AppVersionRow(
            title = "App version",
            version = "Version ${installed.label}",
            checkLabel = "Check for updates",
            onCheck = check.takeIf { state.byHand != UpdateChecker.ByHand.CHECKING },
            status = when (state.byHand) {
                UpdateChecker.ByHand.IDLE -> null
                UpdateChecker.ByHand.CHECKING -> "Checking…"
                UpdateChecker.ByHand.UP_TO_DATE -> "You're on the latest version."
                UpdateChecker.ByHand.FAILED -> "Couldn't check for updates. Try again."
            },
        )
        if (graph.developerTools) {
            Hairline()
            Caption("Pretend update (debug builds)", Modifier.padding(top = Spacing.m))
            SegmentedControl(
                UpdateKind.entries,
                pretend ?: UpdateKind.NONE,
                { kind ->
                    when (kind) {
                        UpdateKind.NONE -> "None"
                        UpdateKind.SOFT -> "Soft"
                        UpdateKind.HARD -> "Hard"
                    }
                },
                { kind ->
                    graph.setPretendUpdate(kind)
                    scope.launch { updates.checkNow() }
                },
                Modifier.padding(top = Spacing.s),
            )
        }
    }
}

/** The delete-account sheet, fed by [AccountViewModel]; used from Account and from the joining screens. */
@Composable
internal fun PartnerDeletionSheet(viewModel: AccountViewModel) {
    val deletion by viewModel.deletion.collectAsStateWithLifecycle()
    val check = deletion.check
    DeletionSheet(
        typed = deletion.typed,
        onTypedChange = viewModel::setTyped,
        onConfirm = viewModel::delete,
        onDismiss = viewModel::closeDeletion,
        blockers = when (check) {
            is Load.Ready -> check.value.blockers
            is Load.Failed -> listOf(check.message)
            Load.Loading -> emptyList()
        },
        removed = check.valueOrNull?.removed.orEmpty(),
        kept = check.valueOrNull?.kept.orEmpty(),
        confirmWord = DELETE_CONFIRM_WORD,
        loading = check is Load.Loading,
        busy = deletion.busy,
        error = deletion.error,
    )
}
