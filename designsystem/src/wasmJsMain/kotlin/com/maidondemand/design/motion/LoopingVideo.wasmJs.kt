package com.maidondemand.design.motion

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// The admin portal in the browser has no sign-in video: the animated default is drawn instead.
@Composable
actual fun rememberVideoAvailable(uri: String?): Boolean = false

@Composable
actual fun LoopingVideo(uri: String, modifier: Modifier) = Unit
