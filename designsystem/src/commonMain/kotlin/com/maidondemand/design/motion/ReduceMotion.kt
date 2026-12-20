package com.maidondemand.design.motion

import androidx.compose.runtime.Composable

/**
 * True when the person has asked the phone for less motion (Android: animations off in the developer or
 * accessibility settings; iOS: Reduce Motion). Looping, decorative animation stops then; what's shown stays.
 */
@Composable
expect fun prefersReducedMotion(): Boolean
