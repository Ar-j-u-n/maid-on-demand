package com.maidondemand.partner.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.SIGN_IN_CODE_LENGTH
import com.maidondemand.core.format.money
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.partner.Job
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.today
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ButtonPair
import com.maidondemand.design.components.BookingListSkeleton
import com.maidondemand.design.components.ActionSheet
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.MobileNumberField
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.PullableFill
import com.maidondemand.design.components.MessageState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.Pill
import com.maidondemand.design.components.ProgressStrip
import com.maidondemand.design.components.SegmentedControl
import com.maidondemand.design.components.SheetAction
import com.maidondemand.design.components.SignInCodeEntry
import com.maidondemand.design.components.SummaryCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.motion.MotionLogin
import com.maidondemand.design.theme.Spacing
import com.maidondemand.partner.JobsViewModel
import com.maidondemand.partner.PartnerGraph
import com.maidondemand.partner.PartnerLoginViewModel
import com.maidondemand.partner.resources.Res
import kotlin.time.Instant
import org.jetbrains.compose.resources.ExperimentalResourceApi

@OptIn(ExperimentalResourceApi::class)
private fun loginVideoUri(): String? = runCatching { Res.getUri("files/login_background.mp4") }.getOrNull()

@Composable
fun PartnerLoginScreen(viewModel: PartnerLoginViewModel, graph: PartnerGraph, onSignedIn: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.signedIn) { if (state.signedIn) onSignedIn() }
    var editServer by rememberSaveable { mutableStateOf(false) }
    var server by remember { mutableStateOf(graph.serverUrl) }
    val video = remember { loginVideoUri() }

    if (editServer) ServerSheet(graph, onDismiss = { editServer = false; server = graph.serverUrl })

    MotionLogin(
        videoUri = video,
        brand = "Maid on Demand Partner",
        title = "Sign in to work",
        subtitle = "Accept visits near you, start them with the customer's code, and see what you've earned.",
    ) {
        val challenge = state.challenge
        if (challenge != null) {
            SignInCodeEntry(
                sentTo = "+91 ${challenge.mobile}",
                code = state.code,
                onCodeChange = viewModel::onCodeChange,
                onVerify = viewModel::verifyCode,
                onResend = viewModel::resend,
                onChangeNumber = viewModel::changeNumber,
                length = SIGN_IN_CODE_LENGTH,
                error = state.codeError,
                busy = state.busy,
                resendIn = state.resendIn,
                hint = "Demo: the code is $DEMO_SIGN_IN_CODE. The server logs it instead of sending an SMS.",
            )
        } else {
            MobileNumberField(
                value = state.mobile,
                onValueChange = viewModel::onMobileChange,
                label = "Your mobile number",
                prefix = "+91 ",
                error = state.mobileError,
                help = "We'll text you a code. New here? The same number signs you up.",
                enabled = !state.busy,
                onDone = viewModel::sendCode,
            )
            AppButton("Send code", onClick = viewModel::sendCode, busy = state.busy)
            if (graph.developerTools) AppButton("Server: $server", onClick = { editServer = true }, kind = ButtonKind.Quiet)
            BodyText(
                "Demo: 9000000001 is Asha Nair in Bengaluru; 9000000201 to 9000000221 work in other cities. Any other number signs up to join. The code is $DEMO_SIGN_IN_CODE.",
                small = true,
            )
        }
    }
}

/** Where the maid-booking server is. Shared by sign-in and Account. */
@Composable
internal fun ServerSheet(graph: PartnerGraph, onDismiss: () -> Unit) {
    var address by remember { mutableStateOf(graph.serverUrl) }
    AppBottomSheet(
        onDismiss = onDismiss,
        title = "Server address",
        message = "The partner app talks to the maid-booking server. From the Android emulator your computer is " +
            "10.0.2.2; from the iOS simulator it's localhost; from a phone, your computer's Wi-Fi address.",
    ) { dismiss ->
        AppTextField(address, { address = it }, "Server address", kind = FieldKind.Url)
        ButtonPair(
            primaryLabel = "Save",
            onPrimary = { graph.setServerUrl(address); dismiss {} },
            secondaryLabel = "Use default",
            onSecondary = { graph.setServerUrl(null); dismiss {} },
        )
        BodyText("Default: ${graph.defaultServerUrl}", small = true)
    }
}

/** A job's state in the professional's words. */
fun jobStatus(job: Job, now: Instant): Pair<String, Tone> = when {
    job.cancelled && job.decision == PartnerDecision.DECLINED -> "Declined" to Tone.Neutral
    job.cancelled -> "Cancelled by customer" to Tone.Negative
    job.isNew -> "New request" to Tone.Warning
    job.visit == VisitStatus.COMPLETED -> "Completed" to Tone.Positive
    job.visit == VisitStatus.IN_PROGRESS -> "In progress" to Tone.Info
    job.canStart(now) -> "Ready to start" to Tone.Positive
    job.end <= now -> "Not started" to Tone.Neutral
    else -> "Accepted" to Tone.Positive
}

