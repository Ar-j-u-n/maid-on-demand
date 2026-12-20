package com.maidondemand.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.app.feature.place.PlacePreference
import com.maidondemand.app.store.Storefront
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.data.ConnectivityMonitor
import com.maidondemand.core.data.awaitOnline
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Cities
import com.maidondemand.core.store.Catalogue
import com.maidondemand.core.store.HomeContent
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.ui.Load
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val place: Address? = null,
    /** The server's home page for the place. Kept while a fresh one loads, so nothing flickers. */
    val home: Load<HomeContent> = Load.Loading,
    /** The services there, from the phone's copy at once and then fresh from the server. */
    val catalogue: Catalogue? = null,
    /** True while a reload the customer asked for by pulling the page down is in flight. */
    val refreshing: Boolean = false,
)

/** Home follows the chosen address: the server's page and services for its city. */
class HomeViewModel(
    private val storefront: Storefront,
    private val store: StoreApi,
    private val place: PlacePreference,
    private val connectivity: ConnectivityMonitor,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeUiState(place = place.current.value))
    val state: StateFlow<HomeUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            place.current.map { it?.cityId to it?.id }.distinctUntilChanged().collect { load() }
        }
    }

    /** Fresh words and figures (the Money badge changes after a top-up); the page stays up meanwhile. */
    fun refresh() = load()

    /** The customer pulled the page down: load it again and show the spinner until it is back. */
    fun pull() {
        _state.update { it.copy(refreshing = true) }
        load()
    }

    private fun load() {
        val address = place.current.value
        val cityId = address?.cityId ?: Cities.DEFAULT.id
        _state.update { s ->
            val sameCity = s.place?.cityId == address?.cityId
            s.copy(
                place = address,
                catalogue = storefront.catalogue(cityId),
                home = if (sameCity && s.home is Load.Ready) s.home else Load.Loading,
            )
        }
        job?.cancel()
        job = viewModelScope.launch {
            launch {
                runCatching { storefront.refreshCatalogue(cityId) }.onSuccess { fresh -> _state.update { it.copy(catalogue = fresh) } }
            }
            while (true) {
                try {
                    val home = store.home(cityId, address?.id?.takeIf { it.isNotBlank() })
                    _state.update { it.copy(home = Load.Ready(home), refreshing = false) }
                    return@launch
                } catch (e: ApiError) {
                    _state.update { it.copy(home = if (it.home is Load.Ready) it.home else Load.Failed(e), refreshing = false) }
                    if (e !is ApiError.Offline) return@launch
                    connectivity.awaitOnline()
                }
            }
        }
    }
}
