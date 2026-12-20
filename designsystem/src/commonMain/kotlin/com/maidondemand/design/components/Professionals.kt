package com.maidondemand.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

// Choosing a professional yourself: who can come (ProfessionalCard) and one professional's profile
// (ProfileHeader). Words and numbers come from the caller, already formatted.

/**
 * One professional in a list of who can come: their initials, name, rating with the review count, where they
 * are from ([place]), their [price] with a short [priceCaption] ("per visit"), and the first time that suits
 * ([earliest]) with how many more ([more]). The whole card opens them.
 */
@Composable
fun ProfessionalCard(
    name: String,
    ratingText: String,
    reviewCount: Int,
    price: String,
    earliest: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    place: String? = null,
    priceCaption: String? = null,
    more: String? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .flat(RoundedCornerShape(Radius.l))
            .pressable(onClick = onClick, role = Role.Button)
            .padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Avatar(name, size = 52.dp)
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                RatingBadge(ratingText, reviewCount)
                if (place != null) {
                    Text(place, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(Spacing.s))
            Column(horizontalAlignment = Alignment.End) {
                Text(price, style = MaterialTheme.typography.titleMedium.merge(Numeric), color = Palette.Ink)
                if (priceCaption != null) Text(priceCaption, style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
            }
        }
        Hairline()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Calendar, contentDescription = null, tint = Palette.Leaf, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text(
                earliest,
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = Palette.Leaf,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (more != null) {
                Spacer(Modifier.width(Spacing.s))
                Text(more, style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
            }
            Icon(AppIcons.Chevron, contentDescription = null, tint = Palette.Muted)
        }
    }
}

/**
 * The top of a professional's profile: initials, name, rating with the review count, where they are from, and
 * up to three [facts] side by side as value and label ("8 yrs" / "Experience").
 */
@Composable
fun ProfileHeader(
    name: String,
    ratingText: String,
    reviewCount: Int,
    modifier: Modifier = Modifier,
    place: String? = null,
    facts: List<Pair<String, String>> = emptyList(),
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(name, size = 72.dp)
            Spacer(Modifier.width(Spacing.l))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(name, style = MaterialTheme.typography.headlineSmall)
                RatingBadge(ratingText, reviewCount)
                if (place != null) Text(place, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
            }
        }
        if (facts.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                facts.take(3).forEach { (value, label) -> StatTile(value, label, Modifier.weight(1f)) }
            }
        }
    }
}
