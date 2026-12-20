package com.maidondemand.app.feature.rating

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.store.FavouritePro
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.ui.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FavouritesUiState(
    val favourites: List<FavouritePro> = emptyList(),
    /** A professional being kept or forgotten right now. */
    val changing: String? = null,
    val error: String? = null,
) {
    fun isFavourite(maidId: String?): Boolean = maidId != null && favourites.any { it.maidId == maidId }
}

/** The customer's favourite professionals: shown on Home to book again, kept or forgotten from a past booking. */
class FavouritesViewModel(private val api: RelationshipApi) : ViewModel() {
    private val _state = MutableStateFlow(FavouritesUiState())
    val state: StateFlow<FavouritesUiState> = _state.asStateFlow()

    init {
        load()
    }

    /** Quietly: Home just shows no list if it fails. */
    fun load() {
        viewModelScope.launch {
            try {
                val list = api.favourites()
                _state.update { it.copy(favourites = list) }
            } catch (_: ApiError) {
            }
        }
    }

    /** Keeps [maidId] when [favourite], else forgets them. One change at a time. */
    fun set(maidId: String, favourite: Boolean) {
        if (_state.value.changing != null) return
        _state.update { it.copy(changing = maidId, error = null) }
        viewModelScope.launch {
            try {
                val list = api.setFavourite(maidId, favourite)
                _state.update { it.copy(favourites = list, changing = null) }
            } catch (e: ApiError) {
                _state.update { it.copy(changing = null, error = e.userMessage()) }
            }
        }
    }
}
