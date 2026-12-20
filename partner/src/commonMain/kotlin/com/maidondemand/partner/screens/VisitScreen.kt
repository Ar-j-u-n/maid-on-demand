package com.maidondemand.partner.screens

import com.maidondemand.partner.HouseholdRatingCard
import com.maidondemand.partner.HouseholdRatingViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.core.format.money
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.partner.Job
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.today
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ActionBar
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.DetailSkeleton
import com.maidondemand.design.components.AppBottomSheet
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.CodeInput
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.ButtonPair
import com.maidondemand.design.components.ConfirmSheet
import com.maidondemand.design.components.JourneyStep
import com.maidondemand.design.components.JourneyTracker
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.MessageState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PhotoViewerSheet
import com.maidondemand.design.components.PriceLine
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.partner.LocationShare
import com.maidondemand.partner.NextStep
import com.maidondemand.partner.VisitChangesViewModel
import com.maidondemand.partner.VisitJourney
import com.maidondemand.partner.VisitMilestone
import com.maidondemand.partner.VisitPhotosViewModel
import com.maidondemand.partner.VisitViewModel
import com.maidondemand.partner.directionsUrl
import com.maidondemand.partner.journeyOf
import com.maidondemand.partner.nextStep
import com.maidondemand.partner.photoStep
import com.maidondemand.partner.photosHint

private enum class Confirm { DECLINE, RELEASE, COMPLETE }

/**
 * One job, from request to done. A new request is accepted or declined; an accepted visit shows its journey
 * (Accepted, On the way, Arrived, Started, Done) with one big button for the next step only: "I'm on my way",
 * "I've arrived", "Enter start code", "Finish visit". At the door the before photos come first and "Enter start code"
 * waits for them; under way, "Finish visit" waits for the after photos ([photos]). Giving it up stays at the foot of
 * the page. Then the customer (call, directions), what to do, and the pay.
 */
