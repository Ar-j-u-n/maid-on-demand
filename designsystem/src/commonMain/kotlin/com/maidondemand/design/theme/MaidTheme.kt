package com.maidondemand.design.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.maidondemand.design.glass.GlassHost
import com.maidondemand.design.resources.Res
import com.maidondemand.design.resources.lexend_bold
import com.maidondemand.design.resources.lexend_medium
import com.maidondemand.design.resources.lexend_regular
import com.maidondemand.design.resources.lexend_semibold
import org.jetbrains.compose.resources.Font

private val colors = lightColorScheme(
    primary = Palette.Leaf,
    onPrimary = Color.White,
    primaryContainer = Palette.Mint,
    onPrimaryContainer = Palette.LeafDeep,
    secondary = Palette.Marigold,
    onSecondary = Palette.Ink,
    secondaryContainer = Palette.MarigoldSoft,
    onSecondaryContainer = Color(0xFF4A3400),
    tertiary = Palette.Info,
    tertiaryContainer = Palette.InfoSoft,
    onTertiaryContainer = Color(0xFF0E3550),
    background = Palette.Canvas,
    onBackground = Palette.Ink,
    surface = Color.White,
    onSurface = Palette.Ink,
    surfaceVariant = Palette.Well,
    onSurfaceVariant = Palette.Muted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF9FAFB),
    surfaceContainer = Palette.Canvas,
    surfaceContainerHigh = Palette.Well,
    surfaceContainerHighest = Color(0xFFE6E8EB),
    outline = Color(0xFFC9CDD2),
    outlineVariant = Palette.Line,
    error = Palette.Danger,
    errorContainer = Palette.DangerSoft,
    onErrorContainer = Color(0xFF5F1410),
)

/** Lexend (SIL Open Font License, see designsystem/LEXEND_OFL.txt): round, open and easy to read at small sizes. */
@Composable
private fun lexend(): FontFamily = FontFamily(
    Font(Res.font.lexend_regular, FontWeight.Normal),
    Font(Res.font.lexend_medium, FontWeight.Medium),
    Font(Res.font.lexend_semibold, FontWeight.SemiBold),
    Font(Res.font.lexend_bold, FontWeight.Bold),
)

private fun typography(family: FontFamily): Typography {
    fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
        fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp,
    )
    return Typography(
        displayLarge = style(44, 50, FontWeight.Bold, -1.0),
        displayMedium = style(38, 44, FontWeight.Bold, -0.8),
        displaySmall = style(32, 38, FontWeight.Bold, -0.5),
        headlineLarge = style(28, 34, FontWeight.SemiBold, -0.4),
        headlineMedium = style(24, 30, FontWeight.SemiBold, -0.3),
        headlineSmall = style(21, 28, FontWeight.SemiBold, -0.2),
        titleLarge = style(19, 26, FontWeight.SemiBold, -0.1),
        titleMedium = style(16, 22, FontWeight.Medium),
        titleSmall = style(14, 20, FontWeight.Medium),
        bodyLarge = style(16, 24, FontWeight.Normal),
        bodyMedium = style(14, 21, FontWeight.Normal),
        bodySmall = style(12, 17, FontWeight.Normal),
        labelLarge = style(15, 20, FontWeight.Medium),
        labelMedium = style(13, 18, FontWeight.Medium),
        labelSmall = style(11, 15, FontWeight.Medium, 0.1),
    )
}

private val shapes = Shapes(
    small = RoundedCornerShape(Radius.s),
    medium = RoundedCornerShape(Radius.m),
    large = RoundedCornerShape(Radius.l),
    extraLarge = RoundedCornerShape(Radius.xl),
)

/**
 * The theme of both apps. Also hosts the glass: everything under it can refract the screen content
 * that [com.maidondemand.design.components.AppScaffold] marks as the backdrop.
 */
@Composable
fun MaidTheme(content: @Composable () -> Unit) {
    val family = lexend()
    val typography = remember(family) { typography(family) }
    MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes) {
        GlassHost(content)
    }
}
