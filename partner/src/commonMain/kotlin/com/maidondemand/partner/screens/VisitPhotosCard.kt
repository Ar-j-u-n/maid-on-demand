package com.maidondemand.partner.screens

import androidx.compose.runtime.Composable
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.VisitPhoto
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ButtonKind
import com.maidondemand.design.components.PhotoStrip
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.StripPhoto
import com.maidondemand.design.components.StripPhotoState
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.ViewerPhoto
import com.maidondemand.partner.VisitPhotosState

/**
 * The visit's photos of one [kind]. While it is that step ([taking]) the professional takes, retries and removes
 * them; afterwards they stay to look at. [onOpen] opens one large.
 */
@Composable
internal fun VisitPhotosCard(
    kind: PhotoKind,
    state: VisitPhotosState,
    taking: Boolean,
    cameraAvailable: Boolean,
    canPickFromLibrary: Boolean,
    onTake: (fromLibrary: Boolean) -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    onRemove: (VisitPhoto) -> Unit,
    onOpen: (VisitPhoto) -> Unit,
) {
    val name = if (kind == PhotoKind.BEFORE) "Before photo" else "After photo"
    val onServer = state.photos.of(kind)
    val pending = state.pending.filter { it.kind == kind }
    val strip = onServer.mapIndexed { i, photo ->
        StripPhoto(photo.id, "$name ${i + 1}", url = photo.url,
            state = if (photo.id in state.removing) StripPhotoState.SENDING else StripPhotoState.SHOWN)
    } + pending.map { photo ->
        StripPhoto(photo.key, "$name, not sent yet", bytes = photo.jpeg,
            state = if (photo.failed != null) StripPhotoState.FAILED else StripPhotoState.SENDING)
    }
    val canAdd = taking && cameraAvailable && state.count(kind) < state.photos.maxPerKind
    SurfaceCard {
        SectionTitle(if (kind == PhotoKind.BEFORE) "Before photos" else "After photos")
        if (taking) BodyText(photosNote(kind, state.photos.minimum(kind), state.photos.maxPerKind), small = true)
        if (taking && !cameraAvailable) BodyText("This phone can't take photos. Use a phone with a camera.", small = true)
        PhotoStrip(
            strip,
            onOpen = { tapped -> onServer.firstOrNull { it.id == tapped.key }?.let(onOpen) },
            onRemove = if (taking) { photo ->
                val shown = onServer.firstOrNull { it.id == photo.key }
                if (shown != null) onRemove(shown) else onDiscard(photo.key)
            } else null,
            removeLabel = "Remove",
            onRetry = { onRetry(it.key) },
            retryLabel = "Not sent. Tap to send again",
            addLabel = if (canAdd) "Take photo" else null,
            onAdd = { onTake(false) },
            addBusy = state.taking,
        )
        // Debug builds only (see VisitCamera): lets a simulator without a camera go through the visit.
        if (canAdd && canPickFromLibrary) {
            AppButton("Pick from library (debug build)", onClick = { onTake(true) }, kind = ButtonKind.Quiet, enabled = !state.taking)
        }
    }
}

/** "Photograph each room as you find it… Take at least 1, up to 4." */
private fun photosNote(kind: PhotoKind, minimum: Int, maximum: Int): String {
    val what = if (kind == PhotoKind.BEFORE) {
        "Photograph each room as you find it, before you start."
    } else {
        "Photograph the same rooms now the work is done."
    }
    val howMany = if (minimum > 0) "Take at least $minimum, up to $maximum." else "Take up to $maximum."
    return "$what $howMany"
}

/** The visit's photos of [kind] as the viewer shows them, titled "Before photo 1 of 2" with when each was taken. */
internal fun viewerPhotos(kind: PhotoKind, photos: List<VisitPhoto>, clock: AppClock): List<ViewerPhoto> {
    val name = if (kind == PhotoKind.BEFORE) "Before photo" else "After photo"
    return photos.mapIndexed { i, photo ->
        ViewerPhoto(
            url = photo.url,
            title = if (photos.size > 1) "$name ${i + 1} of ${photos.size}" else name,
            caption = "Taken at ${IstFormat.time(photo.takenAt, clock.zone)}",
            aspectRatio = if (photo.width > 0 && photo.height > 0) photo.width.toFloat() / photo.height else 3f / 4f,
        )
    }
}