@Composable
fun VisitScreen(
    viewModel: VisitViewModel,
    clock: AppClock,
    commissionNote: String,
    onBack: () -> Unit,
    household: HouseholdRatingViewModel? = null,
    changes: VisitChangesViewModel? = null,
    photos: VisitPhotosViewModel? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val photoState = photos?.state?.collectAsStateWithLifecycle()?.value
    val changeState = changes?.state?.collectAsStateWithLifecycle()?.value
    // More time was accepted: the job's end and pay changed with it.
    LaunchedEffect(changeState?.revision) { if ((changeState?.revision ?: 0) > 0) viewModel.load() }
    val uri = LocalUriHandler.current
    var confirm by rememberSaveable { mutableStateOf<Confirm?>(null) }
    var askCode by rememberSaveable { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        changes?.load()
        onPauseOrDispose { }
    }
    val job = state.job.valueOrNull
    // The job's photos are the server's; a photo sent or removed here reloads the job.
    LaunchedEffect(job) { job?.let { photos?.show(it.visitId, it.photos) } }
    LaunchedEffect(photoState?.revision) { if ((photoState?.revision ?: 0) > 0) viewModel.load() }
    var viewing by remember { mutableStateOf<Pair<PhotoKind, Int>?>(null) }
    // The code was right: the visit is under way, so close the code sheet.
    LaunchedEffect(job?.visit) { if (job?.visit == VisitStatus.IN_PROGRESS) askCode = false }
    // Location goes to the customer only while this page is on screen and the visit can still be travelled to.
    val travelling = job?.takeIf { it.isUpcoming && it.visit == VisitStatus.SCHEDULED && state.gone == null }?.visitId
    LifecycleResumeEffect(changes, travelling) {
        changes?.shown(travelling)
        onPauseOrDispose { changes?.shown(null) }
    }
    // The page waits for both the job and how far the trip has got, so the button doesn't change under a finger.
    val waiting = state.job is Load.Loading || changeState?.changes is Load.Loading
    val progress = job?.let { j -> changeState?.changes?.valueOrNull?.let { it.progressOf(j.visitId)?.step ?: ProgressStep.NONE } }
    val shownPhotos = photoState?.photos ?: job?.photos
    val step = job?.let { nextStep(it, progress, shownPhotos ?: it.photos) }
    val photoStep = job?.let { photoStep(it, progress) }

    when (confirm) {
        Confirm.DECLINE -> ConfirmSheet(
            title = "Decline this visit?",
            message = "We'll offer it to another professional nearby; if nobody is free, the customer chooses a new time or a refund. " +
                "Declining often lowers how many requests you get.",
            confirmLabel = "Decline visit",
            onConfirm = viewModel::decline,
            dismissLabel = "Keep it",
            onDismiss = { confirm = null },
            destructive = true,
        )
        Confirm.RELEASE -> ConfirmSheet(
            title = "Can't make it?",
            message = "We'll ask another professional nearby to go instead; if nobody is free, the customer chooses a new " +
                "time or a refund. Giving up visits you accepted lowers how many requests you get, so only do it if you have to.",
            confirmLabel = "Give it up",
            onConfirm = viewModel::release,
            dismissLabel = "I'll go",
            onDismiss = { confirm = null },
            destructive = true,
        )
        Confirm.COMPLETE -> ConfirmSheet(
            title = "Finish the visit?",
            message = "The customer sees it as complete and your payout is added to earnings.",
            confirmLabel = "Finish visit",
            onConfirm = viewModel::complete,
            dismissLabel = "Not yet",
            onDismiss = { confirm = null },
        )
        null -> Unit
    }
    if (askCode && job != null) {
        AppBottomSheet(
            onDismiss = { askCode = false; code = ""; viewModel.clearCodeError() },
            title = "Enter the start code",
            message = "Ask ${job.customer.name.substringBefore(" ")} for the 4-digit code in their app.",
        ) { _ ->
            CodeInput(
                value = code,
                onValueChange = { code = it; viewModel.clearCodeError() },
                error = state.codeError,
                autoFocus = true,
                onComplete = viewModel::start,
                // Without it a screen reader called this field "Sign-in code", CodeInput's default.
                label = "Start code",
            )
            AppButton("Start visit", onClick = { viewModel.start(code) }, enabled = code.length == 4, busy = state.busy)
        }
    }
    viewing?.let { (kind, index) ->
        PhotoViewerSheet(viewerPhotos(kind, shownPhotos?.of(kind).orEmpty(), clock), index, onDismiss = { viewing = null })
    }
    val asking = changeState?.explainLocationFor
    if (changes != null && asking != null && job != null) {
        LocationQuestionSheet(
            customerName = job.customer.name,
            onShare = { changes.answerLocation(asking, share = true) },
            onNotNow = { changes.answerLocation(asking, share = false) },
            onCancel = changes::cancelLocationQuestion,
        )
    }

    AppScaffold(
        topBar = { AppTopBar("Visit", onBack = onBack) },
        bottomBar = {
            if (job != null && step != null && state.gone == null && !waiting) {
                NextStepBar(
                    job, step, arrived = progress == ProgressStep.ARRIVED, busy = state.busy || changeState?.busy == true, clock,
                    photosHint = shownPhotos?.let { p -> photoStep?.let { photosHint(p, it) } },
                    onAccept = viewModel::accept,
                    onDecline = { confirm = Confirm.DECLINE },
                    onSetOff = { changes?.onTheWay(job.visitId) },
                    onArrived = { changes?.arrived(job.visitId) },
                    onStart = { askCode = true },
                    onFinish = { confirm = Confirm.COMPLETE },
                )
            }
        },
    ) { padding ->
        PullToRefresh(state.refreshing, onRefresh = { viewModel.pull(); changes?.load() }, modifier = Modifier.fillMaxSize(), topInset = padding.calculateTopPadding()) {
            val gone = state.gone
            if (gone != null) {
                MessageState(
                    title = "No longer your visit",
                    message = gone,
                    actionLabel = "Back to jobs",
                    onAction = onBack,
                    modifier = Modifier.padding(padding),
                )
                return@PullToRefresh
            }
            // Two view models report what just happened (the job: accept, start, finish; the visit: on my way,
            // arrived). Only the latest is news, so only it is shown.
            var latestDone by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(state.done) { state.done?.let { latestDone = it } }
            LaunchedEffect(changeState?.done) { changeState?.done?.let { latestDone = it } }
            when (val j = state.job) {
                is Load.Failed -> FailedState(j.isOffline, j.message, onRetry = viewModel::load, modifier = Modifier.padding(padding))
                is Load.Ready -> if (waiting) DetailSkeleton(Modifier.padding(padding)) else Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    val visit = j.value
                    latestDone?.let { Notice("Done", it, Tone.Positive) }
                    state.error?.let { Notice("Couldn't do that", it, Tone.Negative) }
                    changeState?.error?.let { Notice("Couldn't do that", it, Tone.Negative) }
                    photoState?.error?.let { Notice("Couldn't do that", it, Tone.Negative) }

                    val journey = journeyOf(visit, changeState?.changes?.valueOrNull?.progressOf(visit.visitId))
                    if (journey != null) {
                        JourneyCard(visit, journey, changeState?.location ?: LocationShare.NONE, clock)
                    } else {
                        JobCard(visit, state.now, clock, onClick = {})
                    }
                    if (photos != null && photoState != null) {
                        // The step's photos to take, then the ones already taken to look at (after photos under before).
                        PhotoKind.entries.forEach { kind ->
                            if (photoStep == kind || photoState.photos.of(kind).isNotEmpty()) {
                                VisitPhotosCard(
                                    kind, photoState,
                                    taking = photoStep == kind,
                                    cameraAvailable = photos.cameraAvailable,
                                    canPickFromLibrary = photos.canPickFromLibrary,
                                    onTake = { fromLibrary -> photos.take(kind, fromLibrary) },
                                    onRetry = photos::retry,
                                    onDiscard = photos::discard,
                                    onRemove = photos::remove,
                                    onOpen = { photo -> viewing = kind to photoState.photos.of(kind).indexOf(photo).coerceAtLeast(0) },
                                )
                            }
                        }
                    }
                    if (changes != null && changeState != null) {
                        ExtensionRequestCard(visit, changeState, clock, onAccept = changes::acceptExtension, onDecline = changes::declineExtension)
                    }
                    CustomerCard(
                        visit,
                        onDirections = { uri.openUri(directionsUrl(visit.customerPoint, visit.customer.address)) },
                        onCall = { uri.openUri("tel:+91${visit.customer.mobile}") },
                    )
                    if (visit.tasks.isNotEmpty()) {
                        SurfaceCard {
                            SectionTitle("What to do")
                            visit.tasks.forEach { task -> InfoRow(task.name, "${task.minutes} min") }
                        }
                    }
                    SurfaceCard {
                        SectionTitle("Your earnings")
                        PriceLine("Customer pays", money(visit.pricePaise))
                        if (visit.boostPaise > 0) PriceLine("Boost, all yours", money(visit.boostPaise))
                        PriceLine("You earn", money(visit.payoutPaise), strong = true)
                        BodyText(commissionNote, small = true)
                    }
                    household?.let { HouseholdRatingCard(it, visit) }
                    // Giving the visit up is there until it starts, but never next to the step that moves it on.
                    if (visit.isUpcoming && visit.visit == VisitStatus.SCHEDULED) {
                        AppButton("Can't make it", onClick = { confirm = Confirm.RELEASE }, kind = ButtonKind.Quiet, enabled = !state.busy)
                    }
                }
                Load.Loading -> DetailSkeleton(Modifier.padding(padding))
            }
        }
    }
}

