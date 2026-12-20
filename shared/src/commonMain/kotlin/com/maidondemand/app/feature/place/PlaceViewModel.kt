package com.maidondemand.app.feature.place

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.data.PlacesRepository
import com.maidondemand.core.location.Located
import com.maidondemand.core.location.PlaceFinder
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.AddressLabel
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.store.PlaceQuery
import com.maidondemand.core.store.ResolvedPlace
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.ui.Load
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Where the customer wants help now: one of their addresses, remembered across launches. Home, the cart and
 * the prices all follow it.
 */
class PlacePreference(private val store: KeyValueStore) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _current = MutableStateFlow(load())
    val current: StateFlow<Address?> = _current.asStateFlow()

    val cityId: String get() = _current.value?.cityId ?: Cities.DEFAULT.id

    fun set(address: Address) {
        store.putString(KEY, json.encodeToString(Address.serializer(), address))
        _current.value = address
    }

    fun clear() {
        store.remove(KEY)
        _current.value = null
    }

    private fun load(): Address? = store.getString(KEY)?.let { runCatching { json.decodeFromString(Address.serializer(), it) }.getOrNull() }

    private companion object {
        const val KEY = "address"
    }
}

/** The details form, after the pin is placed: what the customer types on top of what the map found. */
data class AddressDraft(
    val id: String = "",
    val label: AddressLabel = AddressLabel.HOME,
    val house: String = "",
    val street: String = "",
    val area: String = "",
    val landmark: String = "",
    val pincode: String = "",
    val cityId: String = "",
    val cityName: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
) {
    fun toAddress() = Address(id, label, house.trim(), street.trim(), area.trim(), landmark.trim(), cityId, pincode.trim(), lat, lng)

    companion object {
        fun of(a: Address) = AddressDraft(
            a.id, a.label, a.house, a.street, a.area, a.landmark, a.pincode, a.cityId, a.city?.name.orEmpty(), a.lat, a.lng,
        )
    }
}

/**
 * The map: where it points ([target]), what the server made of the point under the pin ([place]), and
 * whether that is still being worked out.
 */
data class MapState(
    val target: LatLng,
    /**
     * Goes up each time the map should go to [target], so "Locate me" moves it back even when the phone
     * gives the same point as last time (a target equal to the old one is not a change on its own).
     */
    val move: Int = 0,
    val place: ResolvedPlace? = null,
    val resolving: Boolean = false,
    /** The server couldn't be asked; the customer can still move the pin and try again. */
    val failed: String? = null,
)

data class PlaceUiState(
    val current: Address? = null,
    val saved: Load<List<Address>> = Load.Loading,
    val cities: List<CityStatus> = emptyList(),
    val locating: Boolean = false,
    /** Which kind of location problem, as a word key: "denied", "off" or "failed". */
    val locateProblem: String? = null,
    val map: MapState? = null,
    val draft: AddressDraft? = null,
    /** The server's sentence for each field it refused. */
    val fieldErrors: Map<String, String> = emptyMap(),
    val draftError: String? = null,
    val saving: Boolean = false,
    /** Cities (or "pincode" when no city) this customer asked to hear about. */
    val waitlisted: Set<String> = emptySet(),
    val waitlistError: String? = null,
    /** Set once an address is saved from the map, so the map page can close. */
    val savedFromMap: Boolean = false,
) {
    /** Null until the city list is in; then whether anyone works in [cityId]. */
    fun served(cityId: String?): Boolean? = if (cities.isEmpty()) null else cities.any { it.city.id == cityId && it.served }
}

/**
 * Addresses: choose one of the saved ones, or place a pin on the map (from the phone's location or by
 * dragging) and add the flat number. The server decides which city a point is in, whether it's served and
 * whether an address is complete.
 */
