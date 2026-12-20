package com.maidondemand.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Spacing

/**
 * One quiet line that says something is happening live, such as "Sharing your location with the customer": a green
 * dot that pulses while [live], or a grey one with the reason when it isn't. Screen readers hear the line again when
 * it changes, so the professional learns that sharing stopped without looking.
 */
@Composable
fun LiveStatusLine(text: String, live: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            if (live) {
                val pulse = rememberInfiniteTransition(label = "live")
                val grow by pulse.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
                    label = "ring",
                )
                Box(
                    Modifier.size(16.dp)
                        .graphicsLayer {
                            scaleX = 0.5f + grow / 2
                            scaleY = 0.5f + grow / 2
                            alpha = 1f - grow
                        }
                        .clip(CircleShape)
                        .background(Palette.Leaf.copy(alpha = 0.35f)),
                )
            }
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (live) Palette.Leaf else Palette.Muted))
        }
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (live) Palette.LeafDeep else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}
