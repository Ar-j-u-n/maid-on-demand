package com.maidondemand.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maidondemand.design.motion.prefersReducedMotion
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

// The simulated card and UPI pages. Nothing here talks to a bank or a camera: the fields keep digits only, the card is
// drawn, and the "scan" is an animation over that drawing.

private val cardShape = RoundedCornerShape(Radius.l)

/** Card number digits shown in groups of four, with dots for the digits still to come. */
private fun cardNumberText(digits: String): String =
    (digits + "•".repeat((16 - digits.length).coerceAtLeast(0))).take(16).chunked(4).joinToString(" ")

/**
 * A payment card drawn from what's typed: [number] and [expiry] are digits ("4242…", "1229"), shown as printed, with
 * [nameHint] and [expiryHint] until they're filled. [tag] marks it in the top corner ("Test card"). Decorative: the
 * fields beside it are what a screen reader reads.
 */
@Composable
fun PaymentCardPreview(
    number: String,
    expiry: String,
    name: String,
    tag: String,
    modifier: Modifier = Modifier,
    nameHint: String = "",
    expiryHint: String = "MM/YY",
) {
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1.586f)
            .clip(cardShape)
            .background(Brush.linearGradient(listOf(Palette.LeafDeep, Palette.Leaf, Color(0xFF2FB36E))))
            .clearAndSetSemantics { }
            .padding(Spacing.l),
    ) {
        // The chip
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset(y = (-22).dp)
                .size(width = 40.dp, height = 30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Brush.linearGradient(listOf(Color(0xFFF6D58E), Palette.Marigold))),
        )
        Text(
            tag,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.18f))
                .padding(horizontal = Spacing.s, vertical = Spacing.xxs),
        )
        Text(
            cardNumberText(number),
            style = MaterialTheme.typography.titleMedium.merge(Numeric).copy(letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
            modifier = Modifier.align(Alignment.CenterStart).offset(y = 22.dp),
        )
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                name.ifBlank { nameHint }.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = if (name.isBlank()) 0.7f else 1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.m))
            Text(
                if (expiry.isEmpty()) expiryHint else expiry.take(2).padEnd(2, '•') + "/" + expiry.drop(2).padEnd(2, '•'),
                style = MaterialTheme.typography.labelLarge.merge(Numeric),
                color = Color.White.copy(alpha = if (expiry.isEmpty()) 0.7f else 1f),
            )
        }
    }
}

/** The card number field: digits only ([value]), shown in groups of four, no suggestions or autocorrect. */
@Composable
fun CardNumberField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null, help: String? = null, enabled: Boolean = true) =
    AppTextField(value, onValueChange, label, modifier, kind = FieldKind.CardNumber, error = error, help = help, enabled = enabled)

/** Expiry: digits only ("1229"), shown as 12/29. */
@Composable
fun CardExpiryField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null, enabled: Boolean = true) =
    AppTextField(value, onValueChange, label, modifier, kind = FieldKind.CardExpiry, error = error, enabled = enabled)

/** The 3-digit security code, shown as dots. */
@Composable
fun CardCodeField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null, enabled: Boolean = true) =
    AppTextField(value, onValueChange, label, modifier, kind = FieldKind.CardCode, error = error, enabled = enabled)

/** The name as printed on the card: capitals, no suggestions. */
@Composable
fun CardNameField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null, enabled: Boolean = true, onDone: (() -> Unit)? = null) =
    AppTextField(value, onValueChange, label, modifier, kind = FieldKind.CardName, error = error, enabled = enabled, imeAction = ImeAction.Done, onDone = onDone)

/** A UPI id (name@bank): the email keyboard, no capitals, suggestions or autocorrect. */
@Composable
fun UpiIdField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, placeholder: String? = null, error: String? = null, help: String? = null, enabled: Boolean = true, onDone: (() -> Unit)? = null) =
    AppTextField(value, onValueChange, label, modifier, kind = FieldKind.PaymentId, placeholder = placeholder, error = error, help = help, enabled = enabled, imeAction = ImeAction.Done, onDone = onDone)

/**
 * One published test card: its [number] as printed, what it does ([caption], "Payment goes through"), and a button
 * to fill the form with it.
 */
@Composable
fun TestCardRow(number: String, caption: String, actionLabel: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().flat(RoundedCornerShape(Radius.m)).padding(horizontal = Spacing.m, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(number, style = MaterialTheme.typography.titleSmall.merge(Numeric), color = Palette.Ink)
            Text(caption, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
        Spacer(Modifier.width(Spacing.s))
        SmallButton(actionLabel, onClick = onClick)
    }
}

/**
 * The simulated card scan: a dark viewfinder with corner marks around [card], and while [scanning], a line sweeping
 * down over it. With reduced motion the line stays still in the middle. No camera is used.
 */
@Composable
fun ScanViewfinder(scanning: Boolean, modifier: Modifier = Modifier, description: String? = null, card: @Composable () -> Unit) {
    val still = prefersReducedMotion()
    val sweep = if (scanning && !still) {
        val transition = rememberInfiniteTransition(label = "scan")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Reverse),
            label = "scanLine",
        )
        value
    } else {
        0.5f
    }
    val glow by animateFloatAsState(if (scanning) 1f else 0f, label = "scanGlow")
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.xl))
            .background(Palette.Ink)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(Spacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxWidth().drawWithContent {
                drawContent()
                val corner = 22.dp.toPx()
                val stroke = 3.dp.toPx()
                val inset = -8.dp.toPx()
                val w = size.width
                val h = size.height
                val c = Color.White
                // Corner marks just outside the card
                listOf(
                    Offset(inset, inset) to Offset(1f, 1f),
                    Offset(w - inset, inset) to Offset(-1f, 1f),
                    Offset(inset, h - inset) to Offset(1f, -1f),
                    Offset(w - inset, h - inset) to Offset(-1f, -1f),
                ).forEach { (o, d) ->
                    drawLine(c, o, o + Offset(corner * d.x, 0f), stroke, StrokeCap.Round)
                    drawLine(c, o, o + Offset(0f, corner * d.y), stroke, StrokeCap.Round)
                }
                if (glow > 0f) {
                    val y = h * sweep
                    drawRect(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Palette.Mint.copy(alpha = 0.55f * glow), Color.Transparent),
                            startY = y - 28.dp.toPx(),
                            endY = y + 28.dp.toPx(),
                        ),
                        topLeft = Offset(0f, y - 28.dp.toPx()),
                        size = Size(w, 56.dp.toPx()),
                    )
                    drawLine(Color.White.copy(alpha = glow), Offset(0f, y), Offset(w, y), 2.dp.toPx())
                }
            },
        ) { card() }
    }
}

/**
 * Time left as a ring that empties: [fraction] (1 full, 0 empty) of the ring, [text] in the middle ("4:52") and
 * [caption] under it. Read as one line by screen readers.
 */
@Composable
fun CountdownRing(fraction: Float, text: String, modifier: Modifier = Modifier, caption: String? = null, size: Dp = 168.dp) {
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), label = "countdown")
    Box(
        modifier.size(size).clearAndSetSemantics { contentDescription = listOfNotNull(caption, text).joinToString(", ") },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 10.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(Palette.Line, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(Palette.Leaf, -90f, 360f * shown, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(text, style = MaterialTheme.typography.headlineMedium.merge(Numeric).copy(fontWeight = FontWeight.Bold), color = Palette.Ink)
            if (caption != null) Text(caption, style = MaterialTheme.typography.labelMedium, color = Palette.Muted)
        }
    }
}
