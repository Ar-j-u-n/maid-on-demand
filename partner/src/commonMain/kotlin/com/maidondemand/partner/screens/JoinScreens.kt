package com.maidondemand.partner.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.core.model.Cities
import com.maidondemand.design.components.ButtonPair
import com.maidondemand.design.components.Choice
import com.maidondemand.design.components.SearchableChoice
import com.maidondemand.core.partner.PartnerGender
import com.maidondemand.core.partner.PartnerHome
import com.maidondemand.core.partner.PartnerStage
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ActionBar
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.ArtKind
import com.maidondemand.design.components.ArtState
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.ConfirmSheet
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.StepPager
import com.maidondemand.design.components.StepProgress
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TimelineStep
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import com.maidondemand.partner.AccountViewModel
import com.maidondemand.partner.ApplicationForm
import com.maidondemand.partner.JoinState
import com.maidondemand.partner.JoinStep
import com.maidondemand.partner.canGoBack
import com.maidondemand.partner.JoinViewModel
import com.maidondemand.partner.PapersViewModel
import com.maidondemand.partner.PartnerSessionRepository
import kotlinx.datetime.toLocalDateTime

/**
 * Joining: the application form for a new professional, then where its review stands. Opens the jobs as soon as
 * the application is approved.
 */
@Composable
fun JoinScreen(
    viewModel: JoinViewModel,
    account: AccountViewModel,
    session: PartnerSessionRepository,
    clock: AppClock,
    onApproved: () -> Unit,
    onSignedOut: () -> Unit,
    /** The ID photo and references, once the application is sent. */
    papers: PapersViewModel? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deletion by account.deletion.collectAsStateWithLifecycle()
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.stage) { if (state.stage == PartnerStage.APPROVED) onApproved() }

    if (confirmSignOut) {
        ConfirmSheet(
            title = "Sign out?",
            message = "Your application stays as it is. Sign in with the same number to see where it stands.",
            confirmLabel = "Sign out",
            onConfirm = {
                session.signOut()
                onSignedOut()
            },
            dismissLabel = "Stay signed in",
            onDismiss = { confirmSignOut = false },
            destructive = true,
        )
    }
    if (deletion.open) PartnerDeletionSheet(account)

    val home = state.home.valueOrNull
    val editing = state.editing && home != null
    AppScaffold(
        topBar = {
            AppTopBar(
                title = if (home?.stage == PartnerStage.NOT_APPLIED) "Join as a professional" else "Your application",
                onBack = if (editing && state.canGoBack) viewModel::back else null,
                subtitle = home?.mobile?.let { "+91 $it" },
            )
        },
        bottomBar = {
            if (editing) {
                val again = home?.stage != PartnerStage.NOT_APPLIED
                val last = state.step == JoinStep.entries.last()
                ActionBar(
                    when {
                        !last -> "Next"
                        again -> "Send changes"
                        else -> "Send application"
                    },
                    onAction = viewModel::next,
                    busy = state.sending,
                    above = state.error?.let { error -> { Notice("Check this page", error, Tone.Warning) } },
                    // Back sits beside Next once there is a page to go back to.
                    secondaryLabel = if (state.canGoBack && state.step.ordinal > 0) "Back" else null,
                    onSecondary = viewModel::back,
                )
            }
        },
    ) { padding ->
        when (val loaded = state.home) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> FailedState(loaded.isOffline, loaded.message, onRetry = viewModel::refresh, modifier = Modifier.padding(padding))
            // The form goes one page at a time; each page and the status start at the top.
            is Load.Ready -> if (editing) {
                StepPager(state.step.ordinal, Modifier.fillMaxSize(), onBack = if (state.canGoBack) viewModel::back else null) { shown ->
                    val step = JoinStep.entries[shown]
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                        verticalArrangement = Arrangement.spacedBy(Spacing.m),
                    ) {
                        StepProgress(step.ordinal, JoinStep.entries.size, label = step.title)
                        ApplicationStep(step, state.form, viewModel)
                        if (step == JoinStep.ABOUT) AccountCard({ confirmSignOut = true }, account::openDeletion)
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    state.message?.let { Notice("Sent", it, Tone.Positive) }
                    ReviewStatus(loaded.value, state, clock, viewModel, papers)
                    AccountCard({ confirmSignOut = true }, account::openDeletion)
                }
            }
        }
    }
}

/** Signing out and deleting the account, on the status and on the form's first page. */
@Composable
private fun AccountCard(onSignOut: () -> Unit, onDelete: () -> Unit) {
    SurfaceCard {
        NavRow("Sign out", onSignOut, AppIcons.Logout, destructive = true)
        Hairline()
        NavRow("Delete account", onDelete, AppIcons.Close, destructive = true)
    }
}

