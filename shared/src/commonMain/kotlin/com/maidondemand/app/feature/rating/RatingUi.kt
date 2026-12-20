package com.maidondemand.app.feature.rating

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.ui.words
import com.maidondemand.core.store.Copy
import com.maidondemand.core.store.FavouritePro
import com.maidondemand.core.store.VisitRating
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.ChipGroup
import com.maidondemand.design.components.ChoiceChip
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.InfoCard
import com.maidondemand.design.components.Notice
import com.maidondemand.design.components.RatingBadge
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.StarRatingInput
import com.maidondemand.design.components.SummaryCard
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.ToggleRow
import com.maidondemand.design.components.Tone
import com.maidondemand.design.theme.Spacing
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** The sheet for rating one visit: stars, then tags and a comment if they like. Shown while a draft is open. */
@Composable
fun RateVisitSheet(viewModel: RatingViewModel) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val draft = state.draft ?: return
    FormSheet(
        title = draft.maidName?.let { t("rating.sheet.titleNamed", "name" to it) } ?: t["rating.sheet.title"],
        message = t["rating.sheet.message"],
        confirmLabel = t["rating.sheet.send"],
        onConfirm = viewModel::send,
        onDismiss = viewModel::close,
        busy = draft.busy,
        error = draft.error,
        confirmEnabled = draft.canSend,
        dismissLabel = t["rating.sheet.later"],
    ) {
        StarRatingInput(draft.stars, viewModel::setStars, enabled = !draft.busy, label = t["rating.sheet.stars"])
        if (draft.tagOptions.isNotEmpty()) {
            ChipGroup {
                draft.tagOptions.forEach { tag ->
                    ChoiceChip(tag, selected = tag in draft.tags, onClick = { viewModel.toggleTag(tag) }, enabled = !draft.busy)
                }
            }
        }
        AppTextField(
            draft.comment,
            viewModel::setComment,
            t["rating.sheet.comment"],
            placeholder = t["rating.sheet.commentHint"],
            help = t("rating.sheet.commentCount", "count" to draft.comment.length, "max" to RatingViewModel.MAX_COMMENT),
            enabled = !draft.busy,
        )
    }
}

/**
 * On a booking: each done visit's rating, or a card to rate it while it still can be; and keeping the professional
 * as a favourite. Nothing until a visit is done.
 */
@Composable
fun BookingRatingSection(rating: RatingViewModel, favourites: FavouritesViewModel, zone: TimeZone) {
    val t = words()
    val state by rating.state.collectAsStateWithLifecycle()
    val favState by favourites.state.collectAsStateWithLifecycle()
    val booking = state.booking?.valueOrNull ?: return
    if (booking.visits.isEmpty()) return
    RateVisitSheet(rating)
    if (state.thanked) Notice(t["rating.thanks.title"], t["rating.thanks.body"], Tone.Positive)
    booking.visits.forEach { visit -> VisitRatingCard(t, visit, zone, onRate = { rating.rate(visit) }) }
    val maidId = booking.maidId ?: return
    val name = booking.maidName ?: t["rating.professional"]
    SurfaceCard {
        ToggleRow(
            t("favourite.toggle", "name" to name),
            t["favourite.toggle.detail"],
            checked = favState.isFavourite(maidId),
            onCheckedChange = { favourites.set(maidId, it) },
            enabled = favState.changing == null,
        )
        favState.error?.let { BodyText(it, small = true) }
    }
}

@Composable
private fun VisitRatingCard(t: Copy, visit: VisitRating, zone: TimeZone, onRate: () -> Unit) {
    val stars = visit.stars
    when {
        stars != null -> InfoCard(
            title = t("rating.given", "stars" to stars),
            icon = AppIcons.Star,
            subtitle = visit.tags.joinToString(", ").ifBlank { null },
        ) { visit.comment?.takeIf { it.isNotBlank() }?.let { BodyText(it, small = true) } }
        visit.canRate -> InfoCard(
            title = t["rating.prompt.title"],
            icon = AppIcons.Star,
            subtitle = day(visit.rateBy, zone)?.let { t("rating.prompt.by", "date" to it) },
            onClick = onRate,
            trailing = { SmallButton(t["rating.prompt.action"], onClick = onRate) },
        )
        else -> Unit // Too late to rate, and never rated: nothing to show.
    }
}

/** Home: the latest visit waiting for a rating. Nothing when there is none. */
@Composable
fun PendingRatingPrompt(viewModel: RatingViewModel) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    RateVisitSheet(viewModel)
    if (state.thanked) Notice(t["rating.thanks.title"], t["rating.thanks.body"], Tone.Positive)
    val next = state.pending.firstOrNull() ?: return
    InfoCard(
        title = next.maidName?.let { t("rating.home.titleNamed", "name" to it) } ?: t["rating.prompt.title"],
        icon = AppIcons.Star,
        subtitle = next.title.ifBlank { null },
        onClick = { viewModel.rate(next) },
        trailing = { SmallButton(t["rating.prompt.action"], onClick = { viewModel.rate(next) }) },
    )
}

/** Home: favourite professionals, each with "Book them again". Nothing until there is one. */
@Composable
fun YourProfessionals(viewModel: FavouritesViewModel, zone: TimeZone, onBookAgain: (FavouritePro) -> Unit) {
    val t = words()
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.favourites.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SectionTitle(t["favourite.home.title"])
        state.favourites.forEach { pro ->
            SummaryCard(
                title = pro.name,
                subtitle = day(pro.lastVisit, zone)?.let { t("favourite.home.lastVisit", "date" to it) } ?: t["favourite.home.subtitle"],
                avatarName = pro.name,
                meta = pro.ratingLabel?.let { label -> { RatingBadge(label) } },
                footer = {
                    if (pro.bookable && pro.lastItems.isNotEmpty()) {
                        SmallButton(t["favourite.home.bookAgain"], onClick = { onBookAgain(pro) }, icon = AppIcons.Refresh)
                    } else {
                        BodyText(t["favourite.home.unavailable"], small = true)
                    }
                },
            )
        }
    }
}

private fun day(iso: String?, zone: TimeZone): String? =
    iso?.let { runCatching { Instant.parse(it) }.getOrNull() }?.let { IstFormat.date(it.toLocalDateTime(zone).date) }
