package com.maidondemand.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

/** The meaning of a status colour. Every coloured label, notice and strip takes one. */
enum class Tone { Neutral, Positive, Warning, Negative, Info }

private fun toneColors(tone: Tone): Pair<Color, Color> = when (tone) {
    Tone.Neutral -> Palette.Well to Palette.Muted
    Tone.Positive -> Palette.Mint to Palette.LeafDeep
    Tone.Warning -> Palette.MarigoldSoft to Color(0xFF5C4100)
    Tone.Negative -> Palette.DangerSoft to Color(0xFF7A1C16)
    Tone.Info -> Palette.OfferSoft to Color(0xFF173E8C)
}

/** The text colour for [tone], as a pill uses it: for a status written inline. */
internal fun toneTextColor(tone: Tone): Color = toneColors(tone).second

/** A short status label, e.g. "Confirmed" or "Earliest 10:00 AM". */
@Composable
fun Pill(text: String, tone: Tone = Tone.Neutral, modifier: Modifier = Modifier) {
    val (bg, fg) = toneColors(tone)
    Text(
        text,
        modifier = modifier.clip(RoundedCornerShape(50)).background(bg.copy(alpha = 0.9f)).padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = fg,
    )
}

/** A full-width message in a card: what happened, and optional actions under it. */
@Composable
fun Notice(
    title: String,
    message: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    val (bg, fg) = toneColors(tone)
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.m)).background(bg.copy(alpha = 0.92f)).padding(Spacing.l),
    ) {
        Icon(
            when (tone) {
                Tone.Positive -> AppIcons.Done
                Tone.Warning, Tone.Negative -> AppIcons.Warning
                else -> AppIcons.Info
            },
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(Spacing.m))
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = fg)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = fg)
            content()
        }
    }
}

/** A thin strip across the top of the app, e.g. "You're offline". Tap to act on it. */
@Composable
fun StatusStrip(text: String, tone: Tone, visible: Boolean, onClick: () -> Unit) {
    val (bg, fg) = when (tone) {
        Tone.Negative -> Palette.Ink to Color.White
        else -> toneColors(tone)
    }
    AnimatedVisibility(visible) {
        Text(
            text,
            Modifier
                .fillMaxWidth()
                .background(bg)
                .pressable(onClick = onClick, role = Role.Button)
                .padding(horizontal = Spacing.l, vertical = 7.dp),
            color = fg,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** Centred message with up to two actions: empty, error and offline states. */
@Composable
fun MessageState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().padding(horizontal = Spacing.xxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.s))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        val primary = actionLabel?.let { label -> onAction?.let { label to it } }
        val secondary = secondaryLabel?.let { label -> onSecondary?.let { label to it } }
        if (primary != null || secondary != null) Spacer(Modifier.height(Spacing.xl))
        when {
            primary != null && secondary != null -> ButtonPair(primary.first, primary.second, secondary.first, secondary.second)
            primary != null -> AppButton(primary.first, primary.second)
            secondary != null -> AppButton(secondary.first, secondary.second, kind = ButtonKind.Secondary)
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier, label: String? = null) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Palette.Leaf, strokeWidth = 3.dp)
        if (label != null) {
            Spacer(Modifier.height(Spacing.m))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A failed load. Offline gets its own words: the screen reloads by itself on reconnect. */
@Composable
fun FailedState(offline: Boolean, message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    MessageState(
        title = if (offline) "You're offline" else "Couldn't load this",
        message = if (offline) "We'll load this as soon as you're back online." else message,
        actionLabel = "Try again",
        onAction = onRetry,
        modifier = modifier,
    )
}

/** A thin bar under the header while a screen refreshes data it already shows. */
@Composable
fun ProgressStrip(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible, modifier) {
        LinearProgressIndicator(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).clip(RoundedCornerShape(50)),
            color = Palette.Leaf,
            trackColor = Palette.Mint,
        )
    }
}
