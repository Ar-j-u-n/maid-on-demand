package com.maidondemand.app.feature.devtools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.AppGraph
import com.maidondemand.app.ui.words
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.simulation.BackendChoice
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.today
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.FieldKind
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.NavRow
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SegmentedControl
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import kotlinx.coroutines.launch

/**
 * Developer / debug menu. Chooses the backend (built into the app, or a maid-booking server at an address) and
 * makes the network misbehave from the next call on. Settings persist across restarts; the banner at the top shows
 * when any simulation is on.
 */
@Composable
fun DevToolsScreen(graph: AppGraph, onBack: () -> Unit, onOpenDesignSystem: () -> Unit) {
    val t = words()
    val settings by graph.simulation.settings.collectAsStateWithLifecycle()
    var resetDone by rememberSaveable { mutableStateOf(false) }
    val backend = settings.backend ?: graph.defaultBackend

    AppScaffold(topBar = { AppTopBar(t["dev.title"], onBack = onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            BodyText(t["dev.intro"])
            if (resetDone && settings.isQuiet) Notice(t["dev.reset.done.title"], t["dev.reset.done.body"], Tone.Positive)

            BackendPanel(backend, graph::chooseBackend)
            if (backend == BackendChoice.SERVER) ServerPanel(graph)

            SurfaceCard {
                SectionTitle(t["dev.network"])
                Caption(t["dev.latency"])
                SegmentedControl(
                    Latency.entries,
                    settings.latency,
                    { t["dev.latency.${it.name}"] },
                    graph.simulation::setLatency,
                    Modifier.padding(vertical = Spacing.s),
                )
                BodyText(t["dev.latency.${settings.latency.name}.detail"], small = true)
                ToggleRow(t["dev.offline"], t["dev.offline.detail"], settings.offline, graph.simulation::setOffline)
            }

            SurfaceCard {
                SectionTitle(t["dev.failures"])
                // Only what this backend can stage: the server has no "bank still deciding".
                Failure.entries.filter { it.worksWithServer || backend == BackendChoice.BUILT_IN }.forEach { failure ->
                    Column(Modifier.padding(bottom = Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Caption(t["dev.failure.${failure.name}.title"])
                        BodyText(t["dev.failure.${failure.name}.detail"], small = true)
                        SegmentedControl(
                            FailureMode.entries,
                            settings.mode(failure),
                            { t["dev.mode.${it.name}"] },
                            { graph.simulation.setFailure(failure, it) },
                        )
                    }
                }
            }

            graph.updates?.let { UpdatePanel(graph, settings.updatePrompt ?: UpdateKind.NONE) }

            SurfaceCard {
                SectionTitle(t["dev.reset"])
                BodyText(
                    t(
                        "dev.clock",
                        "date" to IstFormat.date(graph.clock.today()),
                        "time" to IstFormat.time(graph.clock.now(), graph.clock.zone),
                    ),
                    small = true,
                )
                AppButton(
                    t["dev.reset.action"],
                    onClick = { graph.resetDemo(); resetDone = true },
                    modifier = Modifier.padding(top = Spacing.s),
                    kind = ButtonKind.Secondary,
                )
            }

            SurfaceCard { NavRow(t["dev.designSystem"], onOpenDesignSystem, AppIcons.Settings, detail = t["dev.designSystem.detail"]) }
        }
    }
}

/** A pretend update, to see the prompts; asks again at once so the prompt shows on leaving the menu. */
@Composable
private fun UpdatePanel(graph: AppGraph, kind: UpdateKind) {
    val t = words()
    val scope = rememberCoroutineScope()
    SurfaceCard {
        SectionTitle(t["dev.update"])
        Column(Modifier.padding(top = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            BodyText(t["dev.update.help"], small = true)
            SegmentedControl(
                UpdateKind.entries,
                kind,
                { t["dev.update.${it.name}"] },
                { chosen ->
                    graph.simulation.setUpdatePrompt(chosen)
                    graph.updates?.let { scope.launch { it.checkNow() } }
                },
            )
            BodyText(t["dev.update.${kind.name}.detail"], small = true)
        }
    }
}

/** Which backend answers. Switching signs the customer out (see [AppGraph.chooseBackend]). */
@Composable
private fun BackendPanel(backend: BackendChoice, onChoose: (BackendChoice) -> Unit) {
    val t = words()
    SurfaceCard {
        SectionTitle(t["dev.backend"])
        Column(Modifier.padding(top = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            BodyText(t["dev.backend.help"], small = true)
            SegmentedControl(BackendChoice.entries, backend, { t["dev.backend.${it.name}"] }, onChoose)
            BodyText(t("dev.backend.${backend.name}.detail", "code" to DEMO_SIGN_IN_CODE), small = true)
        }
    }
}

/**
 * Where requests go. The server address is edited locally and saved when checked, so typing "http://"
 * never leaves a half-written address in use.
 */
@Composable
private fun ServerPanel(graph: AppGraph) {
    val t = words()
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf(graph.serverUrl) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Tone, String>?>(null) }

    SurfaceCard {
        SectionTitle(t["dev.server"])
        Column(Modifier.padding(top = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            BodyText(t["dev.server.help"], small = true)
            AppTextField(address, { address = it; result = null }, t["dev.server.address"], kind = FieldKind.Url)
            AppButton(
                if (checking) t["dev.server.checking"] else t["dev.server.check"],
                busy = checking,
                enabled = address.isNotBlank(),
                kind = ButtonKind.Secondary,
                onClick = {
                    graph.simulation.setServerUrl(if (address.trim().trimEnd('/') == graph.defaultServerUrl) null else address)
                    address = graph.serverUrl
                    checking = true
                    scope.launch {
                        result = try {
                            val count = graph.serverApi.checkConnection()
                            Tone.Positive to t("dev.server.connected", "url" to graph.serverUrl, "count" to count)
                        } catch (e: ApiError) {
                            Tone.Negative to (e.message ?: t["dev.server.couldNotConnect"])
                        } finally {
                            checking = false
                        }
                    }
                },
            )
            result?.let { (tone, message) ->
                Notice(if (tone == Tone.Positive) t["dev.server.reachable"] else t["dev.server.unreachable"], message, tone)
            }
        }
    }
}
