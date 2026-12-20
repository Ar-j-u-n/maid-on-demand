package com.maidondemand.design.motion

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// The JVM target only runs unit tests; it never plays video.
@Composable
actual fun rememberVideoAvailable(uri: String?): Boolean = false

@Composable
actual fun LoopingVideo(uri: String, modifier: Modifier) = Unit
