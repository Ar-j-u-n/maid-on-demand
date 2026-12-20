package com.maidondemand.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Elevation
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

/** A tab of [BottomNav]. [key] identifies it; [badge] is a short count, e.g. "2". */
data class BarItem(val key: String, val label: String, val icon: ImageVector, val badge: String? = null)

object BottomNavDefaults {
    /** The pill's own height. */
    val Height = 64.dp
    /** Space between the pill and the bottom edge (above the system navigation). */
    val Margin = 12.dp
}

/**
 * The tab bar: a white pill floating over the bottom of the page, wide enough for its tabs. Each tab is an
 * icon over a short label; the chosen one sits in a dark capsule with its icon and label in white. A long
 * press on a tab ticks and calls [onLongPress] (shortcuts). Host it in [BottomNavLayout].
 */
@Composable
fun BottomNav(
    items: List<BarItem>,
    selectedKey: String,
    onSelect: (BarItem) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: ((BarItem) -> Unit)? = null,
) {
    val pill = RoundedCornerShape(50)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = BottomNavDefaults.Margin), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .shadow(Elevation.floating, pill, clip = false, ambientColor = Palette.Ink.copy(alpha = 0.18f), spotColor = Palette.Ink.copy(alpha = 0.18f))
                .clip(pill)
                .background(Color.White)
                .border(1.dp, Palette.Line, pill)
                .height(BottomNavDefaults.Height)
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val selected = item.key == selectedKey
                val tint by animateColorAsState(if (selected) Color.White else Palette.Ink, label = "tabTint")
                val fill by animateColorAsState(if (selected) Palette.Ink else Color.Transparent, label = "tabFill")
                Column(
                    Modifier
                        .fillMaxHeight()
                        .widthIn(min = if (items.size > 3) 76.dp else 92.dp)
                        .clip(pill)
                        .background(fill)
                        .pressable(
                            onClick = { onSelect(item) },
                            onLongClick = onLongPress?.let { { it(item) } },
                            role = Role.Tab,
                            onLongClickLabel = if (onLongPress != null) "Shortcuts" else null,
                        )
                        .semantics { this.selected = selected }
                        .padding(horizontal = Spacing.m),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box {
                        Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        if (item.badge != null) {
                            Text(
                                item.badge,
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 10.dp, y = (-4).dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Palette.Danger)
                                    .padding(horizontal = 5.dp),
                                style = MaterialTheme.typography.labelSmall.merge(Numeric),
                                color = Color.White,
                            )
                        }
                    }
                    Text(item.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                }
            }
        }
    }
}

/**
 * The action area at the bottom of a task screen: a white panel along the bottom edge with one main button.
 * With a [title] (the amount, e.g. "₹449") the figure sits on the left, under its [caption], and the button
 * on the right; without, the button spans the panel. [above] holds a line over the button, e.g. a saving.
 * With a [secondaryLabel] the two choices are a [ButtonPair] across the panel, under the figure ("Decline" and
 * "Accept"). Pass it as [AppScaffold]'s bottomBar.
 */
@Composable
fun ActionBar(
    actionLabel: String,
    onAction: () -> Unit,
    title: String? = null,
    caption: String? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    kind: ButtonKind = ButtonKind.Primary,
    above: @Composable (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(topStart = Radius.l, topEnd = Radius.l)
    val pair = secondaryLabel != null && onSecondary != null
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(16.dp, shape, clip = false, ambientColor = Palette.Ink.copy(alpha = 0.25f), spotColor = Palette.Ink.copy(alpha = 0.25f))
            .clip(shape)
            .background(Color.White)
            // Over the tab bar the bar already clears the system navigation; otherwise the white runs beneath it.
            .then(if (LocalBottomNavInset.current > 0.dp) Modifier else Modifier.navigationBarsPadding())
            .padding(horizontal = Spacing.screen, vertical = Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        if (above != null) above()
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (title != null) {
                Column(Modifier.weight(1f).padding(end = Spacing.m)) {
                    if (caption != null) {
                        Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Text(title, style = MaterialTheme.typography.titleLarge.merge(Numeric), maxLines = 1)
                }
            }
            if (!pair) {
                AppButton(actionLabel, onAction, Modifier.weight(if (title != null) 1.15f else 1f), kind = kind, enabled = enabled, busy = busy)
            }
        }
        if (pair) {
            ButtonPair(actionLabel, onAction, secondaryLabel!!, onSecondary!!, primaryEnabled = enabled, busy = busy)
        }
    }
}
