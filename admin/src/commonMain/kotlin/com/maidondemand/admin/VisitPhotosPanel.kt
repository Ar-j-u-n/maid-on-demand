package com.maidondemand.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.PhotoStamp
import com.maidondemand.core.model.VisitPhoto
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.PhotoStrip
import com.maidondemand.design.components.PhotoViewerSheet
import com.maidondemand.design.components.StripPhoto
import com.maidondemand.design.components.ViewerPhoto
import kotlin.math.roundToInt

/**
 * A visit's before and after photos for the support team, each with what the server stamped on it: when, where the
 * phone said it was (and whether it said that was simulated, or far from the address), and which phone. A tap opens
 * a photo large. The start code is never here.
 */
@Composable
internal fun VisitPhotosPanel(photos: VisitPhotos) {
    var viewing by remember { mutableStateOf<Pair<PhotoKind, Int>?>(null) }
    viewing?.let { (kind, index) ->
        val shown = photos.of(kind)
        PhotoViewerSheet(
            shown.mapIndexed { i, photo ->
                ViewerPhoto(photo.url, PhotoFacts.name(kind, i, shown.size), PhotoFacts.line(photo.stamp), PhotoFacts.ratio(photo))
            },
            start = index,
            onDismiss = { viewing = null },
        )
    }
    if (photos.isEmpty) {
        BodyText("No photos yet. The professional takes before photos at the door and after photos when the work is done.")
        return
    }
    PhotoKind.entries.forEach { kind ->
        val shown = photos.of(kind)
        Caption(if (kind == PhotoKind.BEFORE) "Before" else "After")
        if (shown.isEmpty()) {
            BodyText("None.", small = true)
            return@forEach
        }
        PhotoStrip(
            shown.mapIndexed { i, photo -> StripPhoto(photo.id, PhotoFacts.name(kind, i, shown.size), url = photo.url) },
            onOpen = { tapped -> viewing = kind to shown.indexOfFirst { it.id == tapped.key }.coerceAtLeast(0) },
        )
        shown.forEachIndexed { i, photo -> InfoRow(PhotoFacts.name(kind, i, shown.size), PhotoFacts.line(photo.stamp)) }
    }
}

/** How the portal words a visit photo and its stamp. */
internal object PhotoFacts {
    /** "Before photo 2 of 3", or "Before photo" when it is the only one. */
    fun name(kind: PhotoKind, index: Int, count: Int): String {
        val name = if (kind == PhotoKind.BEFORE) "Before photo" else "After photo"
        return if (count > 1) "$name ${index + 1} of $count" else name
    }

    /**
     * "Thu, 7 Jan, 10:00 AM. At 12.97190, 77.64120 (within 12 m), 450 m from the address. Taken on samsung SM-S911B."
     * A simulated location and one far from the address are said first, as warnings.
     */
    fun line(stamp: PhotoStamp?): String {
        if (stamp == null) return "No stamp details."
        val parts = mutableListOf<String>()
        if (stamp.mocked) parts += "Warning: the phone said its location was simulated."
        if (stamp.far) parts += "Warning: taken away from the address."
        parts += Labels.dateTime(stamp.takenAt) + "."
        val lat = stamp.lat
        val lng = stamp.lng
        parts += if (lat != null && lng != null) {
            val accuracy = stamp.accuracyMeters?.let { " (within ${it.roundToInt()} m)" }.orEmpty()
            val distance = stamp.distanceMeters?.let { ", ${distance(it)} from the address" }.orEmpty()
            "At ${coordinate(lat)}, ${coordinate(lng)}$accuracy$distance."
        } else {
            "The phone didn't share its location."
        }
        parts += "Taken on ${stamp.device.ifBlank { "an unknown phone" }}."
        return parts.joinToString(" ")
    }

    fun ratio(photo: VisitPhoto): Float =
        if (photo.width > 0 && photo.height > 0) photo.width.toFloat() / photo.height else 3f / 4f

    /** "450 m" or "2.3 km". */
    fun distance(meters: Int): String =
        if (meters < 1000) "$meters m" else "${(meters / 100) / 10}.${(meters / 100) % 10} km"

    /** Five decimal places, about a metre. */
    private fun coordinate(value: Double): String {
        val scaled = (value * 100_000).roundToInt()
        val sign = if (scaled < 0) "-" else ""
        val whole = kotlin.math.abs(scaled)
        return "$sign${whole / 100_000}.${(whole % 100_000).toString().padStart(5, '0')}"
    }
}
