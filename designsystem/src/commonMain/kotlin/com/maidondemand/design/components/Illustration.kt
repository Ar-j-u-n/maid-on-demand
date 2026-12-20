package com.maidondemand.design.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.maidondemand.design.theme.Palette

// The one drawing in the apps. Everywhere else the pictures are photos (see Art.kt); the home page's green
// top has this cheerful helper instead, because a drawing reads at a glance where a small photo does not.
// It is our own drawing in our own colours, made from plain shapes so it stays sharp at any size.

/** The drawing's own colours, kept here so the figure looks the same wherever it is used. */
private object Helper {
    val Skin = Color(0xFFC98A5B)
    val Hair = Color(0xFF2B1D16)
    val Shirt = Palette.Marigold
    val Apron = Color.White
    val Trousers = Color(0xFF2F3B5C)
    val Shoes = Palette.Ink
    val Cheek = Color(0xFFE5735F)
    val Bottle = Color(0xFF5BB8E8)
    val Wood = Color(0xFFB07A47)
    val Bucket = Color(0xFF3D8BD9)
}

/**
 * A smiling home professional with a spray bottle, a mop and a bucket of suds, drawn for the green home
 * top. Decorative: screen readers skip it, so put the words that matter next to it. Five wide by six and a
 * half tall; give it a height or a width and it keeps that shape.
 */
@Composable
fun HelperIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier.aspectRatio(WIDTH / HEIGHT)) {
        scale(size.width / WIDTH, pivot = Offset.Zero) { drawHelper() }
    }
}

private const val WIDTH = 100f
private const val HEIGHT = 130f

/** Draws on a 100 × 130 grid, back to front. */
private fun DrawScope.drawHelper() {
    // A soft light behind the figure, and its shadow on the floor.
    drawCircle(Color.White.copy(alpha = 0.14f), radius = 47f, center = Offset(50f, 68f))
    drawOval(Color.Black.copy(alpha = 0.16f), topLeft = Offset(14f, 119f), size = Size(78f, 8f))

    // The bucket of suds by the left foot.
    val bucket = Path().apply {
        moveTo(8f, 102f); lineTo(32f, 102f); lineTo(29f, 123f); lineTo(11f, 123f); close()
    }
    drawCircle(Color.White, 5f, Offset(14f, 99f))
    drawCircle(Color.White, 6f, Offset(21f, 96f))
    drawCircle(Color.White, 4.5f, Offset(28f, 99f))
    drawCircle(Color.White.copy(alpha = 0.8f), 2.5f, Offset(25f, 89f))
    drawPath(bucket, Helper.Bucket)
    drawRoundRect(Helper.Bucket.darker(), Offset(6f, 100f), Size(28f, 5f), CornerRadius(2.5f))

    // Legs and shoes.
    drawRoundRect(Helper.Trousers, Offset(39f, 90f), Size(10f, 31f), CornerRadius(4f))
    drawRoundRect(Helper.Trousers, Offset(52f, 90f), Size(10f, 31f), CornerRadius(4f))
    drawRoundRect(Helper.Shoes, Offset(35f, 117f), Size(15f, 7f), CornerRadius(3.5f))
    drawRoundRect(Helper.Shoes, Offset(51f, 117f), Size(15f, 7f), CornerRadius(3.5f))

    // The mop, held in the right hand, its head on the floor.
    drawLine(Helper.Wood, Offset(83f, 34f), Offset(79f, 114f), strokeWidth = 3.2f, cap = StrokeCap.Round)
    drawRoundRect(Palette.Well, Offset(68f, 112f), Size(22f, 8f), CornerRadius(4f))
    for (x in listOf(71f, 75f, 79f, 83f, 87f)) {
        drawLine(Palette.Line.darker(), Offset(x, 114f), Offset(x, 119f), strokeWidth = 1f, cap = StrokeCap.Round)
    }

    // Body: shirt, then the apron with its green pocket.
    drawRoundRect(Helper.Shirt, Offset(32f, 52f), Size(37f, 44f), CornerRadius(13f))
    drawRoundRect(Helper.Apron, Offset(38f, 63f), Size(25f, 33f), CornerRadius(6f))
    drawLine(Helper.Apron, Offset(41f, 64f), Offset(45f, 53f), strokeWidth = 2.4f, cap = StrokeCap.Round)
    drawLine(Helper.Apron, Offset(60f, 64f), Offset(56f, 53f), strokeWidth = 2.4f, cap = StrokeCap.Round)
    drawRoundRect(Palette.Leaf, Offset(45f, 76f), Size(11f, 8f), CornerRadius(2.5f))

    // Right arm down to the mop.
    drawLine(Helper.Shirt, Offset(64f, 58f), Offset(80f, 74f), strokeWidth = 9f, cap = StrokeCap.Round)
    drawCircle(Helper.Skin, 5f, Offset(81f, 75f))

    // Left arm up with the spray bottle, and a puff of spray.
    drawLine(Helper.Shirt, Offset(37f, 58f), Offset(23f, 47f), strokeWidth = 9f, cap = StrokeCap.Round)
    drawRoundRect(Helper.Bottle, Offset(14f, 27f), Size(13f, 19f), CornerRadius(3.5f))
    drawRoundRect(Color.White, Offset(16.5f, 21f), Size(8f, 7f), CornerRadius(1.5f))
    drawRoundRect(Color.White, Offset(9f, 20.5f), Size(10f, 3.5f), CornerRadius(1.75f))
    drawCircle(Color.White.copy(alpha = 0.85f), 1.8f, Offset(5f, 17f))
    drawCircle(Color.White.copy(alpha = 0.7f), 1.4f, Offset(3f, 22.5f))
    drawCircle(Color.White.copy(alpha = 0.55f), 1.1f, Offset(6f, 27f))
    drawCircle(Helper.Skin, 5f, Offset(22f, 44f))

    // Neck and head.
    drawRoundRect(Helper.Skin, Offset(46f, 45f), Size(9f, 9f), CornerRadius(2f))
    drawCircle(Helper.Skin, 15f, Offset(50.5f, 35f))
    drawCircle(Helper.Skin, 3f, Offset(35.5f, 37f))
    drawCircle(Helper.Skin, 3f, Offset(65.5f, 37f))
    // Short hair over the top of the head, with a fringe.
    drawArc(Helper.Hair, 180f, 180f, useCenter = true, topLeft = Offset(35f, 19f), size = Size(31f, 28f))
    drawOval(Helper.Hair, topLeft = Offset(41f, 25f), size = Size(18f, 8f))

    // Face: eyes, rosy cheeks and a smile.
    drawCircle(Palette.Ink, 1.7f, Offset(45f, 36f))
    drawCircle(Palette.Ink, 1.7f, Offset(56f, 36f))
    drawCircle(Helper.Cheek.copy(alpha = 0.45f), 2.6f, Offset(42f, 41f))
    drawCircle(Helper.Cheek.copy(alpha = 0.45f), 2.6f, Offset(59f, 41f))
    drawArc(
        Palette.Ink, 20f, 140f, useCenter = false,
        topLeft = Offset(46f, 37f), size = Size(9f, 7f),
        style = Stroke(width = 1.6f, cap = StrokeCap.Round),
    )
}

private fun Color.darker(by: Float = 0.82f) = Color(red * by, green * by, blue * by, alpha)
