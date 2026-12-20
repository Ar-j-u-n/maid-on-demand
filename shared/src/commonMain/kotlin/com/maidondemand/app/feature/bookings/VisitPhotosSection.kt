package com.maidondemand.app.feature.bookings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.maidondemand.app.ui.image
import com.maidondemand.app.ui.words
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.Caption
import com.maidondemand.design.components.PhotoStrip
import com.maidondemand.design.components.PhotoViewerSheet
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.StripPhoto
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.ViewerPhoto
import kotlinx.datetime.TimeZone

/**
 * The professional's before and after photos of the visit, once there are any: a row of each, and a tap opens one
 * large. Only the booking's customer, its professional and support can see them (the server's rule). Nothing shows
 * before the first photo, and on the built-in backend, which has none.
 */
@Composable
internal fun VisitPhotosSection(booking: Booking, zone: TimeZone) {
    val photos = booking.photos
    if (photos.isEmpty) return
    val t = words()
    val name = booking.professionalName.substringBefore(" ")
    var viewing by rememberSaveable { mutableStateOf<Pair<PhotoKind, Int>?>(null) }

    viewing?.let { (kind, index) ->
        val shown = photos.of(kind)
        PhotoViewerSheet(
            shown.mapIndexedNotNull { i, photo ->
                ViewerPhoto(
                    url = image(photo.url) ?: return@mapIndexedNotNull null,
                    title = t("booking.photos.item.${kind.name}", "number" to i + 1, "count" to shown.size),
                    caption = t("booking.photos.taken", "time" to IstFormat.time(photo.takenAt, zone)),
                    aspectRatio = if (photo.width > 0 && photo.height > 0) photo.width.toFloat() / photo.height else 3f / 4f,
                )
            },
            start = index,
            onDismiss = { viewing = null },
        )
    }

    SurfaceCard {
        SectionTitle(t["booking.photos.title"])
        BodyText(t("booking.photos.note", "name" to name), small = true)
        PhotoKind.entries.forEach { kind ->
            val shown = photos.of(kind)
            Caption(t["booking.photos.${kind.name}"])
            if (shown.isEmpty()) {
                // After photos come at the end of the visit; before photos are always first.
                val note = if (booking.visitStatus == VisitStatus.COMPLETED) "booking.photos.none" else "booking.photos.later"
                BodyText(t(note, "name" to name), small = true)
            } else {
                PhotoStrip(
                    shown.mapIndexed { i, photo ->
                        StripPhoto(photo.id, t("booking.photos.item.${kind.name}", "number" to i + 1, "count" to shown.size), url = image(photo.url))
                    },
                    onOpen = { tapped -> viewing = kind to shown.indexOfFirst { it.id == tapped.key }.coerceAtLeast(0) },
                )
            }
        }
    }
}
