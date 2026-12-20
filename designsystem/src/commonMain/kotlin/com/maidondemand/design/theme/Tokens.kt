package com.maidondemand.design.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Brand colours. Leaf is the brand and the "go" colour: the home header, the one main button, what is chosen.
 * Pages are a neutral light grey and content sits on white; Mint tints what is selected; Marigold is for
 * ratings, Amber for extra charges, Offer blue for promotions. Ink is the text and the selected tab's
 * capsule. Glass colours are only for the sign-in screen, where panels float over a photo.
 */
object Palette {
    val Leaf = Color(0xFF0D8F4F)
    val LeafDeep = Color(0xFF086B3A)
    /** Kept for older callers; the app no longer uses dark green surfaces. */
    val LeafNight = Color(0xFF086B3A)
    val Mint = Color(0xFFE7F5EC)
    val Marigold = Color(0xFFF5A623)
    val MarigoldSoft = Color(0xFFFFF3DC)
    val Amber = Color(0xFFC2410C)
    val Offer = Color(0xFF1D4ED8)
    val OfferSoft = Color(0xFFEDF2FE)
    val Ink = Color(0xFF1C1F23)
    val Muted = Color(0xFF6B7078)
    val Line = Color(0xFFE8EAED)
    /** The page: white, like every page of the app. */
    val Canvas = Color(0xFFFFFFFF)
    /** The grey well behind a photo or a quiet control. */
    val Well = Color(0xFFF0F1F3)
    val Danger = Color(0xFFC62828)
    val DangerSoft = Color(0xFFFDECEA)
    val Info = Color(0xFF1F5E8C)
    val InfoSoft = Color(0xFFE6F0F8)

    /** Light glass over a light backdrop: bars, sheets, cards. */
    val GlassLight = Color.White.copy(alpha = 0.58f)

    /** Dark glass over video or photos (the login screen). */
    val GlassDark = Color(0xFF0A1F17).copy(alpha = 0.42f)

    /** Hairline that catches the light on a glass edge. */
    val GlassEdge = Color.White.copy(alpha = 0.7f)
}

/** Spacing scale. Screens use these and nothing in between. */
object Spacing {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val s: Dp = 8.dp
    val m: Dp = 12.dp
    val l: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp

    /** Horizontal margin of every screen. */
    val screen: Dp = 16.dp
}

/** Corner radii: [s] chips and fields, [m] buttons and small cards, [l] cards, [xl] sheets. */
object Radius {
    val s: Dp = 10.dp
    val m: Dp = 12.dp
    val l: Dp = 16.dp
    val xl: Dp = 24.dp
}

/** Shadow depths. Content sits flat; only bars over content cast a shadow. */
object Elevation {
    val content: Dp = 0.dp
    val raised: Dp = 6.dp
    val floating: Dp = 18.dp
}

/** Motion: springs for things a finger moves, tweens for things the app moves. */
object Motion {
    const val quick = 140
    const val standard = 240
    const val slow = 420

    /** Scale of a card or button while a finger is on it. */
    const val pressedScale = 0.965f

    fun <T> press() = spring<T>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
    fun <T> settle() = spring<T>(dampingRatio = 0.82f, stiffness = Spring.StiffnessLow)
    fun <T> fade() = tween<T>(durationMillis = standard, easing = FastOutSlowInEasing)
}

/** Tabular figures, so prices and times line up in columns and don't jiggle as they change. */
val Numeric = TextStyle(fontFeatureSettings = "tnum")