class PlaceViewModel(
    private val places: PlacesRepository,
    private val preference: PlacePreference,
    private val finder: PlaceFinder,
    private val store: StoreApi,
    private val fallback: () -> LatLng,
) : ViewModel() {
    private val _state = MutableStateFlow(PlaceUiState(current = preference.current.value))
    val state: StateFlow<PlaceUiState> = _state.asStateFlow()
    private var locateJob: Job? = null
    private var resolveJob: Job? = null

    init {
        viewModelScope.launch { preference.current.collect { now -> _state.update { it.copy(current = now) } } }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching { places.cities() }.onSuccess { list -> _state.update { it.copy(cities = list) } }
        }
        viewModelScope.launch {
            val saved = try {
                Load.Ready(places.addresses())
            } catch (e: ApiError) {
                Load.Failed(e)
            }
            _state.update { it.copy(saved = saved) }
            val list = (saved as? Load.Ready)?.value ?: return@launch
            val current = preference.current.value
            when {
                // A returning customer (new phone, cleared app) starts at an address they already saved.
                current == null -> list.firstOrNull()?.let(::choose)
                // The remembered address was deleted (on another phone, or by support): don't keep sending it.
                current.id.isNotBlank() && list.none { it.id == current.id } ->
                    list.firstOrNull()?.let(::choose) ?: preference.clear()
            }
        }
    }

    fun choose(address: Address) {
        preference.set(address)
    }

    /**
     * Asks the phone where it is, then opens the map there. [onFound] is called when the map should be
     * shown (the caller navigates to it).
     */
    fun locate(onFound: () -> Unit) {
        if (locateJob?.isActive == true) return
        _state.update { it.copy(locating = true, locateProblem = null) }
        locateJob = viewModelScope.launch {
            val result = finder.locate()
            when (result) {
                is Located.Found -> {
                    val p = result.place
                    val at = if (p.lat != null && p.lng != null) LatLng(p.lat!!, p.lng!!) else startPoint()
                    _state.update {
                        // An open map keeps showing what the pin is on until it settles at the new point.
                        val map = it.map?.let { open -> open.copy(target = at, move = open.move + 1) } ?: MapState(at)
                        it.copy(locating = false, map = map, draft = null, savedFromMap = false)
                    }
                    onFound()
                }
                Located.Denied -> _state.update { it.copy(locating = false, locateProblem = "denied") }
                Located.Off -> _state.update { it.copy(locating = false, locateProblem = "off") }
                Located.Failed -> _state.update { it.copy(locating = false, locateProblem = "failed") }
            }
        }
    }

    /** Opens the map without the phone's location: at the current address, else the server's default. */
    fun openMap() = _state.update { it.copy(map = MapState(startPoint()), draft = null, locateProblem = null, savedFromMap = false) }

    private fun startPoint(): LatLng {
        val current = _state.value.current
        return if (current?.lat != null && current.lng != null) LatLng(current.lat!!, current.lng!!) else fallback()
    }

    /** The map stopped moving at [lat], [lng]: ask what's there. */
    fun pinMoved(lat: Double, lng: Double) {
        _state.update { s -> s.copy(map = s.map?.copy(resolving = true, failed = null)) }
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            val found = finder.describe(lat, lng)
            val query = PlaceQuery(lat, lng, found?.street, found?.area, found?.cityName, found?.pincode)
            try {
                val place = store.resolvePlace(query)
                _state.update { s -> s.copy(map = s.map?.copy(place = place, resolving = false)) }
            } catch (e: ApiError) {
                _state.update { s -> s.copy(map = s.map?.copy(resolving = false, failed = e.message)) }
            }
        }
    }

    /** "Confirm location": the details form, filled with what the map found. */
    fun confirmPin() = _state.update { s ->
        val place = s.map?.place ?: return@update s
        s.copy(
            draft = AddressDraft(
                street = place.street,
                area = place.area,
                pincode = place.pincode,
                cityId = place.cityId.orEmpty(),
                cityName = place.cityName.orEmpty(),
                lat = place.lat,
                lng = place.lng,
            ),
            fieldErrors = emptyMap(),
            draftError = null,
        )
    }

    fun closeMap() = _state.update { it.copy(map = null, draft = null, fieldErrors = emptyMap(), draftError = null) }

    fun edit(address: Address) = _state.update { it.copy(draft = AddressDraft.of(address), fieldErrors = emptyMap(), draftError = null) }

    fun closeDraft() = _state.update { it.copy(draft = null, fieldErrors = emptyMap(), draftError = null, saving = false) }

    fun editDraft(field: String, change: (AddressDraft) -> AddressDraft) = _state.update { s ->
        val before = s.draft ?: return@update s
        s.copy(draft = change(before), fieldErrors = s.fieldErrors - field, draftError = null)
    }

    /** Saves the address on the account and makes it the current place. The server checks it. */
    fun save() {
        val draft = _state.value.draft ?: return
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, draftError = null, fieldErrors = emptyMap()) }
        viewModelScope.launch {
            try {
                val saved = places.save(draft.toAddress())
                preference.set(saved)
                _state.update { s ->
                    val list = s.saved.valueOrNull.orEmpty()
                    s.copy(
                        saving = false,
                        draft = null,
                        savedFromMap = s.map != null,
                        map = null,
                        saved = Load.Ready(listOf(saved) + list.filter { it.id != saved.id }),
                    )
                }
            } catch (e: ApiError.Invalid) {
                _state.update { it.copy(saving = false, fieldErrors = e.fields, draftError = e.message.takeIf { _ -> e.fields.isEmpty() }) }
            } catch (e: ApiError) {
                _state.update { it.copy(saving = false, draftError = e.message) }
            }
        }
    }

    fun mapClosed() = _state.update { it.copy(savedFromMap = false) }

    fun delete(address: Address) {
        viewModelScope.launch {
            try {
                places.delete(address.id)
                _state.update { s -> s.copy(saved = Load.Ready(s.saved.valueOrNull.orEmpty().filter { it.id != address.id })) }
            } catch (e: ApiError) {
                _state.update { it.copy(draftError = e.message) }
            }
        }
    }

    /** "Tell me when you open here." */
    fun notifyMe(cityId: String?, pincode: String) {
        viewModelScope.launch {
            try {
                places.notifyMe(cityId, pincode)
                _state.update { it.copy(waitlisted = it.waitlisted + key(cityId, pincode), waitlistError = null) }
            } catch (e: ApiError) {
                _state.update { it.copy(waitlistError = e.message) }
            }
        }
    }

    fun onWaitlist(cityId: String?, pincode: String): Boolean = key(cityId, pincode) in _state.value.waitlisted

    private fun key(cityId: String?, pincode: String) = cityId?.takeIf { it.isNotBlank() } ?: pincode.trim()
}
