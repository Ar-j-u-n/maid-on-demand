package com.maidondemand.app.feature.pros

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.app.feature.place.PlacePreference
import com.maidondemand.app.navigation.ResultsRoute
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.ProfessionalDetail
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.data.CatalogRepository
import com.maidondemand.core.data.ConnectivityMonitor
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.TimeOfDay
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.today
import com.maidondemand.core.ui.Load
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

// Choosing a professional yourself: search, who matches, one professional's day. Paying is in ReviewPayViewModel.

/** How many days ahead a customer can book: today and the next six. */
const val BOOKABLE_DAYS = 7

/** The days a customer can pick, starting today (IST). */
fun bookableDays(today: LocalDate): List<LocalDate> = List(BOOKABLE_DAYS) { today.plus(it, DateTimeUnit.DAY) }

/** The search as a route: every field as text, so it survives process death. */
fun SearchQuery.toRoute(): ResultsRoute = ResultsRoute(
    city = cityId,
    service = service.name,
    date = date.toString(),
    timeOfDay = timeOfDay?.name,
    minRating = minRating?.toString(),
    maxPrice = maxPrice?.toString(),
    area = area,
)

/** The route's search again; null if it can't be read (an app update renamed something). */
fun ResultsRoute.toQuery(): SearchQuery? = runCatching {
    SearchQuery(
        cityId = city,
        service = ServiceType.valueOf(service),
        date = LocalDate.parse(date),
        timeOfDay = timeOfDay?.let(TimeOfDay::valueOf),
        minRating = minRating?.toDouble(),
        maxPrice = maxPrice?.toInt(),
        area = area?.takeIf { it.isNotBlank() },
    )
}.getOrNull()

/** The search form. [day] counts days after today; a null filter means "any". */
data class SearchForm(
    val area: String = "",
    val service: ServiceType = ServiceType.CLEANING,
    val day: Int = 0,
    val timeOfDay: TimeOfDay? = null,
    val minRating: Double? = null,
    val maxPrice: Int? = null,
)

data class SearchUiState(val form: SearchForm, val cityId: String, val days: List<LocalDate>)

/**
 * The search form, step 1 of choosing a professional. Starts in the customer's area (from their address) and
 * city, today, for [service] when a service page opened it. Every choice is kept across process death.
 */
class SearchViewModel(
    place: PlacePreference,
    clock: AppClock,
    private val saved: SavedStateHandle,
    service: ServiceType? = null,
) : ViewModel() {
    private val cityId = place.current.value?.cityId ?: Cities.DEFAULT.id
    private val days = bookableDays(clock.today())

    private val _state = MutableStateFlow(
        SearchUiState(
            form = SearchForm(
                area = saved[KEY_AREA] ?: place.current.value?.area.orEmpty(),
                service = saved.get<String>(KEY_SERVICE)?.let(::serviceOrNull) ?: service ?: ServiceType.CLEANING,
                day = (saved[KEY_DAY] ?: 0).coerceIn(0, BOOKABLE_DAYS - 1),
                timeOfDay = saved.get<String>(KEY_TIME)?.let { runCatching { TimeOfDay.valueOf(it) }.getOrNull() },
                minRating = saved[KEY_RATING],
                maxPrice = saved[KEY_PRICE],
            ),
            cityId = cityId,
            days = days,
        ),
    )
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    fun setArea(area: String) = edit { it.copy(area = area.take(MAX_AREA)) }
    fun setService(service: ServiceType) = edit { it.copy(service = service) }
    fun setDay(day: Int) = edit { it.copy(day = day.coerceIn(0, BOOKABLE_DAYS - 1)) }
    fun setTimeOfDay(timeOfDay: TimeOfDay?) = edit { it.copy(timeOfDay = timeOfDay) }
    fun setMinRating(rating: Double?) = edit { it.copy(minRating = rating) }
    fun setMaxPrice(price: Int?) = edit { it.copy(maxPrice = price) }

    /** The search to run, as the server takes it. */
    fun query(): SearchQuery {
        val f = _state.value.form
        return SearchQuery(
            cityId = cityId,
            service = f.service,
            date = days[f.day],
            timeOfDay = f.timeOfDay,
            minRating = f.minRating,
            maxPrice = f.maxPrice,
            area = f.area.trim().ifBlank { null },
        )
    }

    private fun edit(change: (SearchForm) -> SearchForm) {
        val form = change(_state.value.form)
        _state.update { it.copy(form = form) }
        saved[KEY_AREA] = form.area
        saved[KEY_SERVICE] = form.service.name
        saved[KEY_DAY] = form.day
        saved[KEY_TIME] = form.timeOfDay?.name
        saved[KEY_RATING] = form.minRating
        saved[KEY_PRICE] = form.maxPrice
    }

    companion object {
        /** The rating and price filters offered as chips, besides "any". */
        val RATINGS = listOf(4.0, 4.5)
        val PRICES = listOf(300, 400, 500)

        private const val MAX_AREA = 60
        private const val KEY_AREA = "find.area"
        private const val KEY_SERVICE = "find.service"
        private const val KEY_DAY = "find.day"
        private const val KEY_TIME = "find.time"
        private const val KEY_RATING = "find.rating"
        private const val KEY_PRICE = "find.price"
    }
}

