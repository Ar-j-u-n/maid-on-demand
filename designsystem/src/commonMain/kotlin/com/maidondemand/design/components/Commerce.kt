package com.maidondemand.design.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

// Components for picking and paying for a service: the home grid, the service page, the schedule sheet and
// the cart. They take plain values; screens decide what to show.

/**
 * A service in the home grid: its photo, the name, the price (and a struck [wasPrice] when there really is
 * one), and a rating tag over the photo's top right corner. Three to a row.
 */
@Composable
fun ServiceTile(
    title: String,
    price: String,
    art: ArtKind,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    wasPrice: String? = null,
    rating: String? = null,
    tag: String? = null,
) {
    Column(
        modifier
            .pressable(onClick = onClick, role = Role.Button)
            .flat(RoundedCornerShape(Radius.l)),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.05f).background(Palette.Well)) {
            Art(art, Modifier.fillMaxWidth().fillMaxHeight())
            if (rating != null) {
                Row(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(Spacing.xs)
                        .clip(RoundedCornerShape(Radius.s))
                        .background(Color.White)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(AppIcons.Star, null, tint = Palette.Marigold, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(rating, style = MaterialTheme.typography.labelSmall.merge(Numeric), color = Palette.Ink, maxLines = 1)
                }
            }
            if (tag != null) {
                Text(
                    tag,
                    Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(bottomEnd = Radius.s))
                        .background(Palette.Leaf)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
        }
        Column(Modifier.padding(horizontal = Spacing.s, vertical = Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            // One line: three tiles to a row leave about 85dp for "Dishwashing" on a 360dp phone.
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            PriceTag(price, wasPrice)
        }
    }
}

/** "₹47 ~~₹125~~": a price, and the struck price it replaces when there is one. */
@Composable
fun PriceTag(price: String, wasPrice: String? = null, large: Boolean = false) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(price, style = (if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge).merge(Numeric), color = Palette.Ink)
        if (wasPrice != null) {
            Spacer(Modifier.width(Spacing.xs))
            Text(
                wasPrice,
                style = MaterialTheme.typography.labelSmall.merge(Numeric).copy(textDecoration = TextDecoration.LineThrough),
                color = Palette.Muted,
            )
        }
    }
}

/**
 * A wide banner: a short [title] and [body] on white, a photo filling the right third, and an optional
 * [actionLabel] as a dark pill. [tint] only colours the title: Leaf for the brand, Offer blue for money offers.
 */
enum class BannerTint { Leaf, Offer, Mint }

@Composable
fun PromoBanner(
    title: String,
    body: String,
    art: ArtKind,
    modifier: Modifier = Modifier,
    tint: BannerTint = BannerTint.Leaf,
    actionLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val accent = when (tint) {
        BannerTint.Leaf, BannerTint.Mint -> Palette.Ink
        BannerTint.Offer -> Palette.Offer
    }
    // The text decides the height; the photo is laid out after it (matchParentSize), so a tall photo never
    // stretches the banner.
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp)
            .pressable(onClick = onClick, role = Role.Button)
            .flat(RoundedCornerShape(Radius.l)),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = Spacing.l, top = Spacing.l, bottom = Spacing.l, end = 118.dp + Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = accent)
            Text(body, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            if (actionLabel != null) {
                Spacer(Modifier.height(Spacing.s))
                Text(
                    actionLabel,
                    Modifier
                        .clip(RoundedCornerShape(Radius.s))
                        .background(Palette.Ink)
                        .padding(horizontal = Spacing.m, vertical = 7.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                )
            }
        }
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Art(art, Modifier.width(118.dp).fillMaxHeight())
        }
    }
}

/**
 * One way to have a service, e.g. "60 mins" at a price, with "Add" that becomes "Added" once chosen. For a
 * row of lengths or packages on a service page.
 */
