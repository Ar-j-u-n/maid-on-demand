package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.maidondemand.design.glass.glass
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

private val cardShape = RoundedCornerShape(Radius.l)

/**
 * The container for grouped content: white with a hairline edge on the grey page. Tappable and
 * long-pressable when given handlers (it squishes under the finger; a long press ticks and usually opens an
 * [ActionSheet]). [padding] false lets rows run to the edges (a list of [NavRow]s).
 */
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    padding: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .pressable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = onLongClickLabel)
            .flat(cardShape)
            .then(if (padding) Modifier.padding(Spacing.l) else Modifier),
        content = content,
    )
}

/**
 * The list item of both apps: who (avatar and title), what and when (subtitle), how much (trailing),
 * and its state (footer pills). Used for professionals, bookings, jobs and payouts.
 */
@Composable
fun SummaryCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    avatarName: String? = null,
    trailing: String? = null,
    trailingCaption: String? = null,
    meta: @Composable (() -> Unit)? = null,
    footer: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    SurfaceCard(modifier, onClick = onClick, onLongClick = onLongClick, onLongClickLabel = if (onLongClick != null) "Quick actions" else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (avatarName != null) {
                Avatar(avatarName)
                Spacer(Modifier.width(Spacing.m))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                meta?.invoke()
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (trailing != null) {
                Column(Modifier.padding(start = Spacing.m), horizontalAlignment = Alignment.End) {
                    Text(trailing, style = MaterialTheme.typography.titleLarge.merge(Numeric))
                    if (trailingCaption != null) {
                        Text(trailingCaption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (footer != null) {
            Spacer(Modifier.size(Spacing.m))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) { footer() }
        }
    }
}

/**
 * One choice among a few (a payment method, a professional, a working day). Selected reads as mint with a
 * leaf edge and a filled radio.
 */
@Composable
fun SelectableCard(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val shape = RoundedCornerShape(Radius.m)
    Row(
        modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f)
            .pressable(onClick = onClick, enabled = enabled, role = Role.RadioButton)
            .semantics { this.selected = selected }
            .flat(shape, selected)
            .padding(horizontal = Spacing.l, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (selected) Palette.LeafDeep else Palette.Muted, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(Spacing.m))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelLarge.merge(Numeric), color = if (selected) Palette.LeafDeep else Palette.Muted)
            Spacer(Modifier.width(Spacing.s))
        }
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (selected) Palette.Leaf else Color.Transparent)
                .border(1.5.dp, if (selected) Palette.Leaf else Palette.Line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(AppIcons.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
    }
}

/** A day in a horizontal strip of dates: "Today", "Tomorrow", "Mon" over "21 Dec". Selected is mint with a leaf edge. */
@Composable
fun DateTile(top: String, day: String, bottom: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.s)
    Column(
        Modifier
            .width(88.dp)
            .pressable(onClick = onClick, role = Role.RadioButton)
            .semantics { this.selected = selected }
            .flat(shape, selected)
            .padding(vertical = Spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(top, style = MaterialTheme.typography.labelLarge, color = if (selected) Palette.LeafDeep else Palette.Ink)
        Text("$day $bottom", style = MaterialTheme.typography.labelSmall.merge(Numeric), color = if (selected) Palette.LeafDeep else Palette.Muted)
    }
}

/** A headline number with a label: earnings, visit counts. */
@Composable
fun StatTile(value: String, label: String, modifier: Modifier = Modifier, emphasis: Boolean = false) {
    val shape = RoundedCornerShape(Radius.l)
    Column(
        modifier
            .then(
                if (emphasis) {
                    Modifier.clip(shape).background(Palette.Leaf)
                } else {
                    Modifier.flat(shape)
                },
            )
            .padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(value, style = MaterialTheme.typography.headlineMedium.merge(Numeric), color = if (emphasis) Color.White else Palette.Ink)
        Text(label, style = MaterialTheme.typography.bodySmall, color = if (emphasis) Color.White.copy(alpha = 0.8f) else Palette.Muted)
    }
}

/** One figure of a [StatStrip]: the [value] ("₹1,240", "3") over its [label] ("Earned", "Visits"). */
@Immutable
data class Stat(val value: String, val label: String)

/**
 * A few figures for the same period side by side in one white card: equal columns split by thin lines, each a
 * number over its label, so no figure looks bigger or smaller than its neighbours. [footnote] adds one line under
 * them ("After 20% commission. Tips are all yours."). When there is nothing to count yet, pass [empty]: the card
 * says so in one line instead of showing a row of zeros. Screen readers hear each column as one item.
 */
@Composable
fun StatStrip(stats: List<Stat>, modifier: Modifier = Modifier, footnote: String? = null, empty: String? = null) {
    Column(
        modifier.fillMaxWidth().flat(cardShape).padding(horizontal = Spacing.m, vertical = Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        if (empty != null) {
            Text(
                empty,
                Modifier.fillMaxWidth().padding(horizontal = Spacing.s),
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
                textAlign = TextAlign.Center,
            )
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                stats.forEachIndexed { i, stat ->
                    if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Line))
                    Column(
                        Modifier.weight(1f).padding(horizontal = Spacing.xs).clearAndSetSemantics { contentDescription = "${stat.label}: ${stat.value}" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
                    ) {
                        Text(
                            stat.value,
                            style = MaterialTheme.typography.titleLarge.merge(Numeric),
                            color = Palette.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            stat.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.Muted,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
        if (footnote != null) {
            Text(
                footnote,
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * A short code shown to be read aloud, e.g. the 4-digit start code a customer gives their
 * professional. Digits sit in separate mint cells so they are easy to read across a room.
 */
@Composable
fun CodeDisplay(code: String, label: String, modifier: Modifier = Modifier) {
    // One item for a screen reader, digit by digit ("0 4 1 3", not "four hundred and thirteen").
    val spoken = label + ": " + code.toList().joinToString(" ")
    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Caption(label)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            code.forEach { digit ->
                Box(Modifier.size(width = 52.dp, height = 64.dp).flat(RoundedCornerShape(Radius.s), selected = true), contentAlignment = Alignment.Center) {
                    Text(digit.toString(), style = MaterialTheme.typography.headlineMedium.merge(Numeric), color = Palette.LeafDeep)
                }
            }
        }
    }
}

/** The big tick at the top of a success screen. */
@Composable
fun SuccessMark(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(76.dp)
            .clip(CircleShape)
            .background(Palette.Leaf),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AppIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(42.dp))
    }
}

/**
 * Initials on a colour picked from the name, so each person is recognisable at a glance. A blank [name] shows a
 * person on a white disc instead, e.g. for the signed-in customer on the profile's dark header.
 */
@Composable
fun Avatar(name: String, size: androidx.compose.ui.unit.Dp = 48.dp) {
    if (name.isBlank()) {
        Box(Modifier.size(size).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Person, null, tint = Palette.Muted, modifier = Modifier.size(size * 0.6f))
        }
        return
    }
    val hues = listOf(Color(0xFF0B6E4F), Color(0xFF8A4B08), Color(0xFF1F5E8C), Color(0xFF7A2E5C), Color(0xFF4B5A12), Color(0xFF5B3FA0))
    val color = hues[(name.hashCode() and 0x7fffffff) % hues.size]
    val initials = name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, color = color, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

/** "★ 4.8 (212)". [ratingText] is the rating already formatted, e.g. "4.8". */
@Composable
fun RatingBadge(ratingText: String, reviewCount: Int? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(AppIcons.Star, contentDescription = null, tint = Palette.Marigold, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(3.dp))
        Text(ratingText, style = MaterialTheme.typography.labelLarge)
        if (reviewCount != null) {
            Text(" ($reviewCount)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * A pane of live glass for content that floats over a backdrop rather than scrolling in a list:
 * the login form over video, a hero over the ambient wash.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    tone: com.maidondemand.design.glass.GlassTone = com.maidondemand.design.glass.GlassTone.Light,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().glass(RoundedCornerShape(Radius.xl), tone).padding(Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
        content = content,
    )
}

/**
 * One booking in a list, as people know it from other home-service apps: a picture, the title, "Status · when", a
 * line about who comes and for how long, and one action ("Book again", "Show start code"). Rows sit on the page
 * with a [Hairline] between them, not in cards, and never show a booking id: the detail page has the short
 * reference. A long press can offer more ([onLongClick]).
 */
@Composable
fun BookingRow(
    title: String,
    status: String,
    whenLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    statusTone: Tone = Tone.Neutral,
    imageUrl: String? = null,
    avatarName: String? = null,
    detail: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .pressable(onClick = onClick, onLongClick = onLongClick, role = Role.Button, onLongClickLabel = onLongClickLabel)
            .padding(vertical = Spacing.l),
        verticalAlignment = Alignment.Top,
    ) {
        when {
            imageUrl != null -> RemoteImage(imageUrl, Modifier.size(56.dp).clip(RoundedCornerShape(Radius.m)))
            avatarName != null -> Avatar(avatarName, 56.dp)
        }
        if (imageUrl != null || avatarName != null) Spacer(Modifier.width(Spacing.l))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // The status and the time on lines of their own, not joined with a dot.
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                color = toneTextColor(statusTone),
                fontWeight = FontWeight.SemiBold,
            )
            Text(whenLabel, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            if (!detail.isNullOrBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (action != null) {
                // 36 dp to look at, 48 dp to tap.
                SmallButton(action, onAction, Modifier.padding(top = Spacing.xs).minimumInteractiveComponentSize())
            }
        }
    }
}
