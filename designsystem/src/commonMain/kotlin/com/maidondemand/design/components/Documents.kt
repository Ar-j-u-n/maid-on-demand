package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

/**
 * A private picture the app already holds as [bytes] (JPEG or PNG), such as an ID document read through a signed-in
 * call: it never has a public address, so it can't be a [RemoteImage]. The whole picture shows, never cropped, in a
 * frame of fixed shape. While [bytes] is null the frame shows the loading sheen; if they can't be read as a picture
 * it says so in words. [tag] marks the corner (for example "Demo" for a sample picture).
 */
@Composable
fun DocumentPhoto(
    bytes: ByteArray?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tag: String? = null,
    aspectRatio: Float = 1.6f,
) {
    var state by remember(bytes) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    val shape = RoundedCornerShape(Radius.m)
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(shape)
            .background(Palette.Well)
            .then(if (bytes == null || state is AsyncImagePainter.State.Loading) Modifier.shimmer() else Modifier),
    ) {
        if (bytes != null) {
            AsyncImage(
                model = bytes,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                onState = { state = it },
            )
        }
        if (state is AsyncImagePainter.State.Error) {
            Caption("This picture can't be shown.", Modifier.align(Alignment.Center).padding(Spacing.m))
        }
        tag?.let { Pill(it, Tone.Warning, Modifier.align(Alignment.TopEnd).padding(Spacing.s)) }
    }
}
