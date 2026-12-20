package com.maidondemand.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.maidondemand.design.motion.LightStatusBarIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing

/**
 * How much of the bottom edge the tab bar covers (the bar and the system navigation bar).
 * [BottomNavLayout] sets it; [AppScaffold] keeps content and action bars clear of it.
 */
val LocalBottomNavInset = compositionLocalOf { 0.dp }

/**
 * Hosts screens above the tab bar. The bar slides away on screens that don't show it (a service page, the
 * cart), so a task gets the whole screen.
 */
@Composable
fun BottomNavLayout(
    showBar: Boolean,
    bar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Content scrolls under the floating pill but its last item can always rise clear of it.
    val inset = if (showBar) BottomNavDefaults.Height + BottomNavDefaults.Margin + Spacing.s + navBottom else 0.dp
    Box(modifier.fillMaxSize().background(Palette.Canvas)) {
        CompositionLocalProvider(LocalBottomNavInset provides inset, content = content)
        AnimatedVisibility(
            visible = showBar,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) { bar() }
    }
}

/**
 * Every screen's frame: the light grey page, a [topBar] ([AppTopBar] or [BrandHeader]) and an optional
 * [bottomBar] ([ActionBar]). [content] gets the padding that keeps it clear of both.
 */
@Composable
fun AppScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = { StatusBarScrim() },
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val navInset = LocalBottomNavInset.current
    Scaffold(
        modifier = modifier,
        containerColor = Palette.Canvas,
        contentWindowInsets = WindowInsets(0),
        topBar = topBar,
        bottomBar = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(if (navInset > 0.dp) Modifier.padding(bottom = navInset) else Modifier)
                    .imePadding(),
            ) { bottomBar() }
        },
        content = { padding ->
            val bottom = if (navInset > 0.dp) {
                PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = maxOf(padding.calculateBottomPadding(), navInset),
                )
            } else {
                PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = maxOf(padding.calculateBottomPadding(), WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
                )
            }
            content(bottom)
        },
    )
}

/** The default top of a screen with no top bar: the page colour behind the status bar. */
@Composable
fun StatusBarScrim(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().background(Palette.Canvas).statusBarsPadding().height(Spacing.xs))
}

/** Padding for scrolling content inside [AppScaffold]: clears the bars and adds the screen margin. */
@Composable
fun PaddingValues.screen(extraBottom: Dp = Spacing.xl): PaddingValues {
    val dir = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(dir) + Spacing.screen,
        end = calculateEndPadding(dir) + Spacing.screen,
        top = calculateTopPadding() + Spacing.l,
        bottom = calculateBottomPadding() + extraBottom,
    )
}

/**
 * Top bar of a task screen: white, a back arrow, the title (and a small [subtitle] over it, e.g. "Selected
 * location" over the address), and [actions] on the right. A hairline separates it from the page.
 */
@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().background(Color.White).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().height(60.dp).padding(horizontal = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).pressable(onClick = onBack, role = Role.Button, onClickLabel = "Back"),
                    contentAlignment = Alignment.Center,
                ) { Icon(AppIcons.Back, "Back", tint = Palette.Ink) }
            }
            Column(Modifier.weight(1f).padding(start = if (onBack == null) Spacing.s else Spacing.xs)) {
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Palette.Muted, maxLines = 1)
                }
                Text(
                    title,
                    style = if (subtitle != null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) { actions() }
            Spacer(Modifier.width(Spacing.s))
        }
        HorizontalDivider(color = Palette.Line)
    }
}

/**
 * The brand's green header, for the top of a main place (home, Money, the profile): white text on leaf,
 * running up under the status bar. [title] is large; [subtitle] sits under it; [leading] and [trailing]
 * hold round buttons or an avatar. [night] uses the darker green (the profile). [onTitleClick] makes the
 * titles a button, e.g. to change the address. [content] adds rows under the titles inside the green.
 * [atTop] false is for showing it mid-page (the catalogue): no status-bar padding or icon change.
 */
@Composable
fun BrandHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    night: Boolean = false,
    large: Boolean = false,
    onTitleClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    atTop: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    if (atTop) LightStatusBarIcons()
    Column(
        modifier
            .fillMaxWidth()
            .background(Palette.Leaf)
            .then(if (atTop) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = Spacing.screen)
            .padding(top = Spacing.m, bottom = Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(Spacing.m))
            }
            Column(
                Modifier.weight(1f).then(if (onTitleClick != null) Modifier.pressable(onClick = onTitleClick, role = Role.Button) else Modifier),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (onTitleClick != null) Icon(AppIcons.Expand, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(Spacing.m))
                trailing()
            }
        }
        content?.invoke(this)
    }
}

/**
 * A small white pill for the green [BrandHeader]: an icon and a short value, such as the Money balance.
 * Tapping it opens what it shows.
 */
@Composable
fun HeaderChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .heightIn(min = 36.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background(Color.White)
            .pressable(onClick = onClick, role = androidx.compose.ui.semantics.Role.Button)
            .padding(horizontal = Spacing.m, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = Palette.LeafDeep, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.labelLarge.merge(Numeric), color = Palette.Ink, maxLines = 1)
    }
}

/** A screen's opening words: a large title and an optional line under it. */
@Composable
fun HeroHeader(title: String, subtitle: String? = null, modifier: Modifier = Modifier, centered: Boolean = false) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        modifier.fillMaxWidth().padding(top = Spacing.s, bottom = Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = align)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = Spacing.s, bottom = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** A small grey heading inside a section, e.g. "Morning 7–12" above a row of chips. */
@Composable
fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Secondary text: explanations, fine print. [onDark] is for text on dark glass or video. */
@Composable
fun BodyText(text: String, modifier: Modifier = Modifier, muted: Boolean = true, small: Boolean = false, onDark: Boolean = false) {
    Text(
        text,
        modifier,
        style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        color = when {
            onDark -> Color.White.copy(alpha = if (muted) 0.72f else 1f)
            muted -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurface
        },
    )
}

/**
 * A row that leads somewhere: icon, title, optional detail, chevron. Stack them in a [SurfaceCard]
 * for settings and account pages.
 */
@Composable
fun NavRow(
    title: String,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    detail: String? = null,
    destructive: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressable(onClick = onClick, role = androidx.compose.ui.semantics.Role.Button)
            .padding(vertical = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            androidx.compose.material3.Icon(icon, null, tint = if (destructive) Palette.Danger else Palette.Leaf)
            Spacer(Modifier.width(Spacing.m))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (destructive) Palette.Danger else Palette.Ink)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!destructive) androidx.compose.material3.Icon(AppIcons.Chevron, null, tint = Palette.Muted)
    }
}

/** A row in a "label: value" summary. */
@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier, emphasise: Boolean = false, labelWidth: Dp = 110.dp) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.width(labelWidth), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            Modifier.weight(1f),
            style = if (emphasise) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
        )
    }
}

/** A line of a bill: label left, amount right in tabular figures. */
@Composable
fun PriceLine(label: String, value: String, strong: Boolean = false) {
    val style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = style, modifier = Modifier.weight(1f))
        Text(value, style = style.merge(Numeric))
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier.padding(vertical = Spacing.s), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
fun VerticalGap(height: Dp = Spacing.l) = Spacer(Modifier.height(height))
