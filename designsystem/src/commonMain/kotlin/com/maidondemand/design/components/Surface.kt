package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette

/**
 * The one material of both apps: white with a hairline edge, on the grey page. Selected turns mint with a leaf
 * edge, so a choice reads at a glance.
 */
fun Modifier.flat(shape: RoundedCornerShape, selected: Boolean = false): Modifier =
    clip(shape)
        .background(if (selected) Palette.Mint else androidx.compose.ui.graphics.Color.White)
        .border(if (selected) 1.5.dp else 1.dp, if (selected) Palette.Leaf else Palette.Line, shape)

/** A grey well, for an illustration's backdrop or a control that sits inside a card. */
fun Modifier.well(shape: RoundedCornerShape): Modifier = clip(shape).background(Palette.Well)