@Composable
fun OptionCard(
    title: String,
    price: String,
    added: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    wasPrice: String? = null,
    caption: String? = null,
) {
    Column(
        modifier
            .widthIn(min = 120.dp)
            .semantics { selected = added }
            .flat(RoundedCornerShape(Radius.l), added)
            .padding(Spacing.m),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium.merge(Numeric))
        PriceTag(price, wasPrice)
        if (caption != null) Text(caption, style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
        Spacer(Modifier.height(Spacing.xs))
        if (added) {
            Row(
                Modifier
                    .height(36.dp)
                    .pressable(onClick = onToggle, role = Role.Button, onClickLabel = "Remove")
                    .clip(RoundedCornerShape(Radius.s))
                    .background(Palette.Leaf)
                    .padding(horizontal = Spacing.l),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(Spacing.xs))
                Text("Added", style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        } else {
            SmallButton("Add", onToggle)
        }
    }
}

/** A step of how a service is done: a photo or icon, a short title and a line under it. */
@Composable
fun ProcessStep(title: String, body: String, modifier: Modifier = Modifier, icon: ImageVector? = null, art: ArtKind? = null) {
    Row(modifier.fillMaxWidth().padding(vertical = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(Radius.l)).well(RoundedCornerShape(Radius.l)), contentAlignment = Alignment.Center) {
            when {
                art != null -> Art(art, Modifier.fillMaxSize())
                icon != null -> Icon(icon, null, tint = Palette.Leaf, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.width(Spacing.l))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        }
    }
}

/** A line of what a service covers: a leaf tick when [included], a red cross when not. */
@Composable
fun CheckLine(text: String, included: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Icon(
            if (included) AppIcons.Check else AppIcons.Close,
            contentDescription = if (included) "Included" else "Not included",
            tint = if (included) Palette.Leaf else Palette.Danger,
            modifier = Modifier.padding(top = 2.dp).size(18.dp),
        )
        Spacer(Modifier.width(Spacing.m))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.Ink)
    }
}

/** A point of a short list, e.g. a line of a cancellation policy. */
@Composable
fun BulletLine(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 8.dp).size(5.dp).clip(CircleShape).background(Palette.Muted))
        Spacer(Modifier.width(Spacing.m))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.Ink)
    }
}

/**
 * A short list of [items] as bullet lines that shows the first [shown] and folds the rest behind a small action:
 * "View more (+2)", which opens the list in place and becomes [lessLabel]. Two or fewer items show as they are.
 */
@Composable
fun CollapsibleList(
    items: List<String>,
    moreLabel: (hidden: Int) -> String,
    lessLabel: String,
    modifier: Modifier = Modifier,
    shown: Int = 2,
) {
    var open by rememberSaveable(items) { mutableStateOf(false) }
    val hidden = (items.size - shown).coerceAtLeast(0)
    Column(modifier.fillMaxWidth()) {
        items.take(shown).forEach { BulletLine(it) }
        AnimatedVisibility(open && hidden > 0) {
            Column { items.drop(shown).forEach { BulletLine(it) } }
        }
        if (hidden > 0) {
            TextAction(if (open) lessLabel else moreLabel(hidden), onClick = { open = !open }, Modifier.offset(x = -Spacing.m))
        }
    }
}

