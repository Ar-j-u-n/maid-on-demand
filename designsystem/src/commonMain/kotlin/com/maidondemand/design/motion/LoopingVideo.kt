package com.maidondemand.design.motion

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Whether a bundled video exists at [uri] (a compose-resources URI from `Res.getUri`). Checked
 * once per URI. False on the JVM test target.
 */
@Composable
expect fun rememberVideoAvailable(uri: String?): Boolean

/**
 * Plays the video at [uri] muted, on a loop, cropped to fill. ExoPlayer on Android, AVPlayer on
 * iOS. Pauses when the app goes to the background.
 */
@Composable
expect fun LoopingVideo(uri: String, modifier: Modifier = Modifier)
