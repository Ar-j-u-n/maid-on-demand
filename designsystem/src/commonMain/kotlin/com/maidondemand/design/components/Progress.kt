package com.maidondemand.design.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Motion
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing

// Progress through a flow of steps (StepProgress, StepPager) and through a visit's journey (JourneyTracker).

/**
 * Where a person is in a flow of steps: "Step 2 of 3" over a bar of [total] segments, those up to [current]
 * (0-based) in green. [label] names the current step for screen readers ("Hours"); the page shows it as its
 * own title.
 */
@Composable
fun StepProgress(current: Int, total: Int, modifier: Modifier = Modifier, label: String? = null) {
    val shown = current.coerceIn(0, (total - 1).coerceAtLeast(0))
    val words = "Step ${shown + 1} of $total"
    Column(
        modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(words, label).joinToString(", ")
                progressBarRangeInfo = ProgressBarRangeInfo((shown + 1).toFloat(), 0f..total.toFloat(), steps = (total - 1).coerceAtLeast(0))
            },
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(words, style = MaterialTheme.typography.labelMedium, color = Palette.Muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            repeat(total) { i ->
                val colour by animateColorAsState(if (i <= shown) Palette.Leaf else Palette.Line, tween(Motion.standard), label = "segment")
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(percent = 50)).background(colour))
            }
        }
    }
}

/**
 * Steps shown one at a time, sliding left as the flow moves on and right as it goes back. [onBack] (null on the
 * first step) also answers the system back button and gesture, so back goes to the previous step rather than
 * leaving the page.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StepPager(step: Int, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, content: @Composable (step: Int) -> Unit) {
    BackHandler(enabled = onBack != null) { onBack?.invoke() }
    AnimatedContent(
        targetState = step,
        modifier = modifier,
        transitionSpec = {
            val forward = targetState > initialState
            val time = tween<androidx.compose.ui.unit.IntOffset>(Motion.standard)
            (slideInHorizontally(time) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(Motion.standard)))
                .togetherWith(slideOutHorizontally(time) { if (forward) -it / 3 else it / 3 } + fadeOut(tween(Motion.quick)))
        },
        label = "steps",
    ) { shown -> content(shown) }
}

/** One step of a visit's journey: its [label] ("On the way") and, once it has happened, its [time] ("10:05 AM"). */
@Immutable
data class JourneyStep(val label: String, val time: String? = null)

/** How a [JourneyTracker] reads each step's state aloud; the caller's words, so they can come from the server. */
@Immutable
data class JourneyWords(val done: String = "done", val now: String = "now", val toCome: String = "to come")

/**
 * A visit's journey across the page: a dot per step joined by a line, with the step's name and time under it.
 * Steps before [current] (0-based) are done (green, with a tick), [current] is ringed in green and its name is
 * bold, later ones are grey. The last step, once reached, shows as done: a finished visit isn't "in progress".
 * Five short steps (Accepted, On the way, Arrived, Started, Done) fit a phone; names wrap to two lines.
 * Screen readers hear each step with its state and time, in order.
 */
@Composable
fun JourneyTracker(
    steps: List<JourneyStep>,
    current: Int,
    modifier: Modifier = Modifier,
    words: JourneyWords = JourneyWords(),
) {
    if (steps.isEmpty()) return
    val last = steps.lastIndex
    val at = current.coerceIn(-1, last)
    Row(modifier.fillMaxWidth().semantics { isTraversalGroup = true }, verticalAlignment = Alignment.Top) {
        steps.forEachIndexed { i, step ->
            val state = when {
                i < at || (i == last && at == last) -> StepState.Done
                i == at -> StepState.Now
                else -> StepState.ToCome
            }
            Column(
                Modifier.weight(1f).clearAndSetSemantics {
                    contentDescription = listOfNotNull(
                        step.label,
                        when (state) { StepState.Done -> words.done; StepState.Now -> words.now; StepState.ToCome -> words.toCome },
                        step.time,
                    ).joinToString(", ")
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth().height(DOT), verticalAlignment = Alignment.CenterVertically) {
                    // The line into this dot is green once this step is reached; the line out once the next is.
                    Connector(visible = i > 0, reached = i <= at, modifier = Modifier.weight(1f))
                    Dot(state)
                    Connector(visible = i < last, reached = i < at, modifier = Modifier.weight(1f))
                }
                Text(
                    step.label,
                    Modifier.padding(top = Spacing.xs, start = Spacing.xxs, end = Spacing.xxs),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (state == StepState.Now) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (state == StepState.ToCome) Palette.Muted else Palette.Ink,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (step.time != null) {
                    Text(step.time, style = MaterialTheme.typography.labelSmall, color = Palette.Muted, textAlign = TextAlign.Center, maxLines = 1)
                }
            }
        }
    }
}

private enum class StepState { Done, Now, ToCome }

private val DOT = 24.dp

@Composable
private fun Connector(visible: Boolean, reached: Boolean, modifier: Modifier) {
    val colour by animateColorAsState(
        when { !visible -> Color.Transparent; reached -> Palette.Leaf; else -> Palette.Line },
        tween(Motion.standard),
        label = "line",
    )
    Box(modifier.height(3.dp).background(colour))
}

@Composable
private fun Dot(state: StepState) {
    when (state) {
        StepState.Done -> Box(Modifier.size(DOT).clip(CircleShape).background(Palette.Leaf), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
        StepState.Now -> Box(
            Modifier.size(DOT).clip(CircleShape).background(Palette.Mint).border(2.dp, Palette.Leaf, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(10.dp).clip(CircleShape).background(Palette.Leaf)) }
        StepState.ToCome -> Box(Modifier.size(DOT).clip(CircleShape).background(Color.White).border(2.dp, Palette.Line, CircleShape))
    }
}
