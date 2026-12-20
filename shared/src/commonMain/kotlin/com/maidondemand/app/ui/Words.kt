package com.maidondemand.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.maidondemand.core.store.Copy

/** The server's words for the customer app, provided once at the root (see [com.maidondemand.app.App]). */
val LocalCopy = staticCompositionLocalOf { Copy.Offline }

/** Turns a server picture path into an address the image loader can fetch. */
val LocalImages = staticCompositionLocalOf<(String?) -> String?> { { it } }

/** Shorthand for screens: `val t = words()`, then `t["home.title"]`. */
@Composable
@ReadOnlyComposable
fun words(): Copy = LocalCopy.current

@Composable
@ReadOnlyComposable
fun image(path: String?): String? = LocalImages.current(path)
