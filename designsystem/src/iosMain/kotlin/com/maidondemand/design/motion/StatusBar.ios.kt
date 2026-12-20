package com.maidondemand.design.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.uikit.LocalUIViewController
import platform.UIKit.UIUserInterfaceStyle

/**
 * iOS draws the default status bar light over a dark interface style, so the window is switched
 * to dark while this is shown. The app's own colours come from MaidTheme and do not change.
 */
@Composable
actual fun LightStatusBarIcons() {
    val controller = LocalUIViewController.current
    DisposableEffect(controller) {
        val window = controller.view.window
        val previous: UIUserInterfaceStyle = window?.overrideUserInterfaceStyle ?: controller.overrideUserInterfaceStyle
        if (window != null) window.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
        else controller.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
        controller.setNeedsStatusBarAppearanceUpdate()
        onDispose {
            if (window != null) window.overrideUserInterfaceStyle = previous
            else controller.overrideUserInterfaceStyle = previous
            controller.setNeedsStatusBarAppearanceUpdate()
        }
    }
}
