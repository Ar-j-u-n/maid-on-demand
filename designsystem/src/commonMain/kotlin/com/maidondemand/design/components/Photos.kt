package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

// Photos of a visit: a strip of thumbnails to take, send and remove them, and a sheet to look at them large.

/** Where a [StripPhoto] is: on the server, being sent, or not sent. */
enum class StripPhotoState { SHOWN, SENDING, FAILED }

/**
 * One thumbnail of a [PhotoStrip]: a picture on the server ([url], a full address) or one the phone still holds
 * ([bytes], while it is sent or after sending failed). [description] is what a screen reader says about it.
 */
data class StripPhoto(
    val key: String,
    val description: String,
    val url: String? = null,
    val bytes: ByteArray? = null,
    val state: StripPhotoState = StripPhotoState.SHOWN,
) {
    override fun equals(other: Any?): Boolean =
        other is StripPhoto && key == other.key && state == other.state && url == other.url && description == other.description

    override fun hashCode(): Int = key.hashCode() * 31 + state.hashCode()
}

/**
 * Square thumbnails that wrap onto as many lines as they need, with an add tile at the end while [addLabel] is set
 * (the camera's icon and the label, e.g. "Take photo"). Tap a shown photo to open it ([onOpen]). [onRemove], when
 * given, puts a small round remove button on each photo not being sent (a retake), read out as [removeLabel]. A photo
 * being sent shows the loading sheen and a spinner; one that failed is dimmed, and a tap retries it ([retryLabel]).
 * Every word comes from the caller.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoStrip(
    photos: List<StripPhoto>,
    onOpen: (StripPhoto) -> Unit,
    modifier: Modifier = Modifier,
    onRemove: ((StripPhoto) -> Unit)? = null,
    removeLabel: String = "",
    onRetry: (StripPhoto) -> Unit = {},
    retryLabel: String = "",
    addLabel: String? = null,
    onAdd: () -> Unit = {},
    addBusy: Boolean = false,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        photos.forEach { photo ->
            PhotoThumb(
                photo,
                onOpen = { onOpen(photo) },
                onRetry = { onRetry(photo) },
                retryLabel = retryLabel,
                onRemove = onRemove?.takeIf { photo.state != StripPhotoState.SENDING }?.let { remove -> { remove(photo) } },
                removeLabel = removeLabel,
            )
        }
        if (addLabel != null) AddPhotoTile(addLabel, onAdd, addBusy)
    }
}

@Composable
private fun PhotoThumb(
    photo: StripPhoto,
    onOpen: () -> Unit,
    onRetry: () -> Unit,
    retryLabel: String,
    onRemove: (() -> Unit)?,
    removeLabel: String,
) {
    val shape = RoundedCornerShape(Radius.m)
    val tap: (() -> Unit)? = when (photo.state) {
        StripPhotoState.SHOWN -> onOpen
        StripPhotoState.FAILED -> onRetry
        StripPhotoState.SENDING -> null
    }
    Box(Modifier.size(THUMB)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(Palette.Well)
                .then(if (photo.state == StripPhotoState.SENDING) Modifier.shimmer() else Modifier)
                .pressable(tap, role = Role.Button, onClickLabel = if (photo.state == StripPhotoState.FAILED) retryLabel else null)
                .semantics {
                    contentDescription = if (photo.state == StripPhotoState.FAILED) "${photo.description}. $retryLabel" else photo.description
                },
        ) {
            when {
                photo.url != null -> RemoteImage(photo.url, Modifier.fillMaxSize())
                photo.bytes != null -> AsyncImage(photo.bytes, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            when (photo.state) {
                StripPhotoState.SENDING -> CircularProgressIndicator(
                    Modifier.align(Alignment.Center).size(24.dp),
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                )
                StripPhotoState.FAILED -> Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
                    Icon(AppIcons.Refresh, null, Modifier.align(Alignment.Center).size(28.dp), tint = Color.White)
                }
                StripPhotoState.SHOWN -> Unit
            }
        }
        if (onRemove != null) {
            // A small disc in a larger corner target, so it is easy to hit and covers little of the picture.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(40.dp)
                    .pressable(onRemove, role = Role.Button)
                    .semantics { contentDescription = "$removeLabel: ${photo.description}" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(Color.White).border(1.dp, Palette.Line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppIcons.Close, null, Modifier.size(16.dp), tint = Palette.Ink)
                }
            }
        }
    }
}

@Composable
private fun AddPhotoTile(label: String, onAdd: () -> Unit, busy: Boolean) {
    val shape = RoundedCornerShape(Radius.m)
    Column(
        Modifier
            .size(THUMB)
            .clip(shape)
            .background(Palette.Mint)
            .border(1.dp, Palette.Leaf.copy(alpha = 0.35f), shape)
            .pressable(onAdd.takeUnless { busy }, role = Role.Button)
            .semantics { contentDescription = label }
            .padding(Spacing.xs),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(24.dp), color = Palette.Leaf, strokeWidth = 2.5.dp)
        } else {
            Icon(AppIcons.Camera, null, Modifier.size(26.dp), tint = Palette.Leaf)
            Caption(label)
        }
    }
}

/** One picture in a [PhotoViewerSheet]: a full address, its title ("Before photo") and a line under it (when). */
data class ViewerPhoto(val url: String, val title: String, val caption: String? = null, val aspectRatio: Float = 3f / 4f)

/**
 * Visit photos large, in a bottom sheet (never a dialog): swipe sideways between [photos], starting at [start]. Each
 * picture shows whole, never cropped, with its title and caption under it (put "2 of 3" in the title when it helps).
 */
@Composable
fun PhotoViewerSheet(photos: List<ViewerPhoto>, start: Int, onDismiss: () -> Unit) {
    if (photos.isEmpty()) return
    val pager = rememberPagerState(initialPage = start.coerceIn(0, photos.lastIndex)) { photos.size }
    AppBottomSheet(onDismiss = onDismiss) { _ ->
        HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = Spacing.m) { page ->
            val photo = photos[page]
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                RemoteImage(
                    photo.url,
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp)
                        .aspectRatio(photo.aspectRatio.coerceIn(0.5f, 2f))
                        .clip(RoundedCornerShape(Radius.l)),
                    contentDescription = photo.title,
                    contentScale = ContentScale.Fit,
                )
                SectionTitle(photo.title)
                photo.caption?.let { BodyText(it, small = true) }
            }
        }
    }
}

private val THUMB = 84.dp
