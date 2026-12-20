package com.maidondemand.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.maidondemand.app.ui.words
import com.maidondemand.core.simulation.FailureMode
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.design.components.StatusStrip
import com.maidondemand.design.components.Tone

/**
 * App-wide strips under the status bar: which server the app talks to when the developer menu points it
 * somewhere other than the default, "You're offline", and a reminder when the developer menu is injecting
 * failures. Each opens the developer menu. Only shown when something is on.
 */
@Composable
fun StatusBanners(settings: SimulationSettings, serverUrl: String, onOpenDevTools: () -> Unit, modifier: Modifier = Modifier) {
    val t = words()
    // Failures the server can't stage do nothing now, so they aren't worth a warning.
    val active = settings.failures.filter { (failure, mode) -> mode != FailureMode.OFF && failure.worksWithServer }
    val parts = buildList {
        if (settings.latency == Latency.SLOW) add(t["banner.slowNetwork"])
        active.forEach { (failure, mode) ->
            add(t("banner.failure", "failure" to t["dev.failure.${failure.name}.title"], "mode" to t["dev.mode.${mode.name}"]))
        }
        settings.updatePrompt?.let { add(t("banner.update", "kind" to t["dev.update.${it.name}"])) }
    }
    Column(modifier.fillMaxWidth()) {
        StatusStrip(t("banner.server", "url" to serverUrl), Tone.Positive, settings.serverUrl != null, onOpenDevTools)
        StatusStrip(t["banner.offline"], Tone.Negative, settings.offline, onOpenDevTools)
        StatusStrip(t("banner.simulating", "parts" to parts.joinToString(t["banner.separator"])), Tone.Warning, parts.isNotEmpty(), onOpenDevTools)
    }
}
