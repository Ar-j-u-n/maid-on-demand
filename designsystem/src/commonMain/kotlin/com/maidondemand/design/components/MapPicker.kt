package com.maidondemand.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.maidondemand.design.theme.Elevation
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan
import kotlinx.coroutines.delay

/** A point on the map. */
data class MapPoint(val lat: Double, val lng: Double)

/**
 * A map the customer drags under a fixed pin, as in "Confirm the location". Raster tiles from [tileUrl]
 * (`{z}`, `{x}`, `{y}` placeholders, e.g. OpenStreetMap); pinch or double-tap to zoom.
 *
 * [target] moves the map when it changes (a new location found by the phone), and again whenever [move]
 * goes up, so asking for the same point twice still brings the map back to it. [onSettle] is called with the
 * point under the pin once the map has stopped moving for a moment. [pinNote] is a short bubble over the pin.
 * [attribution] must be shown for most tile servers; it sits in the bottom corner.
 */
@Composable
fun MapPicker(
    target: MapPoint,
    tileUrl: String,
    attribution: String,
    onSettle: (MapPoint) -> Unit,
    modifier: Modifier = Modifier,
    zoom: Int = 17,
    minZoom: Int = 5,
    maxZoom: Int = 19,
    pinNote: String? = null,
    description: String = "Map",
    move: Int = 0,
) {
    var lat by remember { mutableDoubleStateOf(target.lat) }
    var lng by remember { mutableDoubleStateOf(target.lng) }
    var level by remember { mutableDoubleStateOf(zoom.toDouble()) }
    var moving by remember { mutableStateOf(false) }
    var moves by remember { mutableStateOf(0) }
    val settle by rememberUpdatedState(onSettle)

    LaunchedEffect(target, move) {
        lat = target.lat
        lng = target.lng
        moves++
    }
    // Tell the caller where the pin is once the map has been still for a moment.
    LaunchedEffect(moves) {
        delay(450)
        moving = false
        settle(MapPoint(lat, lng))
    }

    val tilePx = with(LocalDensity.current) { TILE.toPx() }
    BoxWithConstraints(
        modifier
            .clipToBounds()
            .background(Color(0xFFEDEBE6))
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    val world = tilePx * 2.0.pow(level)
                    val x = lngToX(lng, world) - pan.x
                    val y = (latToY(lat, world) - pan.y).coerceIn(0.0, world)
                    lng = xToLng(x, world)
                    lat = yToLat(y, world)
                    level = (level + ln(gestureZoom.toDouble()) / ln(2.0)).coerceIn(minZoom.toDouble(), maxZoom.toDouble())
                    moving = true
                    moves++
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    level = (level + 1).coerceAtMost(maxZoom.toDouble())
                    moves++
                })
            },
    ) {
        MapTiles(lat, lng, level, tileUrl, constraints.maxWidth.toDouble(), constraints.maxHeight.toDouble(), tilePx)

        MapPin(moving, pinNote, Modifier.align(Alignment.Center))

        MapAttribution(attribution, Modifier.align(Alignment.BottomEnd))
    }
}

/**
 * The raster tiles of a map centred on [lat], [lng] at zoom [level] (fractions scale the tiles between whole
 * zoom levels), filling a [width] x [height] pixel box. Shared by [MapPicker] and [TrackingMap].
 */
@Composable
internal fun MapTiles(lat: Double, lng: Double, level: Double, tileUrl: String, width: Double, height: Double, tilePx: Float) {
    val z = floor(level).toInt()
    val scale = 2.0.pow(level - z)
    val size = tilePx * scale
    val world = size * 2.0.pow(z)
    val cx = lngToX(lng, world)
    val cy = latToY(lat, world)
    val left = cx - width / 2
    val top = cy - height / 2
    val count = 1 shl z
    val firstX = floor(left / size).toInt()
    val lastX = floor((left + width) / size).toInt()
    val firstY = floor(top / size).toInt().coerceAtLeast(0)
    val lastY = floor((top + height) / size).toInt().coerceAtMost(count - 1)
    val tileDp = with(LocalDensity.current) { size.toFloat().toDp() }
    for (ty in firstY..lastY) {
        for (tx in firstX..lastX) {
            val wrapped = ((tx % count) + count) % count
            val url = tileUrl.replace("{z}", z.toString()).replace("{x}", wrapped.toString()).replace("{y}", ty.toString())
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .offset { IntOffset((tx * size - left).roundToInt(), (ty * size - top).roundToInt()) }
                    .size(tileDp + 1.dp),
            )
        }
    }
}

/** The tile server's credit, which most servers (OpenStreetMap's among them) require on the map. */
@Composable
internal fun MapAttribution(text: String, modifier: Modifier) {
    Text(
        text,
        modifier
            .background(Color.White.copy(alpha = 0.8f))
            .padding(horizontal = Spacing.xs, vertical = 1.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Palette.Muted,
    )
}

/** The pin over the centre of [MapPicker]: it lifts while the map moves, and a note can float over it. */
@Composable
private fun MapPin(lifted: Boolean, note: String?, modifier: Modifier) {
    val lift by animateFloatAsState(if (lifted) -10f else 0f, label = "pin")
    // The pin's point sits on the centre: the column is shifted up by half its own height.
    Column(
        modifier.offset(y = (-PIN / 2) - if (note != null) NOTE_HEIGHT / 2 else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        if (note != null) {
            Text(
                note,
                Modifier
                    .widthIn(max = 220.dp)
                    .height(NOTE_HEIGHT - Spacing.xs)
                    .shadow(Elevation.raised, RoundedCornerShape(Radius.s))
                    .clip(RoundedCornerShape(Radius.s))
                    .background(Palette.Ink)
                    .padding(horizontal = Spacing.m, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Spacer(Modifier.height(Spacing.xs))
        }
        Box(Modifier.graphicsLayer { translationY = lift * density }) {
            Icon(AppIcons.Place, null, tint = Palette.Leaf, modifier = Modifier.size(PIN))
        }
    }
    Box(modifier.size(6.dp).clip(CircleShape).background(Palette.Ink.copy(alpha = 0.35f)))
}

internal val TILE = 200.dp
private val PIN = 44.dp
private val NOTE_HEIGHT = 34.dp

// Web Mercator, in pixels of a world [world] pixels wide.
internal fun lngToX(lng: Double, world: Double) = (lng + 180.0) / 360.0 * world
internal fun xToLng(x: Double, world: Double) = x / world * 360.0 - 180.0
internal fun latToY(lat: Double, world: Double): Double {
    val r = lat.coerceIn(-85.0, 85.0) * PI / 180.0
    return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * world
}
internal fun yToLat(y: Double, world: Double): Double {
    val n = PI * (1.0 - 2.0 * y / world)
    return atan((exp(n) - exp(-n)) / 2.0) * 180.0 / PI
}
