package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Elevation
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// Following a visit: the slim bar that floats over Home while a professional is coming or working, and the
// small live map on the booking's page. Every word is the caller's (the server's).

/**
 * A visit in motion, floating over the bottom of a page like the cart bar but slimmer: the professional's
 * initial with a live dot, [title] ("Asha is on the way") and [subtitle] ("About 12 min away"), and [more]
 * ("+1 more") when other visits are live too. Tapping opens the visit. [live] pulses nothing: the green dot
 * only marks that this is happening now.
 */
@Composable
fun LiveVisitBar(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    name: String? = null,
    more: String? = null,
    onClickLabel: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .shadow(Elevation.floating, RoundedCornerShape(Radius.l), ambientColor = Color.Black.copy(alpha = 0.2f))
            .clip(RoundedCornerShape(Radius.l))
            .background(Palette.Ink)
            .pressable(onClick = onClick, role = Role.Button, onClickLabel = onClickLabel)
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Avatar(name.orEmpty(), 36.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Palette.Ink)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(Palette.Leaf),
            )
        }
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!more.isNullOrBlank()) {
            Spacer(Modifier.width(Spacing.s))
            Text(
                more,
                Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = Spacing.s, vertical = Spacing.xxs),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
            )
        }
        Spacer(Modifier.width(Spacing.xs))
        Icon(AppIcons.Chevron, null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/**
 * A small live map for a visit on its way: the home ([home], a house pin) and the professional ([professional],
 * their initial in a green pin), framed so both fit. Raster tiles from [tileUrl], the same server and
 * [attribution] as [MapPicker]. It doesn't pan or zoom: it is a glance, refreshed by the caller. With no
 * [professional] it shows the home alone. [description] is what screen readers hear ("Map: Asha is 4.5 km
 * away"). The professional's pin glides to each new point.
 */
@Composable
fun TrackingMap(
    home: MapPoint,
    tileUrl: String,
    attribution: String,
    modifier: Modifier = Modifier,
    professional: MapPoint? = null,
    professionalName: String? = null,
    description: String = "Map",
    maxZoom: Int = 17,
    minZoom: Int = 5,
) {
    val tilePx = with(LocalDensity.current) { TILE.toPx() }
    val pinPx = with(LocalDensity.current) { PIN_SIZE.toPx() }
    // Glide rather than jump when a new point arrives.
    val proLat by animateFloatAsState((professional?.lat ?: home.lat).toFloat(), tween(900), label = "lat")
    val proLng by animateFloatAsState((professional?.lng ?: home.lng).toFloat(), tween(900), label = "lng")
    BoxWithConstraints(
        modifier
            .clip(RoundedCornerShape(Radius.l))
            .clipToBounds()
            .background(Color(0xFFEDEBE6))
            .semantics { contentDescription = description },
    ) {
        val width = constraints.maxWidth.toDouble()
        val height = constraints.maxHeight.toDouble()
        val pro = professional?.let { MapPoint(proLat.toDouble(), proLng.toDouble()) }
        val frame = frame(home, pro, width, height, pinPx * 1.5, tilePx, minZoom, maxZoom)
        MapTiles(frame.lat, frame.lng, frame.level, tileUrl, width, height, tilePx)

        val world = tilePx * 2.0.pow(frame.level)
        val left = lngToX(frame.lng, world) - width / 2
        val top = latToY(frame.lat, world) - height / 2
        fun at(p: MapPoint) = IntOffset(
            (lngToX(p.lng, world) - left - pinPx / 2).roundToInt(),
            (latToY(p.lat, world) - top - pinPx).roundToInt(),
        )
        MapMarker(Modifier.offset { at(home) }) {
            Icon(AppIcons.Home, null, tint = Palette.LeafDeep, modifier = Modifier.size(18.dp))
        }
        if (pro != null) {
            MapMarker(Modifier.offset { at(pro) }, filled = true) {
                Text(
                    professionalName?.trim()?.firstOrNull()?.uppercase() ?: "•",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
            }
        }
        MapAttribution(attribution, Modifier.align(Alignment.BottomEnd))
    }
}

/** A round marker whose bottom point sits on its place: white with a leaf ring, or [filled] leaf green. */
@Composable
private fun MapMarker(modifier: Modifier, filled: Boolean = false, content: @Composable () -> Unit) {
    Box(
        modifier
            .size(PIN_SIZE)
            .shadow(Elevation.raised, CircleShape)
            .clip(CircleShape)
            .background(if (filled) Palette.Leaf else Color.White)
            .border(2.dp, if (filled) Color.White else Palette.Leaf, CircleShape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private class Frame(val lat: Double, val lng: Double, val level: Double)

/**
 * The centre and zoom that fit [a] and [b] inside [width] x [height] with [pad] pixels to spare at each edge;
 * the home alone sits in the middle at [maxZoom] less one.
 */
private fun frame(a: MapPoint, b: MapPoint?, width: Double, height: Double, pad: Double, tilePx: Float, minZoom: Int, maxZoom: Int): Frame {
    if (b == null) return Frame(a.lat, a.lng, (maxZoom - 1).toDouble())
    val world0 = tilePx.toDouble()
    val dx = abs(lngToX(a.lng, world0) - lngToX(b.lng, world0)).coerceAtLeast(1e-9)
    val dy = abs(latToY(a.lat, world0) - latToY(b.lat, world0)).coerceAtLeast(1e-9)
    val fit = min((width - 2 * pad).coerceAtLeast(1.0) / dx, (height - 2 * pad).coerceAtLeast(1.0) / dy)
    val level = (ln(fit) / ln(2.0)).coerceIn(minZoom.toDouble(), maxZoom.toDouble())
    val world = world0 * 2.0.pow(level)
    val cx = (lngToX(a.lng, world) + lngToX(b.lng, world)) / 2
    val cy = (latToY(a.lat, world) + latToY(b.lat, world)) / 2
    // Pins hang above their point: nudge the centre up by half a pin so both pins sit inside.
    return Frame(yToLat(cy - PIN_NUDGE, world), xToLng(cx, world), level)
}

private val PIN_SIZE = 32.dp
private const val PIN_NUDGE = 16.0
