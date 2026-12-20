package com.maidondemand.partner

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.core.release.AppRelease
import com.maidondemand.core.release.UpdateChecker
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.design.components.UpdateRequiredPage
import com.maidondemand.design.components.UpdateSheet

/**
 * The update the server asks for, over whatever is on screen: the "Update available" sheet (soft), or the page that
 * blocks the app until it is updated (hard). The partner app's words are English in code. Back leaves a pretend hard
 * update ([onEndPretend] turns it off), so Account's switch stays within reach.
 */
@Composable
internal fun PartnerUpdatePrompts(updates: UpdateChecker, onEndPretend: () -> Unit) {
    val state by updates.state.collectAsStateWithLifecycle()
    val release = state.release ?: return
    val notes = release.releaseNotes
    when (state.prompt) {
        UpdateKind.NONE -> Unit
        UpdateKind.SOFT -> UpdateSheet(
            title = release.title ?: "Update available",
            message = release.message ?: softMessage(release),
            laterLabel = "Later",
            updateLabel = "Update",
            onLater = updates::later,
            onUpdate = updates::update,
            notesTitle = "What's new".takeIf { notes != null },
            notes = notes,
        )
        UpdateKind.HARD -> UpdateRequiredPage(
            title = release.title ?: "Update needed",
            message = release.message ?: hardMessage(release),
            updateLabel = "Update",
            onUpdate = updates::update,
            notesTitle = "What's new".takeIf { notes != null },
            notes = notes,
            onBack = if (state.pretend) {
                { onEndPretend(); updates.endPretend() }
            } else {
                null
            },
        )
    }
}

private fun softMessage(release: AppRelease) =
    "Version ${release.latestVersion} of MoD Partner is out. Update to get the newest fixes and features."

private fun hardMessage(release: AppRelease) =
    "This version of MoD Partner no longer works. Update to version ${release.latestVersion} to keep taking jobs."
