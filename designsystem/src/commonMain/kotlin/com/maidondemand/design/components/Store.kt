package com.maidondemand.design.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maidondemand.design.motion.LightStatusBarIcons
import com.maidondemand.design.theme.Elevation
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

// The shop: the home page's green top, the task grid with its add buttons, the cart bar that floats over
// every page, and the parts of a service page and the cart. Every word and picture is passed in; the
// server decides them.

/**
 * The green top of the home page. The address on the left (tap to change it), round buttons on the right
 * ([actions]), a [headline] beside a drawn helper ([HelperIllustration]), and the two ways to book under it
 * ([offers]).
 */
@Composable
fun HomeHero(
    title: String,
    subtitle: String?,
    onAddressClick: () -> Unit,
    addressClickLabel: String,
    headline: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    offers: @Composable RowScope.() -> Unit = {},
) {
    LightStatusBarIcons()
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Palette.Leaf, Palette.LeafDeep)))
            .statusBarsPadding()
            .padding(bottom = Spacing.l),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = Spacing.screen, end = Spacing.m, top = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.s))
                    .pressable(onClick = onAddressClick, role = Role.Button, onClickLabel = addressClickLabel)
                    .padding(vertical = Spacing.xs),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(AppIcons.Expand, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(Spacing.s))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.Top, content = actions)
        }
        Box(Modifier.fillMaxWidth().height(176.dp)) {
            HelperIllustration(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = Spacing.xl)
                    .height(160.dp),
            )
            val place = Modifier
                .align(Alignment.CenterStart)
                .padding(start = Spacing.screen, top = Spacing.l)
                .fillMaxWidth(0.55f)
            if (headline.isBlank()) {
                // Still loading: two light bars where the headline will be.
                Column(place, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Skeleton(Modifier.fillMaxWidth().height(24.dp), color = Color.White.copy(alpha = 0.22f))
                    Skeleton(Modifier.fillMaxWidth(0.7f).height(24.dp), color = Color.White.copy(alpha = 0.22f))
                }
            } else {
                Text(
                    headline,
                    place,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold, lineHeight = 30.sp),
                    color = Color.White,
                )
            }
        }
        Row(
            // Both cards as tall as the taller one.
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = Spacing.screen).padding(top = Spacing.m),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            content = offers,
        )
    }
}

/**
 * A round white button for the green top: wallet, gift, profile. [badge] is a short value under it
 * ("₹100"); null shows the icon alone.
 */
@Composable
fun HeaderButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, badge: String? = null) {
    Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.height(if (badge != null) 56.dp else 44.dp)) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White)
                .pressable(onClick = onClick, role = Role.Button, onClickLabel = contentDescription)
                .semantics { this.contentDescription = listOfNotNull(contentDescription, badge).joinToString(", ") },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = Palette.Ink, modifier = Modifier.size(22.dp)) }
        if (badge != null) {
            Text(
                badge,
                Modifier
                    .align(Alignment.BottomCenter)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Palette.MarigoldSoft)
                    .border(1.dp, Palette.Marigold, RoundedCornerShape(percent = 50))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall.merge(Numeric).copy(fontSize = 10.sp),
                color = Palette.Ink,
                maxLines = 1,
            )
        }
    }
}

/**
 * One way to book, as a white card on the green top: "Get Instant Service" or "Schedule for later".
 * [caption] is the small line at the bottom ("Back at 7 am"); [action] a mint pill ("Pick a slot").
 * A card that isn't [enabled] is dimmed but still tappable, so it can explain why.
 */
@Composable
fun OfferCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    caption: String? = null,
    action: String? = null,
    enabled: Boolean = true,
) {
    // Grows with the words instead of cutting them: title on top, the caption or action and the icon underneath.
    Column(
        modifier
            .heightIn(min = 112.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(Radius.l))
            .background(Color.White)
            .pressable(onClick = onClick, role = Role.Button)
            .padding(Spacing.m),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) Palette.Ink else Palette.Muted,
            maxLines = 2,
        )
        Row(Modifier.fillMaxWidth().padding(top = Spacing.s), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) {
                if (action != null) {
                    // Wraps to a second line with large text rather than hiding what the button does.
                    val shape = RoundedCornerShape(16.dp)
                    Text(
                        action,
                        Modifier
                            .clip(shape)
                            .background(Palette.Mint)
                            .border(1.dp, Palette.Leaf.copy(alpha = 0.4f), shape)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.LeafDeep,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (caption != null) {
                    Text(caption, style = MaterialTheme.typography.labelMedium, color = Palette.Muted)
                }
            }
            Icon(
                icon,
                null,
                tint = if (enabled) Palette.Leaf else Palette.Muted.copy(alpha = 0.5f),
                modifier = Modifier.padding(start = Spacing.xs).size(34.dp),
            )
        }
    }
}

