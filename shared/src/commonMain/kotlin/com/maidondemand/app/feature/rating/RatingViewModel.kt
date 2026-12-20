package com.maidondemand.app.feature.rating

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.store.BookingRatings
import com.maidondemand.core.store.PendingRating
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.store.VisitRating
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A rating being written: 1 to 5 stars, any of the server's tags, an optional comment. */
data class RatingDraft(
    val bookingId: String,
    val occurrenceId: String,
    val maidName: String?,
    val tagOptions: List<String> = emptyList(),
    val stars: Int = 0,
    val tags: Set<String> = emptySet(),
    val comment: String = "",
    val busy: Boolean = false,
    val error: String? = null,
) {
    val canSend: Boolean get() = !busy && stars in 1..5
}

data class RatingUiState(
    /** One booking's done visits and their ratings (the booking page); null on Home. */
    val booking: Load<BookingRatings>? = null,
    /** Visits waiting for a rating (Home); empty on the booking page. */
    val pending: List<PendingRating> = emptyList(),
    val draft: RatingDraft? = null,
    /** A rating was just sent: thank them. */
    val thanked: Boolean = false,
)

/**
 * Rating visits, once each and within the server's window. With a [bookingId] (the booking page) it loads that
 * booking's done visits; without one (Home) it loads the visits still to rate, most recent first.
 */
class RatingViewModel(private val api: RelationshipApi, private val bookingId: String? = null) : ViewModel() {
    private val _state = MutableStateFlow(RatingUiState(booking = bookingId?.let { Load.Loading }))
    val state: StateFlow<RatingUiState> = _state.asStateFlow()

    init {
        load()
    }

    /** Quietly: a failure keeps what was shown (Home just shows no prompt). */
    fun load() {
        viewModelScope.launch {
            if (bookingId != null) {
                val booking = try {
                    Load.Ready(api.bookingRatings(bookingId))
                } catch (e: ApiError) {
                    _state.value.booking.takeIf { it is Load.Ready } ?: Load.Failed(e)
                }
                _state.update { it.copy(booking = booking) }
            } else {
                try {
                    val pending = api.pendingRatings()
                    _state.update { it.copy(pending = pending) }
                } catch (_: ApiError) {
                }
            }
        }
    }

    /** From the booking page, which already has the tags. */
    fun rate(visit: VisitRating) {
        val booking = _state.value.booking?.valueOrNull ?: return
        if (!visit.canRate) return
        _state.update {
            it.copy(draft = RatingDraft(booking.bookingId, visit.occurrenceId, booking.maidName, booking.tagOptions), thanked = false)
        }
    }

    /** From Home's prompt: the tags come with the booking's ratings, fetched as the sheet opens. */
    fun rate(pending: PendingRating) {
        _state.update { it.copy(draft = RatingDraft(pending.bookingId, pending.occurrenceId, pending.maidName), thanked = false) }
        viewModelScope.launch {
            val tags = try {
                api.bookingRatings(pending.bookingId).tagOptions
            } catch (_: ApiError) {
                emptyList() // Stars and a comment still work.
            }
            editDraft { if (it.occurrenceId == pending.occurrenceId) it.copy(tagOptions = tags) else it }
        }
    }

    fun setStars(stars: Int) = editDraft { it.copy(stars = stars.coerceIn(1, 5), error = null) }

    fun toggleTag(tag: String) = editDraft { it.copy(tags = if (tag in it.tags) it.tags - tag else it.tags + tag, error = null) }

    fun setComment(text: String) = editDraft { it.copy(comment = text.take(MAX_COMMENT), error = null) }

    fun close() {
        if (_state.value.draft?.busy != true) _state.update { it.copy(draft = null) }
    }

    /** Double-tap safe; the server keeps one rating per visit, so a resend is refused rather than counted twice. */
    fun send() {
        val draft = _state.value.draft ?: return
        if (!draft.canSend) return
        editDraft { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                // Tags keep the server's order, whatever order they were tapped in.
                val tags = draft.tagOptions.filter { it in draft.tags }
                api.rateVisit(draft.bookingId, draft.occurrenceId, draft.stars, tags, draft.comment.trim())
                _state.update { it.copy(draft = null, thanked = true) }
                load()
            } catch (e: ApiError) {
                editDraft { it.copy(busy = false, error = e.userMessage()) }
            }
        }
    }

    private fun editDraft(change: (RatingDraft) -> RatingDraft) = _state.update { s -> s.copy(draft = s.draft?.let(change)) }

    companion object {
        const val MAX_COMMENT = 300
    }
}
