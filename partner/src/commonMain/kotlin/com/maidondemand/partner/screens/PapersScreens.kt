package com.maidondemand.partner.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.core.partner.ReviewPapers
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.PictureChoice
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TextAction
import com.maidondemand.design.components.Tone
import com.maidondemand.partner.PapersSheet
import com.maidondemand.partner.PapersViewModel
import com.maidondemand.partner.UpiViewModel
import com.maidondemand.partner.resources.Res
import kotlinx.datetime.toLocalDateTime

/**
 * The ID photo and references that go with an application, and their sheets. Shown while the application waits
 * for review or after it was turned down; the server refuses changes after that.
 */
@Composable
internal fun PapersCard(viewModel: PapersViewModel, clock: AppClock) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }
    when (state.sheet) {
        PapersSheet.PHOTO -> IdPhotoSheet(viewModel)
        PapersSheet.REFERENCES -> ReferencesSheet(viewModel)
        null -> Unit
    }
    state.message?.let { message ->
        Notice("Saved", message, Tone.Positive) { TextAction("Dismiss", onClick = viewModel::dismissMessage) }
    }
    SurfaceCard {
        SectionTitle("For your review")
        when (val loaded = state.papers) {
            Load.Loading -> LoadingState()
            is Load.Failed -> Caption("Can't load your ID and references. ${loaded.message}")
            is Load.Ready -> PapersRows(loaded.value, clock, onPhoto = viewModel::openPhoto, onReferences = viewModel::openReferences)
        }
    }
}

@Composable
private fun PapersRows(papers: ReviewPapers, clock: AppClock, onPhoto: () -> Unit, onReferences: () -> Unit) {
    Caption(
        if (papers.complete) "We check these before approving you. Only our review team can see your ID."
        else "Add a photo of an ID document and someone who can vouch for your work. We check them before approving you.",
    )
    val photo = papers.idPhoto
    val added = photo?.let { "Added ${IstFormat.date(it.uploadedAt.toLocalDateTime(clock.zone).date)}" }
    val referenceCount = papers.references.size
    if (papers.canChange) {
        NavRow("Photo of your ID", onPhoto, AppIcons.Shield, detail = added ?: "Add")
        Hairline()
        NavRow(
            "References",
            onReferences,
            AppIcons.People,
            detail = if (referenceCount == 0) "Add up to ${papers.maxReferences}" else if (referenceCount == 1) "1 added" else "$referenceCount added",
        )
    } else {
        Caption("Your profile has been reviewed, so these can't change now.")
    }
}

/** The demo picker: sample pictures shipped with the app stand in for the camera and gallery. */
@Composable
private fun IdPhotoSheet(viewModel: PapersViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val uris = viewModel.samples.associateBy { Res.getUri(it.path) }
    FormSheet(
        title = "Photo of your ID",
        message = "Demo picker: this build offers sample pictures instead of your camera or gallery. Pick one to send it.",
        confirmLabel = "Send photo",
        onConfirm = viewModel::uploadPicked,
        onDismiss = viewModel::closeSheet,
        busy = state.busy,
        error = state.error,
        confirmEnabled = state.picked != null,
    ) {
        PictureChoice(
            urls = uris.keys.toList(),
            selected = uris.entries.firstOrNull { it.value == state.picked }?.key,
            onPick = { uri -> uris[uri]?.let(viewModel::pick) },
            label = { uri -> uris[uri]?.label.orEmpty() },
        )
        Caption("JPEG or PNG, under 5 MB. A new photo replaces the one before.")
    }
}

@Composable
private fun ReferencesSheet(viewModel: PapersViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FormSheet(
        title = "References",
        message = "Someone who has seen your work, like a past employer or a customer. Not your own number. We may call them.",
        confirmLabel = "Save references",
        onConfirm = viewModel::saveReferences,
        onDismiss = viewModel::closeSheet,
        busy = state.busy,
        error = state.error,
    ) {
        state.drafts.forEachIndexed { index, draft ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Caption("Reference ${index + 1}")
                if (state.drafts.size > 1 || !draft.blank) TextAction("Remove", onClick = { viewModel.removeReference(index) })
            }
            AppTextField(draft.name, { viewModel.setName(index, it) }, "Full name", kind = FieldKind.Name, enabled = !state.busy)
            AppTextField(
                draft.mobile,
                { viewModel.setMobile(index, it) },
                "Mobile number",
                kind = FieldKind.Phone,
                prefix = "+91 ",
                enabled = !state.busy,
            )
        }
        if (state.canAddReference) SmallButton("Add another", onClick = viewModel::addReference, icon = AppIcons.Add)
    }
}

/** Where payouts go, as a row in a card; tapping it opens [UpiSheet]. */
@Composable
internal fun UpiRow(viewModel: UpiViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NavRow(
        "UPI ID for payouts",
        viewModel::open,
        AppIcons.Wallet,
        detail = when (val loaded = state.upiId) {
            Load.Loading -> null
            is Load.Failed -> "Can't load"
            is Load.Ready -> loaded.value ?: "Add one"
        },
    )
}

/** Adds or changes the UPI ID payouts go to (simulated). */
@Composable
internal fun UpiSheet(viewModel: UpiViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.editing) return
    FormSheet(
        title = if (state.upiId.valueOrNull == null) "Add your UPI ID" else "Change your UPI ID",
        message = "Withdrawals go here. Payouts are simulated: no real money moves.",
        confirmLabel = "Save",
        onConfirm = viewModel::save,
        onDismiss = viewModel::close,
        busy = state.saving,
        error = state.error,
    ) {
        AppTextField(
            state.draft,
            viewModel::setDraft,
            "UPI ID",
            kind = FieldKind.Url,
            placeholder = "name@bank",
            help = "Like asha@okaxis. Check it twice: payouts can't be pulled back.",
            enabled = !state.saving,
            onDone = viewModel::save,
        )
    }
}
