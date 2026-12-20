package com.maidondemand.design.motion

import androidx.compose.runtime.Composable

/**
 * While this is in the composition, the system status bar draws light (white) icons, for screens
 * whose top edge is dark, such as [MotionScreen]. The previous style comes back when it leaves.
 */
@Composable
expect fun LightStatusBarIcons()