/** A service type by name, or null for one this app doesn't know. */
fun serviceOrNull(name: String): ServiceType? = ServiceType.entries.firstOrNull { it.name == name }

/**
 * Who matches the search, step 2: earliest first, those from the customer's area before others. [load] is quiet
 * when a list is already up (coming back from a profile); [pull] shows the spinner. Loads again by itself when the
 * phone is back online after a failure.
 */
class ResultsViewModel(
    val query: SearchQuery,
    private val catalog: CatalogRepository,
    connectivity: ConnectivityMonitor,
) : ViewModel() {
    private val _state = MutableStateFlow<Load<List<SearchResult>>>(Load.Loading)
    val state: StateFlow<Load<List<SearchResult>>> = _state.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            connectivity.isOnline.drop(1).filter { it }.collect { if (_state.value is Load.Failed) load() }
        }
    }

    fun load() = fetch(pulled = false)

    fun pull() = fetch(pulled = true)

    private fun fetch(pulled: Boolean) {
        if (pulled) _refreshing.value = true
        if (job?.isActive == true) return
        if (_state.value !is Load.Ready) _state.value = Load.Loading
        job = viewModelScope.launch {
            _state.value = try {
                Load.Ready(catalog.search(query))
            } catch (e: ApiError) {
                if (_state.value is Load.Ready) _state.value else Load.Failed(e)
            } finally {
                _refreshing.value = false
            }
        }
    }
}

data class ProfessionalUiState(
    val date: LocalDate,
    val days: List<LocalDate>,
    val detail: Load<ProfessionalDetail>,
    /** Another day's times are loading; the profile stays up meanwhile. */
    val switching: Boolean = false,
    val refreshing: Boolean = false,
)

/**
 * One professional, step 3: who they are, their prices, and their open 60-minute visits on the chosen day. The
 * customer picks a time to review and pay. Coming back after a time was taken loads the day again, quietly.
 */
class ProfessionalViewModel(
    private val professionalId: String,
    val service: ServiceType,
    date: LocalDate,
    private val catalog: CatalogRepository,
    clock: AppClock,
    connectivity: ConnectivityMonitor,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val days = bookableDays(clock.today())
    private val _state = MutableStateFlow(
        ProfessionalUiState(
            date = saved.get<String>(KEY_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: date,
            days = days,
            detail = Load.Loading,
        ),
    )
    val state: StateFlow<ProfessionalUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            connectivity.isOnline.drop(1).filter { it }.collect { if (_state.value.detail is Load.Failed) load() }
        }
    }

    /** Loads the chosen day; quiet when the profile is already up. */
    fun load() = fetch(_state.value.date, pulled = false)

    fun pull() = fetch(_state.value.date, pulled = true)

    fun selectDate(date: LocalDate) {
        if (date == _state.value.date && _state.value.detail is Load.Ready) return
        saved[KEY_DATE] = date.toString()
        _state.update { it.copy(date = date, switching = it.detail is Load.Ready) }
        job?.cancel()
        fetch(date, pulled = false)
    }

    private fun fetch(date: LocalDate, pulled: Boolean) {
        if (pulled) _state.update { it.copy(refreshing = true) }
        if (job?.isActive == true) return
        if (_state.value.detail !is Load.Ready) _state.update { it.copy(detail = Load.Loading) }
        job = viewModelScope.launch {
            try {
                val detail = catalog.professional(professionalId, service, date)
                _state.update { it.copy(detail = Load.Ready(detail), switching = false, refreshing = false) }
            } catch (e: ApiError) {
                _state.update {
                    it.copy(
                        // A day that fails to load must not show the last day's times as this one's.
                        detail = if (it.detail is Load.Ready && !it.switching) it.detail else Load.Failed(e),
                        switching = false,
                        refreshing = false,
                    )
                }
            }
        }
    }

    private companion object {
        const val KEY_DATE = "pro.date"
    }
}
