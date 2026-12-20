package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing

/**
 * A newer release is out and this one still works: what's new, and "Later" beside "Update". Dismissing the sheet
 * (a swipe, the scrim, back) counts as Later.
 */
@Composable
fun UpdateSheet(
    title: String,
    message: String,
    laterLabel: String,
    updateLabel: String,
    onLater: () -> Unit,
    onUpdate: () -> Unit,
    notesTitle: String? = null,
    notes: String? = null,
) {
    AppBottomSheet(onDismiss = onLater, title = title, message = message) { dismiss ->
        ReleaseNotes(notesTitle, notes)
        Spacer(Modifier.size(Spacing.xs))
        ButtonPair(
            primaryLabel = updateLabel,
            onPrimary = { dismiss(onUpdate) },
            secondaryLabel = laterLabel,
            onSecondary = { dismiss {} },
        )
    }
}

/**
 * This release is no longer supported: a whole page over the app with one way on, "Update". Back can't close it.
 * The app behind stays as it was, so nothing is lost if the update is put off.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun UpdateRequiredPage(
    title: String,
    message: String,
    updateLabel: String,
    onUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    notesTitle: String? = null,
    notes: String? = null,
    /**
     * Null (the real thing): back does nothing, as the app can't be used until it is updated. Given: back runs it,
     * for a page that only pretends (the component catalogue, the developer menu's pretend update).
     */
    onBack: (() -> Unit)? = null,
) {
    BackHandler(enabled = true) { onBack?.invoke() }
    Column(
        modifier.fillMaxSize()
            // Taps stop here: the app drawn underneath can't be used.
            .pointerInput(Unit) {}
            .background(Palette.Canvas).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = Spacing.xl, vertical = Spacing.l),
    ) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.m, Alignment.CenterVertically),
        ) {
            Box(
                Modifier.size(76.dp).clip(CircleShape).background(Palette.Mint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Refresh, contentDescription = null, tint = Palette.LeafDeep, modifier = Modifier.size(40.dp))
            }
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                message,
                Modifier.widthIn(max = 420.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = Palette.Muted,
                textAlign = TextAlign.Center,
            )
            if (notes != null) {
                SurfaceCard(Modifier.widthIn(max = 420.dp)) { ReleaseNotes(notesTitle, notes) }
            }
        }
        AppButton(updateLabel, onClick = onUpdate, modifier = Modifier.fillMaxWidth())
    }
}

/** "What's new" and the release's own notes, when it has some. */
@Composable
private fun ReleaseNotes(title: String?, notes: String?) {
    if (notes.isNullOrBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (title != null) Text(title, style = MaterialTheme.typography.titleSmall)
        BodyText(notes, small = true)
    }
}

/**
 * Profile's "App version 1.0 (1)" with "Check for updates" beside it. [status] goes under the version ("Checking…",
 * "You're on the latest version."); a null [onCheck] hides the button while a check runs.
 */
@Composable
fun AppVersionRow(
    title: String,
    version: String,
    checkLabel: String,
    onCheck: (() -> Unit)?,
    modifier: Modifier = Modifier,
    status: String? = null,
) {
    ActionRow(
        title = title,
        modifier = modifier,
        subtitle = listOfNotNull(version, status).joinToString("\n"),
        icon = AppIcons.Info,
        actionLabel = checkLabel,
        onAction = onCheck,
    )
}
