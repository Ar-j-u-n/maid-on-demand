package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.maidondemand.design.glass.GlassTone
import com.maidondemand.design.glass.glass
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

/**
 * What a button does, which decides how loud it is. One Primary per screen. Destructive is outlined red, for a lone
 * button such as "Cancel visit"; DestructivePrimary is filled red, the confirm of a [ButtonPair] that can't be undone.
 */
enum class ButtonKind { Primary, Secondary, Destructive, DestructivePrimary, Quiet }

private val buttonShape = RoundedCornerShape(Radius.m)
private val pill = RoundedCornerShape(percent = 50)

/**
 * The button of both apps: a full-width rounded rectangle. Primary is solid leaf with white text; Secondary is white
 * with a leaf edge and leaf text; Destructive is white with red text; DestructivePrimary is solid red; Quiet is text
 * only. [busy] swaps in a spinner and blocks taps while work runs. [tone] Dark is for buttons over video (the sign-in
 * screen). It is at least 52 dp tall and grows to a second line rather than cutting a label off at large text sizes.
 */
@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    enabled: Boolean = true,
    busy: Boolean = false,
    icon: ImageVector? = null,
    tone: GlassTone = GlassTone.Light,
) {
    val active = enabled && !busy
    val dark = tone == GlassTone.Dark
    val filled = kind == ButtonKind.Primary || kind == ButtonKind.DestructivePrimary
    val content = when {
        filled -> if (active || busy) Color.White else Palette.Muted
        kind == ButtonKind.Destructive -> Palette.Danger
        dark -> Color.White
        else -> Palette.Leaf
    }
    val surface = when (kind) {
        ButtonKind.Primary -> Modifier.clip(buttonShape).background(if (active || busy) Palette.Leaf else Palette.Line)
        ButtonKind.DestructivePrimary -> Modifier.clip(buttonShape).background(if (active || busy) Palette.Danger else Palette.Line)
        ButtonKind.Secondary, ButtonKind.Destructive -> if (dark) {
            Modifier.glass(buttonShape, tone, interactive = true)
        } else {
            Modifier.clip(buttonShape).background(Color.White)
                .border(1.dp, if (kind == ButtonKind.Destructive) Palette.Danger.copy(alpha = 0.4f) else Palette.Leaf, buttonShape)
        }
        ButtonKind.Quiet -> Modifier.clip(buttonShape)
    }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (kind == ButtonKind.Quiet) 44.dp else 52.dp)
            .alpha(if (active || busy || filled) 1f else 0.45f)
            .pressable(onClick = onClick, enabled = active, role = Role.Button)
            .then(surface),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = content)
                Spacer(Modifier.width(Spacing.m))
            } else if (icon != null) {
                Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Spacing.s))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 2, textAlign = TextAlign.Center)
        }
    }
}

/**
 * Two buttons side by side, the only way two buttons appear together in both apps (sheets, notices, empty states,
 * the admin portal): [secondaryLabel] outlined on the left, [primaryLabel] filled on the right, equal widths and
 * equal heights. [destructive] fills the primary red, for something that can't be undone. [busy] shows the spinner
 * on the primary and blocks both.
 */
@Composable
fun ButtonPair(
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    primaryEnabled: Boolean = true,
    secondaryEnabled: Boolean = true,
    busy: Boolean = false,
    primaryIcon: ImageVector? = null,
) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
        AppButton(
            secondaryLabel,
            onClick = onSecondary,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            kind = ButtonKind.Secondary,
            enabled = secondaryEnabled && !busy,
        )
        AppButton(
            primaryLabel,
            onClick = onPrimary,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            kind = if (destructive) ButtonKind.DestructivePrimary else ButtonKind.Primary,
            enabled = primaryEnabled,
            busy = busy,
            icon = primaryIcon,
        )
    }
}

/**
 * A small button inside a row or card: "Add", "Update", "Change". Mint with a leaf edge, so it reads as an action
 * without competing with the screen's main button.
 */
@Composable
fun SmallButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    Row(
        modifier
            .height(36.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .pressable(onClick = onClick, enabled = enabled, role = Role.Button)
            .clip(RoundedCornerShape(Radius.s))
            .background(Palette.Mint)
            .border(1.dp, Palette.Leaf.copy(alpha = 0.55f), RoundedCornerShape(Radius.s))
            .padding(horizontal = Spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Palette.Leaf, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(Spacing.xs))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = Palette.Leaf, maxLines = 1)
    }
}

/**
 * A round button holding one icon: back, share, help. [onBrand] is for the green header (a soft white disc,
 * white icon); otherwise a white disc with a hairline. [tone] Dark is for video.
 */
@Composable
fun IconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tone: GlassTone = GlassTone.Light,
    onBrand: Boolean = false,
) {
    val surface = when {
        tone == GlassTone.Dark -> Modifier.glass(pill, tone, interactive = true)
        onBrand -> Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.18f))
        else -> Modifier.clip(CircleShape).background(Color.White).border(1.dp, Palette.Line, CircleShape)
    }
    Box(
        Modifier
            .size(40.dp)
            .pressable(onClick = onClick, role = Role.Button, onClickLabel = contentDescription)
            .then(surface),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = if (tone == GlassTone.Dark || onBrand) Color.White else Palette.Ink, modifier = Modifier.size(22.dp))
    }
}

/** A small text-only action, e.g. "Clear filters" beside a section title. */
@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .clip(pill)
            .pressable(onClick = onClick, role = Role.Button)
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
        style = MaterialTheme.typography.labelLarge,
        color = Palette.Leaf,
    )
}
