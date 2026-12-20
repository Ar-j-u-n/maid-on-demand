package com.maidondemand.app.feature.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.release.UpdateChecker
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.design.components.UpdateRequiredPage
import com.maidondemand.design.components.UpdateSheet

/**
 * The update the backend asks for, over whatever is on screen: the "Update available" sheet (soft), or the page
 * that blocks the app until it is updated (hard). The server's own title and message win; the words are the
 * fallback, e.g. for the developer menu's pretend update. Back leaves a pretend hard update ([onEndPretend] turns
 * it off), so the developer menu stays within reach.
 */
@Composable
fun UpdatePrompts(updates: UpdateChecker, onEndPretend: () -> Unit) {
    val state by updates.state.collectAsStateWithLifecycle()
    val release = state.release ?: return
    val t = words()
    val notes = release.releaseNotes
    when (state.prompt) {
        UpdateKind.NONE -> Unit
        UpdateKind.SOFT -> UpdateSheet(
            title = release.title ?: t["update.soft.title"],
            message = release.message ?: t("update.soft.message", "version" to release.latestVersion),
            laterLabel = t["update.later"],
            updateLabel = t["update.action"],
            onLater = updates::later,
            onUpdate = updates::update,
            notesTitle = t["update.notes"].takeIf { notes != null },
            notes = notes,
        )
        UpdateKind.HARD -> UpdateRequiredPage(
            title = release.title ?: t["update.hard.title"],
            message = release.message ?: t("update.hard.message", "version" to release.latestVersion),
            updateLabel = t["update.action"],
            onUpdate = updates::update,
            notesTitle = t["update.notes"].takeIf { notes != null },
            notes = notes,
            onBack = if (state.pretend) {
                { onEndPretend(); updates.endPretend() }
            } else {
                null
            },
        )
    }
}