/** What the visit is, when, and how far it has got, with whether the customer can see the professional on a map. */
@Composable
private fun JourneyCard(job: Job, journey: VisitJourney, location: LocationShare, clock: AppClock) {
    SurfaceCard {
        SectionTitle("${job.what} for ${job.customer.name.substringBefore(" ")}")
        BodyText(IstFormat.visit(job.start, job.end, clock.zone, clock.today()), small = true)
        JourneyTracker(
            steps = VisitMilestone.entries.map { JourneyStep(it.label, journey.times[it]?.let { at -> IstFormat.time(at, clock.zone) }) },
            current = journey.reached.ordinal,
        )
        LocationLine(location)
    }
}

/** Who the visit is for and where, with the two ways to reach them side by side. */
@Composable
private fun CustomerCard(job: Job, onDirections: () -> Unit, onCall: () -> Unit) {
    SurfaceCard {
        SectionTitle("Customer")
        InfoRow("Name", job.customer.name)
        InfoRow("Address", job.customer.address)
        if (job.customer.mobile.isNotBlank()) {
            InfoRow("Phone", "+91 ${job.customer.mobile}")
            ButtonPair(
                primaryLabel = "Directions",
                onPrimary = onDirections,
                secondaryLabel = "Call ${job.customer.name.substringBefore(" ")}",
                onSecondary = onCall,
                primaryIcon = AppIcons.Place,
            )
        } else {
            AppButton("Directions", onClick = onDirections, icon = AppIcons.Place)
        }
    }
}

/** The one next step for this job, floating at the bottom. */
@Composable
private fun NextStepBar(
    job: Job,
    step: NextStep,
    arrived: Boolean,
    busy: Boolean,
    clock: AppClock,
    photosHint: String?,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onSetOff: () -> Unit,
    onArrived: () -> Unit,
    onStart: () -> Unit,
    onFinish: () -> Unit,
) {
    val startsAt = IstFormat.time(job.start, clock.zone)
    when (step) {
        NextStep.ANSWER -> ActionBar(
            "Accept",
            onAction = onAccept,
            title = money(job.payoutPaise),
            caption = "You earn",
            busy = busy,
            secondaryLabel = "Decline",
            onSecondary = onDecline,
        )
        NextStep.SET_OFF -> ActionBar("I'm on my way", onAction = onSetOff, busy = busy, title = startsAt, caption = "Starts at")
        NextStep.ARRIVE -> ActionBar("I've arrived", onAction = onArrived, busy = busy, title = startsAt, caption = "Tap it at the door")
        NextStep.START -> {
            val now = clock.now()
            val canStart = job.canStart(now, arrived)
            ActionBar(
                "Enter start code",
                onAction = onStart,
                enabled = canStart,
                busy = busy,
                title = startsAt,
                caption = when {
                    canStart -> "Ask the customer for their code"
                    now >= job.end -> "This visit's time has passed"
                    else -> "You can start from ${IstFormat.time(job.start - Job.START_WINDOW, clock.zone)}"
                },
            )
        }
        // The step's button, waiting until there are enough photos, says what's missing.
        NextStep.BEFORE_PHOTOS -> ActionBar(
            "Enter start code", onAction = onStart, enabled = false, title = startsAt,
            caption = photosHint ?: "Take the before photos first",
        )
        NextStep.AFTER_PHOTOS -> ActionBar(
            "Finish visit", onAction = onFinish, enabled = false, title = "Under way",
            caption = photosHint ?: "Take the after photos first",
        )
        NextStep.FINISH -> ActionBar("Finish visit", onAction = onFinish, busy = busy, title = "Under way", caption = "Ends ${IstFormat.time(job.end, clock.zone)}")
        NextStep.NONE -> Unit
    }
}
