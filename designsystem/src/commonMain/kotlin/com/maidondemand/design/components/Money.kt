package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

/**
 * One amount that matters more than anything else on the screen: a balance, the week's earnings. A white card
 * with the figure large in leaf, so it reads first; [footer] holds what qualifies it (a pill saying what
 * expires, a button). Sits well overlapping a [BrandHeader].
 */
@Composable
fun HeroAmountCard(
    label: String,
    amount: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    footer: @Composable (ColumnScope.() -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .shadow(6.dp, RoundedCornerShape(Radius.l), clip = false, ambientColor = Palette.Ink.copy(alpha = 0.15f), spotColor = Palette.Ink.copy(alpha = 0.15f))
            .flat(RoundedCornerShape(Radius.l))
            .padding(horizontal = Spacing.xl, vertical = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = Palette.Ink)
        Text(amount, style = MaterialTheme.typography.displayMedium.merge(Numeric), color = Palette.Leaf)
        if (caption != null) Text(caption, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        if (footer != null) {
            Spacer(Modifier.size(Spacing.s))
            footer()
        }
    }
}

/**
 * An amount to pick, e.g. how much to add, in a white box; what it earns ([badge], "+₹12.50") hangs off its
 * top edge in offer blue so the extra is seen either way. Selected is mint with a leaf edge.
 */
@Composable
fun AmountChip(amount: String, selected: Boolean, onClick: () -> Unit, badge: String? = null, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radius.m)
    Box(modifier.padding(top = if (badge != null) 9.dp else 0.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minWidth = 92.dp)
                .alpha(if (enabled) 1f else 0.45f)
                .pressable(onClick = onClick, enabled = enabled, role = Role.RadioButton)
                .semantics { this.selected = selected }
                .flat(shape, selected)
                .padding(horizontal = Spacing.l, vertical = Spacing.l),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(amount, style = MaterialTheme.typography.titleMedium.merge(Numeric), color = if (selected) Palette.LeafDeep else Palette.Ink)
        }
        if (badge != null) {
            Text(
                badge,
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-9).dp)
                    .clip(RoundedCornerShape(50))
                    .background(Palette.Offer)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall.merge(Numeric),
                color = Color.White,
            )
        }
    }
}

/**
 * A line of a statement: what moved, when, and by how much. Money in is leaf, money out is ink, so the two read
 * apart without colour alone (the amount carries its sign). [tag] marks the bucket or state ("Bonus", "Expired").
 */
@Composable
fun LedgerRow(
    title: String,
    subtitle: String,
    amount: String,
    incoming: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tag: String? = null,
) {
    Row(modifier.fillMaxWidth().padding(vertical = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (incoming) Palette.Mint else Palette.Line), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (incoming) Palette.LeafDeep else Palette.Muted, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(Spacing.m))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                amount,
                style = MaterialTheme.typography.titleSmall.merge(Numeric),
                color = if (incoming) Palette.Leaf else Palette.Ink,
            )
            if (tag != null) Text(tag, style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
        }
    }
}

/**
 * A square shortcut to a main place of an account (bookings, balance, help): white, icon at the top left,
 * label under it. Put two or three in a row with equal weight; [detail] is a live figure, e.g. the balance,
 * shown as a small mint tag beside the icon.
 */
@Composable
fun ShortcutTile(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    Column(
        modifier
            .pressable(onClick = onClick, role = Role.Button)
            .flat(RoundedCornerShape(Radius.l))
            .padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Palette.Ink, modifier = Modifier.size(24.dp))
            Spacer(Modifier.weight(1f))
            if (detail != null) {
                Text(
                    detail,
                    Modifier.clip(RoundedCornerShape(50)).background(Palette.Mint).padding(horizontal = 6.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall.merge(Numeric),
                    color = Palette.LeafDeep,
                    maxLines = 1,
                )
            }
        }
        Text(label, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2)
    }
}

/** A point of an explanation with its icon, e.g. how a balance works. Stack a few in a [SurfaceCard]. */
@Composable
fun IconLine(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = Palette.Leaf, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Spacer(Modifier.width(Spacing.m))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.Ink, textAlign = TextAlign.Start)
    }
}

/**
 * A code to pass on, e.g. a referral code: letter-spaced so it reads out easily, with one action beside it
 * ("Copy code"). For a short numeric code read aloud in person, use [CodeDisplay].
 */
@Composable
fun CopyableCode(code: String, actionLabel: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            code,
            Modifier.weight(1f),
            style = MaterialTheme.typography.headlineMedium.merge(Numeric).copy(letterSpacing = 4.sp),
            color = Palette.LeafDeep,
        )
        TextAction(actionLabel, onClick = onAction)
    }
}

/**
 * Gift cards, offered: a drawn gift card (leaf, with a marigold ribbon and the gift mark on it) carrying [face],
 * then [body] on what it does, then [actions] (Buy and Add a code, as a [ButtonPair]). Decorative: the card is
 * read as its text.
 */
@Composable
fun GiftCardPromo(face: String, body: String, modifier: Modifier = Modifier, actions: @Composable ColumnScope.() -> Unit) {
    SurfaceCard(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(Radius.m))
                .background(Brush.linearGradient(listOf(Palette.Leaf, Palette.LeafDeep))),
        ) {
            // The ribbon, with the gift mark where a bow would sit.
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 56.dp).fillMaxHeight().width(12.dp).background(Palette.Marigold))
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = 38.dp).size(48.dp).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Gift, null, tint = Palette.LeafDeep, modifier = Modifier.size(24.dp))
            }
            Text(
                face,
                Modifier.align(Alignment.CenterStart).padding(start = Spacing.l, end = 120.dp),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
            )
        }
        Spacer(Modifier.height(Spacing.m))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        Spacer(Modifier.height(Spacing.l))
        actions()
    }
}
