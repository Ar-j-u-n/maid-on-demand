package com.maidondemand.design.motion

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally

/**
 * How pages change, in both apps. Opening a page slides it in from the right over the old one, which drifts
 * a little left and dims. Going back is the same in reverse: the page slides out to the right. The back
 * button and the back gesture use the same slide, the gesture following the finger, never the system's
 * shrinking card. Switching between bottom tabs cross-fades, since tabs sit side by side, not on top of
 * each other.
 *
 * Each app's NavHost passes [betweenTabs]: true when both pages are bottom tabs.
 */
object PageMotion {
    private const val SLIDE_MS = 320
    private const val TAB_MS = 200
    private const val DIM = 0.7f

    private fun <T> slide() = tween<T>(SLIDE_MS, easing = FastOutSlowInEasing)

    /** A page opening. */
    fun enter(betweenTabs: Boolean): EnterTransition =
        if (betweenTabs) fadeIn(tween(TAB_MS)) else slideInHorizontally(slide()) { it }

    /** The page underneath as another opens over it. */
    fun exit(betweenTabs: Boolean): ExitTransition =
        if (betweenTabs) fadeOut(tween(TAB_MS)) else slideOutHorizontally(slide()) { -it / 4 } + fadeOut(slide(), targetAlpha = DIM)

    /** The page underneath coming back as the top one closes. */
    fun popEnter(betweenTabs: Boolean): EnterTransition =
        if (betweenTabs) fadeIn(tween(TAB_MS)) else slideInHorizontally(slide()) { -it / 4 } + fadeIn(slide(), initialAlpha = DIM)

    /** A page closing: back out to the right. */
    fun popExit(betweenTabs: Boolean): ExitTransition =
        if (betweenTabs) fadeOut(tween(TAB_MS)) else slideOutHorizontally(slide()) { it }
}