/** One page of the application: about you, where you work, or a step of the days, hours and prices. */
@Composable
private fun ColumnScope.ApplicationStep(step: JoinStep, form: ApplicationForm, viewModel: JoinViewModel) {
    when (step) {
        JoinStep.ABOUT -> {
            BodyText("Tell customers who you are and when you can work. We check every application within 2 working days.")
            SurfaceCard {
                SectionTitle("About you")
                AppTextField(form.name, viewModel::setName, "Full name", kind = FieldKind.Name)
                Caption("Customers see you described as")
                ChipGroup(Modifier.padding(vertical = Spacing.s)) {
                    PartnerGender.entries.forEach { g -> ChoiceChip(g.label, form.gender == g, { viewModel.setGender(g) }) }
                }
                AppTextField(
                    form.experience,
                    viewModel::setExperience,
                    "Years of experience",
                    kind = FieldKind.Number,
                    help = "0 is fine if you're starting out.",
                )
                AppTextField(form.languages, viewModel::setLanguages, "Languages you speak", help = "Separate them with commas, like Kannada, Hindi.")
                AppTextField(form.bio, viewModel::setBio, "A line about your work", help = "Optional. Customers read it before booking.")
            }
        }
        JoinStep.AREA -> SurfaceCard {
            SectionTitle("Where you work")
            SearchableChoice(
                choices = Cities.all.map { Choice(it.id, it.name, it.aliases + it.state) },
                selectedId = form.cityId,
                onPick = { viewModel.setCity(it.id) },
                placeholder = "Search your city",
                empty = "We don't take professionals there yet.",
            )
            AppTextField(
                form.area,
                viewModel::setArea,
                "Area you live in",
                kind = FieldKind.Address,
                help = "Your neighbourhood, like HSR Layout or Andheri West. Customers nearby see you first.",
            )
            Caption(
                Cities.byId(form.cityId)?.let { "You get requests from customers anywhere in ${it.name}." }
                    ?: "Pick your city. You get requests from customers anywhere in it.",
            )
        }
        else -> {
            val schedule = step.schedule!!
            Caption(schedule.hint)
            ScheduleStepContent(
                schedule,
                form.schedule,
                onToggleDay = viewModel::toggleDay,
                onFrom = viewModel::setFrom,
                onTo = viewModel::setTo,
                onToggleService = { viewModel.toggleService(it, NEW_SERVICE_PRICE) },
                onChangePrice = viewModel::changePrice,
            )
            if (step == JoinStep.entries.last()) {
                Caption("You can change your days, hours and prices any time after you're approved.")
                Caption("Once it's sent, add a photo of your ID and up to two references here for the review.")
            }
        }
    }
}

/** Where the application stands: waiting, not approved (and why), or paused. */
@Composable
private fun ReviewStatus(home: PartnerHome, state: JoinState, clock: AppClock, viewModel: JoinViewModel, papers: PapersViewModel?) {
    when (home.stage) {
        PartnerStage.APPLIED -> {
            val sent = home.appliedAt?.let { IstFormat.date(it.toLocalDateTime(clock.zone).date) }
            ArtState(
                ArtKind.Partner,
                "We're reviewing your application",
                message = (sent?.let { "Sent $it. " } ?: "") + "It usually takes up to 2 working days. This page updates by itself.",
            )
            SurfaceCard {
                TimelineStep(1, "Application sent", "Your details, area, hours and prices.")
                TimelineStep(2, "We review it", "We check your details and may call you on this number.")
                TimelineStep(3, "Start taking jobs", "Requests from customers near you show up in Jobs.", last = true)
            }
            papers?.let { PapersCard(it, clock) }
            ButtonPair(
                primaryLabel = "Check again",
                onPrimary = viewModel::refresh,
                secondaryLabel = "Change my application",
                onSecondary = viewModel::edit,
                busy = state.checking,
            )
        }
        PartnerStage.REJECTED -> {
            Notice(
                "Your application wasn't approved",
                home.note?.let { "The reviewer said: $it" } ?: "The reviewer didn't leave a reason.",
                Tone.Warning,
            )
            BodyText("Fix what they asked for and send it again. We'll review it as a new application.")
            papers?.let { PapersCard(it, clock) }
            AppButton("Fix and send again", onClick = viewModel::edit)
        }
        PartnerStage.SUSPENDED -> {
            Notice(
                "Your account is paused",
                home.note?.let { "Reason: $it" } ?: "You can't take jobs for now.",
                Tone.Negative,
            )
            BodyText("Customers can't book you while it's paused. Our partner team will contact you on this number.")
            AppButton("Check again", onClick = viewModel::refresh, busy = state.checking, kind = ButtonKind.Secondary, icon = AppIcons.Refresh)
        }
        PartnerStage.APPROVED -> LoadingState()
        PartnerStage.NOT_APPLIED -> Unit
    }
}