/** A big section heading with a quiet line under it: "All house help services". */
@Composable
fun SectionHeading(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Ink)
        if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
    }
}

/**
 * A task in the home grid. Tap the card to open its page; the button on the photo adds it to the cart.
 * Once added ([minutes] set), the button becomes "− 30 +" with [minutesCaption] under it.
 */
@Composable
fun TaskTile(
    title: String,
    image: String?,
    price: String,
    onOpen: () -> Unit,
    onAdd: () -> Unit,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    addLabel: String,
    modifier: Modifier = Modifier,
    wasPrice: String? = null,
    rating: String? = null,
    badge: String? = null,
    minutes: String? = null,
    minutesCaption: String? = null,
    canPlus: Boolean = true,
    stepLabels: StepLabels,
) {
    Column(
        modifier
            .pressable(onClick = onOpen, role = Role.Button)
            .flat(RoundedCornerShape(Radius.l)),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            RemoteImage(image, Modifier.matchParentSize())
            if (rating != null) RatingTag(rating, Modifier.align(Alignment.TopEnd).padding(Spacing.xs))
            if (badge != null) {
                Text(
                    badge,
                    Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(bottomEnd = Radius.s))
                        .background(Palette.Danger)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(Spacing.xs)) {
                AddControl(minutes, onAdd, onMinus, onPlus, addLabel, canPlus, stepLabels)
            }
        }
        Column(Modifier.padding(horizontal = Spacing.s, vertical = Spacing.s), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (minutes != null && minutesCaption != null) {
                Text(minutesCaption, style = MaterialTheme.typography.labelSmall, color = Palette.Muted, modifier = Modifier.align(Alignment.End))
            }
            Text(
                title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            PriceTag(price, wasPrice)
        }
    }
}

/** "+" until added, then "− 30 +". */
@Composable
private fun AddControl(
    minutes: String?,
    onAdd: () -> Unit,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    addLabel: String,
    canPlus: Boolean,
    stepLabels: StepLabels,
) {
    AnimatedContent(minutes == null, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "add") { empty ->
        if (empty) {
            Box(
                Modifier
                    .size(40.dp)
                    .shadow(Elevation.raised, RoundedCornerShape(Radius.s))
                    .clip(RoundedCornerShape(Radius.s))
                    .background(Color.White)
                    .pressable(onClick = onAdd, role = Role.Button, onClickLabel = addLabel)
                    .semantics { contentDescription = addLabel },
                contentAlignment = Alignment.Center,
            ) { Icon(AppIcons.Add, null, tint = Palette.Leaf) }
        } else {
            Row(
                Modifier
                    .height(36.dp)
                    .shadow(Elevation.raised, RoundedCornerShape(Radius.s))
                    .clip(RoundedCornerShape(Radius.s))
                    .background(Color.White),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StepIcon(AppIcons.Remove, stepLabels.less, onMinus, true)
                Text(minutes.orEmpty(), style = MaterialTheme.typography.labelLarge.merge(Numeric), color = Palette.Ink)
                StepIcon(AppIcons.Add, stepLabels.more, onPlus, canPlus)
            }
        }
    }
}

@Composable
private fun StepIcon(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean) {
    Box(
        Modifier
            .minimumInteractiveComponentSize() // a 48 dp target around the small drawn button
            .size(32.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .pressable(onClick = onClick, enabled = enabled, role = Role.Button)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Palette.Leaf, modifier = Modifier.size(18.dp)) }
}

/** What the − and + of a length stepper are called, for screen readers: "Less time for Utensils". */
data class StepLabels(val less: String, val more: String)

