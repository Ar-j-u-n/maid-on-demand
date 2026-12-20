package com.maidondemand.design.motion

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsetsController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

@Composable
actual fun LightStatusBarIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val wasDark = window?.darkStatusIcons()
        window?.setDarkStatusIcons(false)
        onDispose { if (wasDark != null) window.setDarkStatusIcons(wasDark) }
    }
}

private fun Window.darkStatusIcons(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val flags = insetsController?.systemBarsAppearance ?: 0
        flags and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0
    } else {
        @Suppress("DEPRECATION")
        decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR != 0
    }

private fun Window.setDarkStatusIcons(dark: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val flag = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
        insetsController?.setSystemBarsAppearance(if (dark) flag else 0, flag)
    } else {
        @Suppress("DEPRECATION")
        val current = decorView.systemUiVisibility
        @Suppress("DEPRECATION")
        decorView.systemUiVisibility =
            if (dark) current or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else current and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
