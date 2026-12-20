package com.maidondemand.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import com.maidondemand.design.theme.Motion
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header

// Pictures that come from the server (service photos, map tiles) and the grey shapes that stand in for
// content while it loads.

/**
 * Sets up loading pictures from the network for the whole app. Call once, at the root, before any
 * [RemoteImage]. [userAgent] identifies the app to the servers it fetches from (map tile servers require one).
 */
@Composable
fun RemoteImages(userAgent: String) {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components {
                add(KtorNetworkFetcherFactory(httpClient = { HttpClient { defaultRequest { header("User-Agent", userAgent) } } }))
            }
            .crossfade(Motion.standard)
            .build()
    }
}

/**
 * A picture from [url], cropped to fill. While it loads (or if it can't) the space shows a soft grey with a
 * moving sheen, so the layout never jumps and nothing flashes.
 */
@Composable
fun RemoteImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var loading by remember(url) { mutableStateOf(true) }
    Box(modifier.background(Palette.Well).then(if (loading) Modifier.shimmer() else Modifier)) {
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                onState = { loading = it is AsyncImagePainter.State.Loading || it is AsyncImagePainter.State.Empty },
            )
        }
    }
}

/**
 * A grey shape the size of content that hasn't arrived yet. Size it like the content it stands for. On a
 * coloured background (the green home top) pass a [color] such as translucent white.
 */
@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(Radius.s), color: Color = Palette.Well) {
    Box(modifier.clip(shape).background(color).shimmer())
}

/** A light band that sweeps across: "this is loading". Use on [Skeleton]s and empty picture frames. */
fun Modifier.shimmer(): Modifier = composed {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    drawWithContent {
        drawContent()
        val width = size.width
        val x = progress * width
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.55f), Color.Transparent),
                start = Offset(x - width * 0.4f, 0f),
                end = Offset(x + width * 0.4f, size.height),
            ),
        )
    }
}