/** "★ 4.9 (74.4k)" on a white tag, for the corner of a photo. */
@Composable
fun RatingTag(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(Radius.s))
            .background(Color.White)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Star, null, tint = Palette.Marigold, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(2.dp))
        Text(text, style = MaterialTheme.typography.labelSmall.merge(Numeric), color = Palette.Ink, maxLines = 1)
    }
}

/**
 * The cart, floating over the bottom of a page: a thumbnail, "2 services" and what they are, and the
 * green button to the cart.
 */
@Composable
fun CartBar(
    title: String,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    image: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .shadow(Elevation.floating, RoundedCornerShape(Radius.l), ambientColor = Color.Black.copy(alpha = 0.2f))
            .clip(RoundedCornerShape(Radius.l))
            .background(Color.White)
            .pressable(onClick = onAction, role = Role.Button)
            .padding(Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (image != null) {
            RemoteImage(image, Modifier.size(48.dp).clip(RoundedCornerShape(Radius.s)))
            Spacer(Modifier.width(Spacing.m))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Ink, maxLines = 1)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(Spacing.s))
        Text(
            action,
            Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(Palette.Leaf)
                .padding(horizontal = Spacing.l, vertical = Spacing.m),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
        )
    }
}

/**
 * A length to choose on a service page: "30 mins", the price, and an Add button that reads [action]
 * ("Add" or "Added"). The chosen one is mint with a leaf edge and a filled button.
 */
@Composable
fun DurationCard(
    label: String,
    price: String,
    action: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    wasPrice: String? = null,
) {
    Column(
        modifier
            .pressable(onClick = onClick, role = Role.RadioButton)
            .flat(RoundedCornerShape(Radius.l), selected)
            .padding(Spacing.m),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium.merge(Numeric), color = Palette.Ink)
        PriceTag(price, wasPrice)
        Text(
            action,
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.m))
                .background(if (selected) Palette.Leaf else Palette.Mint)
                .border(1.dp, Palette.Leaf.copy(alpha = if (selected) 1f else 0.35f), RoundedCornerShape(Radius.m))
                .padding(vertical = Spacing.s),
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else Palette.LeafDeep,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A task that goes well with this one ("Frequently added together"): photo, name, price, and an add
 * button that turns into a tick once it's in the cart.
 */
@Composable
fun PairCard(
    title: String,
    image: String?,
    price: String,
    added: Boolean,
    onAdd: () -> Unit,
    onOpen: () -> Unit,
    addLabel: String,
    modifier: Modifier = Modifier,
    wasPrice: String? = null,
    width: Dp = 136.dp,
) {
    Column(modifier.width(width).pressable(onClick = onOpen, role = Role.Button).flat(RoundedCornerShape(Radius.l))) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.1f)) {
            RemoteImage(image, Modifier.matchParentSize())
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(Spacing.xs)
                    .size(36.dp)
                    .shadow(Elevation.raised, RoundedCornerShape(Radius.s))
                    .clip(RoundedCornerShape(Radius.s))
                    .background(if (added) Palette.Leaf else Color.White)
                    .pressable(onClick = onAdd, role = Role.Button, onClickLabel = addLabel)
                    .semantics { contentDescription = addLabel },
                contentAlignment = Alignment.Center,
            ) { Icon(if (added) AppIcons.Check else AppIcons.Add, null, tint = if (added) Color.White else Palette.Leaf) }
        }
        Column(Modifier.padding(Spacing.s), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp), maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
            PriceTag(price, wasPrice)
        }
    }
}

/** One line of a bill. [strike] is a struck price before it; [info] a sentence shown under it. */
data class BillRow(val label: String, val value: String, val strike: String? = null, val info: String? = null)

/**
 * The bill: a headline ("To pay ₹54.62") with the saving in blue, then each line, then the total. Used in
 * the cart and in a booking's details.
 */