/** The job as a list card: what, for whom, when and where, and what it pays. */
@Composable
fun JobCard(job: Job, now: Instant, clock: AppClock, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val (label, tone) = jobStatus(job, now)
    SummaryCard(
        title = "${job.what} for ${job.customer.name.substringBefore(" ")}",
        subtitle = listOf(IstFormat.visit(job.start, job.end, clock.zone, clock.today()), job.taskLine, job.customer.address)
            .filter { it.isNotBlank() }.joinToString("\n"),
        trailing = money(job.payoutPaise),
        trailingCaption = "you earn",
        footer = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Pill(label, tone)
                if (job.boostPaise > 0) Pill("${money(job.boostPaise)} boost", Tone.Positive)
            }
        },
        onClick = onClick,
        onLongClick = onLongClick,
    )
}

private enum class JobTab(val label: String) { NEW("New"), UPCOMING("Upcoming"), PAST("Past") }

/** The inbox: new requests to answer, accepted visits coming up, and history. Long-press for quick answers. */
@Composable
fun JobsScreen(viewModel: JobsViewModel, clock: AppClock, greeting: String, onOpen: (Job) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(JobTab.NEW) }
    var quick by remember { mutableStateOf<Job?>(null) }
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    quick?.let { job ->
        ActionSheet(
            title = "${job.what} for ${job.customer.name}",
            message = "${IstFormat.visit(job.start, job.end, clock.zone, clock.today())}. You earn ${money(job.payoutPaise)}.",
            actions = buildList {
                if (job.isNew) {
                    add(SheetAction("Accept", AppIcons.Done) { viewModel.accept(job) })
                    add(SheetAction("Decline", AppIcons.Close, destructive = true) { viewModel.decline(job) })
                }
                add(SheetAction("Open visit", AppIcons.Info) { onOpen(job) })
            },
            onDismiss = { quick = null },
        )
    }

    AppScaffold(
        topBar = { AppTopBar(greeting) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            val lists = state.jobs.valueOrNull
            SegmentedControl(
                JobTab.entries,
                tab,
                { t ->
                    val n = when (t) {
                        JobTab.NEW -> lists?.new?.size
                        JobTab.UPCOMING -> lists?.upcoming?.size
                        JobTab.PAST -> null
                    }
                    t.label + (n?.takeIf { it > 0 }?.let { " ($it)" } ?: "")
                },
                { tab = it },
                Modifier.padding(horizontal = Spacing.screen),
            )
            // Accepting or declining shows here; a pull shows its own spinner.
            ProgressStrip(state.busyJob != null, Modifier.padding(top = Spacing.s))
            state.message?.let {
                Notice("Done", it, Tone.Info, Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.s))
            }
            val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
            PullToRefresh(state.refreshing, onRefresh = viewModel::pull, modifier = Modifier.fillMaxSize()) {
                when (val s = state.jobs) {
                    Load.Loading -> PullableFill { BookingListSkeleton(Modifier.padding(bottom)) }
                    is Load.Failed -> PullableFill { FailedState(s.isOffline, s.message, onRetry = viewModel::refresh, modifier = Modifier.padding(bottom)) }
                    is Load.Ready -> {
                        val list = when (tab) {
                            JobTab.NEW -> s.value.new
                            JobTab.UPCOMING -> s.value.upcoming
                            JobTab.PAST -> s.value.past
                        }
                        if (list.isEmpty()) PullableFill {
                            MessageState(
                                title = when (tab) {
                                    JobTab.NEW -> "No new requests"
                                    JobTab.UPCOMING -> "Nothing coming up"
                                    JobTab.PAST -> "No past jobs yet"
                                },
                                message = when (tab) {
                                    JobTab.NEW -> "When a customer books and pays for you, the request shows here. This list checks for new ones every few seconds."
                                    JobTab.UPCOMING -> "Accepted visits show here until they're done."
                                    JobTab.PAST -> "Completed, declined and cancelled visits show here."
                                },
                                modifier = Modifier.padding(bottom),
                            )
                        } else {
                            val now = clock.now()
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(Spacing.screen, Spacing.m, Spacing.screen, padding.calculateBottomPadding() + Spacing.xl),
                                verticalArrangement = Arrangement.spacedBy(Spacing.m),
                            ) {
                                items(list, key = { it.bookingId + it.visitId }) { job ->
                                    JobCard(job, now, clock, onClick = { onOpen(job) }, onLongClick = { quick = job })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
