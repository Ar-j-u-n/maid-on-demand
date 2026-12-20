package com.maidondemand.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette

/**
 * Five stars to rate something, 1 to 5; [stars] 0 is none picked yet. Each star is a 48 dp target read out as
 * "[label] 3 of 5" and marked selected when it is the one picked. Filled stars are marigold, the rest a quiet grey.
 */
@Composable
fun StarRatingInput(
    stars: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String = "Stars",
) {
    Row(modifier.alpha(if (enabled) 1f else 0.45f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (value in 1..5) {
            Box(
                Modifier
                    .size(48.dp)
                    .pressable(onClick = { onChange(value) }, enabled = enabled, role = Role.RadioButton)
                    .semantics {
                        contentDescription = "$label $value of 5"
                        selected = value == stars
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    AppIcons.Star,
                    contentDescription = null,
                    tint = if (value <= stars) Palette.Marigold else Palette.Line,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
    }
}