@Composable
fun BillCard(
    rows: List<BillRow>,
    totalLabel: String,
    totalValue: String,
    modifier: Modifier = Modifier,
    headline: String? = null,
    savings: String? = null,
) {
    Column(
        modifier.fillMaxWidth().flat(RoundedCornerShape(Radius.l)).padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        if (headline != null) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(headline, style = MaterialTheme.typography.titleMedium.merge(Numeric), color = Palette.Ink)
                if (savings != null) Text(savings, style = MaterialTheme.typography.bodyMedium, color = Palette.Offer)
            }
            Hairline()
        }
        rows.forEach { row ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.label, style = MaterialTheme.typography.bodyMedium, color = Palette.Ink, modifier = Modifier.weight(1f))
                    PriceTagReversed(row.value, row.strike)
                }
                if (row.info != null) Text(row.info, style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
            }
        }
        Hairline()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(totalLabel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(totalValue, style = MaterialTheme.typography.titleMedium.merge(Numeric))
        }
    }
}

/** "~~₹125~~ ₹47": the struck price first, for the right edge of a bill. */
@Composable
private fun PriceTagReversed(value: String, strike: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (strike != null) {
            Text(
                strike,
                style = MaterialTheme.typography.labelSmall.merge(Numeric)
                    .copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough),
                color = Palette.Muted,
            )
            Spacer(Modifier.width(Spacing.xs))
        }
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(Numeric), color = Palette.Ink)
    }
}

/**
 * A task in the cart: photo, name, price, and a "− 30 mins +" stepper that moves between the lengths the
 * server allows ([canMinus], [canPlus]). At the shortest length the minus takes the task out.
 */
@Composable
fun CartLine(
    title: String,
    image: String?,
    minutes: String,
    price: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
    wasPrice: String? = null,
    canPlus: Boolean = true,
    stepLabels: StepLabels,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RemoteImage(image, Modifier.size(52.dp).clip(RoundedCornerShape(Radius.s)))
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis) // 3: room for large text
            PriceTag(price, wasPrice)
        }
        Spacer(Modifier.width(Spacing.s))
        Row(
            Modifier.height(36.dp).flat(RoundedCornerShape(Radius.s), selected = true),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepIcon(AppIcons.Remove, stepLabels.less, onMinus, true)
            Text(minutes, style = MaterialTheme.typography.labelMedium.merge(Numeric), color = Palette.Ink)
            StepIcon(AppIcons.Add, stepLabels.more, onPlus, canPlus)
        }
    }
}

/**
 * A white card with an icon in a grey square, a title and a line under it, and an optional action on the
 * right: "About your service / 3 inclusions, 5 exclusions  >". [content] goes under it, inside the card.
 */
@Composable
fun InfoCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().flat(RoundedCornerShape(Radius.l))) {
        Row(
            Modifier.fillMaxWidth().pressable(onClick = onClick, role = Role.Button).padding(Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp).well(RoundedCornerShape(Radius.m)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Palette.Ink, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Palette.Ink)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            }
            when {
                trailing != null -> trailing()
                onClick != null -> Icon(AppIcons.Chevron, null, tint = Palette.Muted)
            }
        }
        if (content != null) {
            Column(Modifier.padding(start = Spacing.m, end = Spacing.m, bottom = Spacing.m), content = content)
        }
    }
}

/** The bottom of a page that books: one wide button, on white, above the system bar. */
@Composable
fun CheckoutBar(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .shadow(Elevation.raised)
            .background(Color.White)
            .padding(horizontal = Spacing.screen, vertical = Spacing.m)
            .heightIn(min = 56.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
        content = content,
    )
}

/**
 * The top of a service page: the server's photo from edge to edge, under the status bar, with a round
 * white back button on it.
 */
@Composable
fun RemotePhotoHero(image: String?, onBack: () -> Unit, backLabel: String, modifier: Modifier = Modifier, height: Dp = 280.dp) {
    LightStatusBarIcons()
    Box(modifier.fillMaxWidth().height(height)) {
        RemoteImage(image, Modifier.matchParentSize())
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.35f to Color.Transparent),
            ),
        )
        Box(
            Modifier
                .statusBarsPadding()
                .padding(Spacing.screen)
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White)
                .pressable(onClick = onBack, role = Role.Button, onClickLabel = backLabel),
            contentAlignment = Alignment.Center,
        ) { Icon(AppIcons.Back, backLabel, tint = Palette.Ink) }
    }
}