/** A question that opens to its answer when tapped. The chevron turns as it opens. */
@Composable
fun FaqItem(question: String, answer: String, modifier: Modifier = Modifier) {
    var open by rememberSaveable(question) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "faq")
    Column(
        modifier
            .fillMaxWidth()
            .flat(RoundedCornerShape(Radius.l))
            .pressable(onClick = { open = !open }, role = Role.Button)
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
            .padding(Spacing.l),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(question, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(AppIcons.Expand, null, tint = Palette.Muted, modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(open) {
            Text(answer, Modifier.padding(top = Spacing.s), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        }
    }
}

/**
 * The quiet end of a long page: the brand name set large and greyed out, left-aligned, so the end of the list
 * reads as an ending rather than a gap. It wraps onto two lines on a phone. Not a heading and not tappable.
 */
@Composable
fun SignOffWordmark(wordmark: String, modifier: Modifier = Modifier) {
    Text(
        wordmark,
        modifier.fillMaxWidth().padding(top = Spacing.xxl, bottom = Spacing.xl),
        style = MaterialTheme.typography.displayLarge.copy(fontSize = 52.sp, lineHeight = 54.sp, letterSpacing = (-1.5).sp),
        color = MaterialTheme.colorScheme.outline,
    )
}

/**
 * A start time to pick: "10:00 am", with the extra charge for that time under it in amber ("+₹20"). A time
 * that can't be had is greyed out and can't be tapped. Selected is mint with a leaf edge.
 */
@Composable
fun SlotChip(time: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, extra: String? = null, enabled: Boolean = true) {
    Column(
        modifier
            .widthIn(min = SLOT_MIN_WIDTH)
            .alpha(if (enabled) 1f else 0.4f)
            .pressable(onClick = onClick, enabled = enabled, role = Role.RadioButton)
            .semantics { this.selected = selected }
            .flat(RoundedCornerShape(Radius.s), selected)
            .padding(horizontal = Spacing.xs, vertical = Spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // One line always: "10:00 AM" broken over two lines reads as two times.
        Text(time, style = MaterialTheme.typography.labelLarge.merge(Numeric), color = if (selected) Palette.LeafDeep else Palette.Ink, maxLines = 1, softWrap = false)
        if (extra != null) Text(extra, style = MaterialTheme.typography.labelSmall.merge(Numeric), color = Palette.Amber)
    }
}

/**
 * Start times in even columns: four across on a phone, fewer when a chip would get too narrow to read. Each
 * cell gets [cell]'s modifier for its width; pass it to the [SlotChip].
 */
@Composable
fun <T> SlotGrid(slots: List<T>, modifier: Modifier = Modifier, cell: @Composable (slot: T, modifier: Modifier) -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = Spacing.s
        val columns = ((maxWidth + gap) / (SLOT_MIN_WIDTH + gap)).toInt().coerceIn(1, 4)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            slots.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { cell(it, Modifier.weight(1f)) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Wide enough for "10:00 AM" on one line with the chip's padding; a narrower row gets fewer columns. */
private val SLOT_MIN_WIDTH = 88.dp

/**
 * An amount to tip. [tag] (the caller's words, such as "Popular") hangs in a small pill under the chip.
 * Selected is mint with a leaf edge.
 */
@Composable
fun TipChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, tag: String? = null, enabled: Boolean = true) {
    Box(modifier.padding(bottom = if (tag != null) 8.dp else 0.dp), contentAlignment = Alignment.BottomCenter) {
        Text(
            label,
            Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.45f)
                .pressable(onClick = onClick, enabled = enabled, role = Role.RadioButton)
                .semantics { this.selected = selected }
                .flat(RoundedCornerShape(Radius.s), selected)
                .padding(vertical = Spacing.m),
            style = MaterialTheme.typography.labelLarge.merge(Numeric),
            color = if (selected) Palette.LeafDeep else Palette.Ink,
            textAlign = TextAlign.Center,
        )
        if (tag != null) {
            Text(
                tag,
                Modifier
                    .offset(y = 8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Palette.Leaf)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
            )
        }
    }
}

/**
 * A row in the cart that says something and offers one thing to do about it: an icon in a grey well, a title,
 * a line under it, and either [actionLabel] (a [SmallButton], e.g. "Update") or a chevron when the whole row
 * opens something ([onClick]).
 */
@Composable
fun ActionRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    emphasis: Color? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .pressable(onClick = onClick, role = Role.Button)
            .padding(vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(40.dp).well(RoundedCornerShape(Radius.m)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Palette.Ink, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(Spacing.m))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = emphasis ?: Palette.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        when {
            actionLabel != null && onAction != null -> {
                Spacer(Modifier.width(Spacing.s))
                SmallButton(actionLabel, onAction)
            }
            onClick != null -> Icon(AppIcons.Chevron, null, tint = Palette.Muted)
        }
    }
}

/**
 * One step of a numbered process, joined to the next by a dotted line: "1  Add money", "2  Book"… Stack them;
 * the last has [last] true so no line hangs below it.
 */
@Composable
fun TimelineStep(number: Int, title: String, body: String? = null, last: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(Modifier.width(28.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(Color.White).border(1.dp, Palette.Line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(number.toString(), style = MaterialTheme.typography.labelMedium.merge(Numeric), color = Palette.Ink)
            }
            if (!last) {
                Canvas(Modifier.weight(1f).width(2.dp)) {
                    drawLine(
                        Palette.Muted.copy(alpha = 0.5f),
                        Offset(size.width / 2, 4f),
                        Offset(size.width / 2, size.height - 4f),
                        strokeWidth = size.width,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    )
                }
            }
        }
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f).padding(top = 3.dp, bottom = if (last) 0.dp else Spacing.l)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (body != null) Text(body, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
    }
}

/** A benefit as an icon over a two-word label, three in a row: "Earn rewards", "Quick checkout". */
@Composable
fun FeatureBadge(icon: ImageVector, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(Palette.Mint), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Palette.Leaf, modifier = Modifier.size(24.dp))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.Ink, textAlign = TextAlign.Center)
    }
}

/** An empty or finished state with a photo: the picture, a title, a line, and an optional button. */
@Composable
fun ArtState(
    art: ArtKind,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    // Scrolls rather than squeezing the button when a short screen leaves too little room.
    Column(
        modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = Spacing.xl, vertical = Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Art(art, Modifier.fillMaxWidth().widthIn(max = 280.dp).aspectRatio(16f / 10f).clip(RoundedCornerShape(Radius.l)))
        Spacer(Modifier.height(Spacing.s))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Spacing.s))
            AppButton(actionLabel, onAction, Modifier.widthIn(max = 260.dp))
        }
    }
}
