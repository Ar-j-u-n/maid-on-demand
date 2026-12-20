package com.maidondemand.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AddressLabel(val label: String) { HOME("Home"), WORK("Work"), OTHER("Other") }

/**
 * Where a visit happens. [house] is the flat or house number, [street] the building and street, [area] the
 * neighbourhood; [cityId] is one of [Cities]. [lat] and [lng] are set when it came from the phone's location.
 */
@Serializable
data class Address(
    val id: String = "",
    val label: AddressLabel = AddressLabel.HOME,
    val house: String,
    val street: String = "",
    val area: String,
    val landmark: String = "",
    val cityId: String,
    val pincode: String,
    val lat: Double? = null,
    val lng: Double? = null,
    /** The server's words for this address: "Home" and one full line. Null until the server has seen it. */
    val title: String? = null,
    val subtitle: String? = null,
) {
    val city: City? get() = Cities.byId(cityId)

    /** "Flat 2, Test Road, Indiranagar, Bengaluru 560038": what the professional reads. */
    fun line(): String = listOf(house, street, area, landmark.takeIf { it.isNotBlank() }?.let { "near $it" })
        .filterNot { it.isNullOrBlank() }
        .joinToString(", ") + ", " + (city?.name ?: cityId) + " " + pincode

    /** "Test Road, Indiranagar": the short line under the label in the home header. */
    fun short(): String = listOf(street, area).filter { it.isNotBlank() }.joinToString(", ").ifEmpty { area }

    /** Why it can't be saved yet, or null. */
    fun problem(): String? = when {
        house.isBlank() -> "Add the flat or house number."
        area.isBlank() -> "Add the area or locality."
        !Cities.isPincode(pincode) -> "Enter the 6-digit pincode."
        Cities.byId(cityId) == null -> "Pick the city."
        else -> null
    }
}

/**
 * A place found by the phone (or typed) before it is a full address: what the reverse geocoder knew. The
 * customer completes it with the flat number.
 */
data class FoundPlace(
    val area: String,
    val street: String,
    val cityName: String,
    val pincode: String,
    val lat: Double?,
    val lng: Double?,
) {
    val city: City? get() = Cities.match(cityName, pincode, lat, lng)
}
