package com.maidondemand.design.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

// Loading pages in the shape of what is coming: grey shapes with a moving sheen ([Skeleton]) where the
// content will be, so a page never shows old values first and never jumps when the real ones arrive.
// Screen readers hear "Loading" once for the whole shape.

/** The services grid on the home page: a heading and two rows of three tiles. */
@Composable
fun ServiceGridSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier.padding(horizontal = Spacing.screen).loadingLabel(),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Skeleton(Modifier.fillMaxWidth(0.6f).height(24.dp))
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                repeat(3) { Skeleton(Modifier.weight(1f).aspectRatio(0.72f), RoundedCornerShape(Radius.l)) }
            }
        }
    }
}

/** A list of bookings or jobs: [rows] rows of a picture, two lines and a small button, with hairlines between. */
@Composable
fun BookingListSkeleton(modifier: Modifier = Modifier, rows: Int = 4) {
    Column(modifier.fillMaxSize().padding(horizontal = Spacing.screen).loadingLabel()) {
        repeat(rows) { index ->
            if (index > 0) Hairline()
            Row(Modifier.fillMaxWidth().padding(vertical = Spacing.l), verticalAlignment = Alignment.Top) {
                Skeleton(Modifier.size(56.dp), RoundedCornerShape(Radius.m))
                Spacer(Modifier.width(Spacing.l))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Skeleton(Modifier.fillMaxWidth(0.7f).height(18.dp))
                    Skeleton(Modifier.fillMaxWidth(0.5f).height(14.dp))
                    Skeleton(Modifier.width(96.dp).height(32.dp), RoundedCornerShape(percent = 50))
                }
            }
        }
    }
}

/** Professionals who can come, while the list loads: [rows] cards shaped like [ProfessionalCard]. */
@Composable
fun ProfessionalListSkeleton(modifier: Modifier = Modifier, rows: Int = 3) {
    Column(
        modifier.fillMaxSize().padding(horizontal = Spacing.screen).loadingLabel(),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        repeat(rows) {
            SkeletonCard {
                Row(verticalAlignment = Alignment.Top) {
                    Skeleton(Modifier.size(52.dp), CircleShape)
                    Spacer(Modifier.width(Spacing.m))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Skeleton(Modifier.fillMaxWidth(0.6f).height(18.dp))
                        Skeleton(Modifier.fillMaxWidth(0.35f).height(14.dp))
                        Skeleton(Modifier.fillMaxWidth(0.45f).height(12.dp))
                    }
                    Skeleton(Modifier.width(56.dp).height(20.dp))
                }
                Skeleton(Modifier.fillMaxWidth(0.55f).height(16.dp))
            }
        }
    }
}

/**
 * A detail page (a booking, a visit): the main card with its status, who and when, then a few lines and a
 * second card, as the page will have them.
 */
@Composable
fun DetailSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(horizontal = Spacing.screen, vertical = Spacing.m).loadingLabel(),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        SkeletonCard {
            Skeleton(Modifier.width(110.dp).height(26.dp), RoundedCornerShape(percent = 50))
            Skeleton(Modifier.fillMaxWidth(0.75f).height(22.dp))
            Skeleton(Modifier.fillMaxWidth(0.55f).height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Skeleton(Modifier.size(44.dp), CircleShape)
                Spacer(Modifier.width(Spacing.m))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Skeleton(Modifier.fillMaxWidth(0.5f).height(16.dp))
                    Skeleton(Modifier.fillMaxWidth(0.35f).height(14.dp))
                }
            }
        }
        SkeletonCard {
            repeat(3) { Skeleton(Modifier.fillMaxWidth(if (it == 2) 0.6f else 1f).height(14.dp)) }
        }
        Skeleton(Modifier.fillMaxWidth().height(52.dp), RoundedCornerShape(Radius.m))
    }
}

@Composable
private fun SkeletonCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, Palette.Line, RoundedCornerShape(Radius.l))
            .padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) { content() }
}

private fun Modifier.loadingLabel() = semantics(mergeDescendants = true) { contentDescription = "Loading" }
