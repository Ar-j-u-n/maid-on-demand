package com.maidondemand.design.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * Which glass to use. Glass is only for panels that float over video or photos (the sign-in screen);
 * everything else in the apps is flat white on grey.
 */
enum class GlassTone { Light, Dark }

/**
 * The shared backdrop state. [com.maidondemand.design.theme.MaidTheme] provides one; screens mark what
 * glass may refract with [glassBackdrop] and glass surfaces read it through [glass].
 */
internal val LocalGlassState = staticCompositionLocalOf<HazeState?> { null }

@Composable
internal fun GlassHost(content: @Composable () -> Unit) {
    val state = rememberHazeState()
    CompositionLocalProvider(LocalGlassState provides state, content = content)
}

/** Marks this layout's drawing as the backdrop every glass surface on screen refracts. */
@Composable
fun Modifier.glassBackdrop(): Modifier {
    val state = LocalGlassState.current ?: return this
    return hazeSource(state)
}

/**
 * Turns this layout into a pane of glass: the backdrop behind it is blurred, refracted at the edges
 * and lit along the rim (iOS, Android 13+). Older Android gets a frosted translucent fill instead,
 * chosen automatically. Content drawn inside sits on top of the glass. Inside page content, where
 * there is nothing separate to refract, it draws as a faint filled well instead.
 *
 * @param interactive the glass swells slightly and catches the light where a finger presses it
 */
@Composable
fun Modifier.glass(
    shape: RoundedCornerShape,
    tone: GlassTone = GlassTone.Light,
    interactive: Boolean = false,
): Modifier {
    val state = LocalGlassState.current
    val fill = if (tone == GlassTone.Light) Palette.GlassLight else Palette.GlassDark
    if (state == null) {
        // No live backdrop (inside page content or a sheet). Light glass becomes a faint grey well,
        // like iOS's filled controls, so a white thumb or a pill still stands out on a white card.
        return if (tone == GlassTone.Light) {
            clip(shape).background(Palette.Ink.copy(alpha = 0.06f)).border(0.75.dp, Color.White.copy(alpha = 0.8f), shape)
        } else {
            clip(shape).background(fill).border(0.75.dp, Palette.GlassEdge.copy(alpha = 0.5f), shape)
        }
    }
    val style = remember(shape, tone, interactive) {
        GlassStyle {
            shape(shape)
            tint(if (tone == GlassTone.Light) Color.White.copy(alpha = 0.42f) else Color(0xFF06140F).copy(alpha = 0.38f))
            fallbackColor(fill)
            if (interactive) pressed { scale(1.04f) }
        }
    }
    val input = remember(state) { HazeInput.Sources(state) }
    return hazeGlass(input = input, style = style)
}
