package com.maidondemand.app.feature.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.format.money
import com.maidondemand.core.support.MySupport
import com.maidondemand.core.ui.Load
import com.maidondemand.design.components.ActionRow
import com.maidondemand.design.components.PullToRefresh
import com.maidondemand.design.components.ActivityRow
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.AppTopBar
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.FaqItem
import com.maidondemand.design.components.Hairline
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.Tone
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import kotlinx.datetime.TimeZone

/**
 * Help and support: the customer's recent visits to get help with (each opens its booking, where the report is made),
 * their reports and refunds with where each stands, then the questions everyone asks, by topic.
 */
@Composable
fun HelpScreen(viewModel: HelpViewModel, zone: TimeZone, onBack: () -> Unit, onOpenBooking: (String) -> Unit) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    // A report may have been settled while the customer was away: refresh on return.
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose { }
    }
    AppScaffold(
        topBar = {
            AppTopBar(t["help.title"], onBack = onBack)
        },
    ) { padding ->
        PullToRefresh(state.refreshing, onRefresh = viewModel::pull, modifier = Modifier.fillMaxSize(), topInset = padding.calculateTopPadding()) {
            val topics = state.topics
            val mine = state.mine
            when {
                topics is Load.Loading && mine is Load.Loading -> LoadingState(Modifier.padding(padding))
                topics is Load.Failed && mine is Load.Failed ->
                    FailedState(topics.isOffline, topics.message, onRetry = viewModel::load, modifier = Modifier.padding(padding))
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    when (mine) {
                        is Load.Ready -> Mine(mine.value, zone, onOpenBooking)
                        is Load.Failed -> Notice(t["help.mine.failed"], mine.message, Tone.Warning)
                        Load.Loading -> Unit
                    }
                    when (topics) {
                        is Load.Ready -> topics.value.forEach { topic ->
                            SectionTitle(topic.title)
                            topic.questions.forEach { FaqItem(it.question, it.answer) }
                        }
                        is Load.Failed -> Notice(t["help.topics.failed"], topics.message, Tone.Warning)
                        Load.Loading -> Unit
                    }
                    BodyText(t["money.simulated"], small = true)
                }
            }
        }
    }
}

@Composable
private fun Mine(mine: MySupport, zone: TimeZone, onOpenBooking: (String) -> Unit) {
    val t = words()
    SectionTitle(t["help.visits"])
    if (mine.recent.isEmpty()) {
        BodyText(t("help.visits.none", "hours" to mine.policy.reportHours))
    } else {
        SurfaceCard {
            mine.recent.forEachIndexed { i, visit ->
                if (i > 0) Hairline()
                ActionRow(
                    title = visit.title,
                    subtitle = SupportWords.at(t, visit.start, zone),
                    icon = AppIcons.Help,
                    onClick = { onOpenBooking(visit.bookingId) },
                )
            }
        }
        BodyText(t("help.visits.hint", "hours" to mine.policy.reportHours, "cover" to money(mine.policy.damageCoverPaise)), small = true)
    }
    if (mine.cases.isNotEmpty()) {
        SectionTitle(t["help.reports"])
        SurfaceCard {
            mine.cases.forEach { case ->
                ActivityRow(
                    title = SupportWords.caseTitle(t, case),
                    detail = SupportWords.caseStatus(t, case),
                    time = SupportWords.day(case.openedAt, zone),
                    tone = SupportWords.caseTone(case),
                )
            }
        }
    }
    if (mine.refunds.isNotEmpty()) {
        SectionTitle(t["help.refunds"])
        SurfaceCard {
            mine.refunds.forEach { line ->
                ActivityRow(
                    title = SupportWords.refundTitle(t, line),
                    detail = SupportWords.refundStatus(t, line, zone),
                    time = SupportWords.day(line.at, zone),
                    tone = SupportWords.refundTone(line),
                )
            }
        }
    }
}
