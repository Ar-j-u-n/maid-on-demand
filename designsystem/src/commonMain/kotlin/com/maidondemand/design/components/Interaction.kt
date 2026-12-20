package com.maidondemand.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.maidondemand.design.theme.Motion

/**
 * The one touch behaviour of every tappable thing: it squishes under the finger and springs back,
 * with no ripple. A long press gives a haptic tick before [onLongClick] runs, so it feels like
 * the iOS context press.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.pressable(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = null,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
): Modifier {
    if (onClick == null && onLongClick == null) return this
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) Motion.pressedScale else 1f, Motion.press(), label = "press")
    val haptics = LocalHapticFeedback.current
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.combinedClickable(
        interactionSource = source,
        indication = null,
        enabled = enabled,
        role = role,
        onClickLabel = onClickLabel,
        onLongClickLabel = onLongClickLabel,
        onLongClick = onLongClick?.let { longClick ->
            {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                longClick()
            }
        },
        onClick = onClick ?: {},
    )
}

/**
 * Hides this content from screen readers while [hidden], e.g. the app behind a page that must be dealt with first
 * ("Update needed"): taps already stop at that page; this stops TalkBack and VoiceOver reaching past it too.
 */
fun Modifier.hiddenFromAccessibility(hidden: Boolean): Modifier =
    if (hidden) this.clearAndSetSemantics {} else this
