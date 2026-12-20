package com.maidondemand.partner

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.partner.HouseholdRatingApi
import com.maidondemand.core.partner.Job
import com.maidondemand.design.components.AppIcons
import com.maidondemand.design.components.AppTextField
import com.maidondemand.design.components.FormSheet
import com.maidondemand.design.components.InfoCard
import com.maidondemand.design.components.SmallButton
import com.maidondemand.design.components.StarRatingInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HouseholdRatingState(
    /** Visits already rated, so the card says so instead of asking again. */
    val rated: Set<String> = emptySet(),
    val open: Boolean = false,
    val stars: Int = 0,
    val note: String = "",
    val busy: Boolean = false,
    val error: String? = null,
) {
    val canSend: Boolean get() = !busy && stars in 1..5
}

/**
 * The professional rates the household after a done visit: stars and an optional private note. Only admins see it;
 * it helps them look after professionals. Once per visit.
 */
class HouseholdRatingViewModel(
    private val api: HouseholdRatingApi,
    private val maidId: String,
    private val bookingId: String,
) : ViewModel() {
    private val _state = MutableStateFlow(HouseholdRatingState())
    val state: StateFlow<HouseholdRatingState> = _state.asStateFlow()

    init {
        load()
    }

    /** Quietly: without the list the card still asks, and the server refuses a second rating. */
    fun load() {
        viewModelScope.launch {
            try {
                val rated = api.householdRated(maidId).toSet()
                _state.update { it.copy(rated = rated) }
            } catch (_: ApiError) {
            }
        }
    }

    fun open() = _state.update { it.copy(open = true, stars = 0, note = "", error = null) }

    fun setStars(stars: Int) = _state.update { it.copy(stars = stars.coerceIn(1, 5), error = null) }

    fun setNote(text: String) = _state.update { it.copy(note = text.take(MAX_NOTE), error = null) }

    fun close() {
        if (!_state.value.busy) _state.update { it.copy(open = false) }
    }

    fun send(visitId: String) {
        val s = _state.value
        if (!s.canSend) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                api.rateHousehold(bookingId, visitId, s.stars, s.note)
                _state.update { it.copy(busy = false, open = false, rated = it.rated + visitId) }
            } catch (e: ApiError) {
                _state.update { it.copy(busy = false, error = e.partnerMessage()) }
            }
        }
    }

    companion object {
        const val MAX_NOTE = 300
    }
}

/** On a done visit: rate the household, or a note that it's rated. Nothing before the visit is done. */
@Composable
internal fun HouseholdRatingCard(viewModel: HouseholdRatingViewModel, job: Job) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (job.completedAt == null) return
    if (job.visitId in state.rated) {
        InfoCard(title = "You rated this household", icon = AppIcons.Done, subtitle = "Only the support team sees it.")
        return
    }
    InfoCard(
        title = "Rate the household",
        icon = AppIcons.Star,
        subtitle = "How was it to work there? Only the support team sees it.",
        onClick = viewModel::open,
        trailing = { SmallButton("Rate", onClick = viewModel::open) },
    )
    if (state.open) {
        FormSheet(
            title = "Rate the household",
            message = "Your rating is private: the customer never sees it.",
            confirmLabel = "Send rating",
            onConfirm = { viewModel.send(job.visitId) },
            onDismiss = viewModel::close,
            busy = state.busy,
            error = state.error,
            confirmEnabled = state.canSend,
            dismissLabel = "Later",
        ) {
            StarRatingInput(state.stars, viewModel::setStars, enabled = !state.busy, label = "Stars")
            AppTextField(
                state.note,
                viewModel::setNote,
                "Anything support should know? (optional)",
                help = "${state.note.length} of $MAX_NOTE characters",
                enabled = !state.busy,
            )
        }
    }
}

private const val MAX_NOTE = HouseholdRatingViewModel.MAX_NOTE
