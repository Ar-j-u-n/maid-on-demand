package com.maidondemand.app.feature.confirmation

import androidx.compose.ui.Alignment
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.Flow
import com.maidondemand.core.live.concerns
import com.maidondemand.core.live.LiveChange
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.maidondemand.app.feature.bookings.BookingCard
import com.maidondemand.app.feature.bookings.PartnerNotice
import com.maidondemand.app.ui.words
import com.maidondemand.design.components.ButtonPair
import com.maidondemand.design.components.FailedState
import com.maidondemand.design.components.AppScaffold
import com.maidondemand.design.components.HeroHeader
import com.maidondemand.design.components.LoadingState
import com.maidondemand.design.components.SuccessMark
import com.maidondemand.design.components.screen
import com.maidondemand.design.theme.Spacing
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.ui.Load
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.data.BookingRepository
import com.maidondemand.core.model.Booking
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.today
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The booking just made. Updates in place when its professional accepts, or it's handed on ([changes]). */
class ConfirmationViewModel(
    private val bookingId: String,
    private val bookings: BookingRepository,
    changes: Flow<LiveChange> = emptyFlow(),
) : ViewModel() {
    private val _booking = MutableStateFlow<Load<Booking>>(bookings.cached(bookingId)?.let { Load.Ready(it) } ?: Load.Loading)
    val booking: StateFlow<Load<Booking>> = _booking.asStateFlow()

    init {
        if (_booking.value !is Load.Ready) load()
        viewModelScope.launch {
            changes.filter { it.concerns(bookingId) }.collect {
                // In place, without a spinner: what's on screen stays if the reload fails.
                runCatching { bookings.booking(bookingId) }.onSuccess { _booking.value = Load.Ready(it) }
            }
        }
    }

    fun load() {
        _booking.value = Load.Loading
        viewModelScope.launch {
            _booking.value = try { Load.Ready(bookings.booking(bookingId)) } catch (e: ApiError) { Load.Failed(e) }
        }
    }
}

@Composable
fun ConfirmationScreen(viewModel: ConfirmationViewModel, clock: AppClock, onViewBookings: () -> Unit, onDone: () -> Unit) {
    val t = words()
    val state by viewModel.booking.collectAsStateWithLifecycle()
    AppScaffold { padding ->
        when (val s = state) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> FailedState(s.isOffline, s.message, onRetry = viewModel::load, modifier = Modifier.padding(padding))
            is Load.Ready -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding.screen()),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                // The moment itself sits centred: the mark, "You're booked" and who comes when. The facts below stay left.
                SuccessMark(Modifier.align(Alignment.CenterHorizontally).padding(top = Spacing.xl))
                val booking = s.value
                // The server's own label for when; the app's format only if it sent none.
                val whenLabel = booking.display?.whenLabel ?: IstFormat.visit(booking.startAt, booking.endAt, clock.zone, clock.today())
                HeroHeader(
                    t["confirm.title"],
                    t("confirm.arrival", "name" to booking.professionalName, "when" to whenLabel),
                    centered = true,
                )
                PartnerNotice(s.value, clock.now())
                BookingCard(s.value, clock.now(), clock.zone)
                ButtonPair(t["confirm.viewBookings"], onViewBookings, t["confirm.bookAnother"], onDone)
            }
        }
    }
}
