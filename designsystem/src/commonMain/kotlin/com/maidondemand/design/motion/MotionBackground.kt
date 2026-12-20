package com.maidondemand.design.motion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.SubcomposeLayout
import com.maidondemand.design.components.Art
import com.maidondemand.design.components.ArtKind
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

private val Row1 = listOf(ArtKind.Mopping, ArtKind.Utensils, ArtKind.Laundry, ArtKind.Dusting, ArtKind.Meal)
private val Row2 = listOf(ArtKind.Kitchen, ArtKind.Chopping, ArtKind.Bathroom, ArtKind.Cleaning, ArtKind.Dishes)

/**
 * Two rows of task photos drifting slowly in opposite directions: the one moving thing on the sign-in
 * screen. Fades into the white page at its bottom edge. Only the draw phase reads the clock.
 */
@Composable
fun PhotoMosaic(modifier: Modifier = Modifier, tile: Dp = MOSAIC_TILE) {
    val time = rememberSeconds()
    val gap = MOSAIC_GAP
    val step = with(LocalDensity.current) { (tile + gap).toPx() }
    Box(modifier.fillMaxWidth().height(tile * 2 + gap * 3)) {
        Column(Modifier.fillMaxSize().padding(top = gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            listOf(Row1 to true, Row2 to false).forEach { (kinds, leftward) ->
                val loop = step * kinds.size
                Row(
                    // Three copies are wider than the screen: measure them all, then slide.
                    Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer {
                        // 9 px a second; one row runs left, the other right, and each wraps seamlessly.
                        val shift = (time.value * 9f) % loop
                        translationX = if (leftward) -shift else shift - loop
                    },
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    (kinds + kinds + kinds).forEach { kind ->
                        Art(kind, Modifier.size(tile).clip(RoundedCornerShape(Radius.l)))
                    }
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().height(56.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0f), Color.White))),
        )
    }
}

private val MOSAIC_TILE = 132.dp
private val MOSAIC_TILE_MAX = 200.dp
private val MOSAIC_GAP = 10.dp

/**
 * Seconds since first frame, as state read only while drawing. It stays at 0 when the person asked for less motion,
 * and wherever endless animations are switched off (UI tests, the platform's own setting): the frames are asked for
 * as an infinite animation's.
 */
@Composable
private fun rememberSeconds(): State<Float> {
    val still = prefersReducedMotion()
    return produceState(0f, still) {
        if (still) return@produceState
        val start = withInfiniteAnimationFrameNanos { it }
        while (true) {
            withInfiniteAnimationFrameNanos { now -> value = (now - start) / 1_000_000_000f }
        }
    }
}

/**
 * The sign-in screen of every client: a white page with the drifting task photos at the top, the [brand] in
 * green with a one-line [title] under it, then the sign-in [form]. [subtitle] is a short line under the
 * title. [videoUri] is no longer used (kept so callers needn't change at once).
 */
@Composable
fun MotionLogin(
    videoUri: String?,
    brand: String,
    title: String,
    subtitle: String,
    form: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.White)) {
        // Scrolls when the keyboard leaves too little room (small phones), and keeps the form in view.
        val scroll = rememberScrollState()
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
        LaunchedEffect(keyboard) { if (keyboard > 0) scroll.animateScrollTo(scroll.maxValue) }
        // On a wide screen (the admin portal in a browser) the column keeps a phone's width, centred.
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            val screen = constraints.maxHeight
            // The form sits at the bottom; the photos take the height left above it, growing on tall phones
            // (up to a limit) so no empty band opens between them and the brand.
            SubcomposeLayout(Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(scroll)) { outer ->
                val loose = outer.copy(minHeight = 0, maxHeight = Constraints.Infinity)
                val words = subcompose("form") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen + Spacing.xs, vertical = Spacing.l),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            brand,
                            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                            color = Palette.Leaf,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(Spacing.xs))
                        Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Ink, textAlign = TextAlign.Center)
                        if (subtitle.isNotBlank()) {
                            Spacer(Modifier.height(Spacing.xs))
                            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, textAlign = TextAlign.Center)
                        }
                        Spacer(Modifier.height(Spacing.xl))
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.m), content = form)
                    }
                }.single().measure(loose)
                val spare = (screen - words.height - MOSAIC_GAP.roundToPx() * 3).coerceAtLeast(0)
                val tile = (spare / 2).toDp().coerceIn(MOSAIC_TILE, MOSAIC_TILE_MAX)
                val photos = subcompose("photos") { PhotoMosaic(tile = tile) }.single().measure(loose)
                val height = maxOf(screen, photos.height + words.height)
                layout(outer.maxWidth, height) {
                    photos.place(0, 0)
                    words.place(0, height - words.height)
                }
            }
        }
    }
}
