package com.maidondemand.core.location

import com.maidondemand.core.model.FoundPlace

/** What asking the phone where it is came to. */
sealed interface Located {
    data class Found(val place: FoundPlace) : Located

    /** The customer said no to location access (or said "never ask"): they type the address instead. */
    data object Denied : Located

    /** Location services are switched off on the phone. */
    data object Off : Located

    /** No fix in time, or this platform can't tell (desktop tests). */
    data object Failed : Located
}

/**
 * Finds where the phone is: asks for permission when needed, takes one location fix and turns it into
 * an area, street, city and pincode with the platform's geocoder. Each platform supplies its own.
 */
fun interface PlaceFinder {
    suspend fun locate(): Located

    /**
     * What the platform's geocoder knows about a point (the map pin), without asking for location access.
     * Null when it knows nothing or the platform has no geocoder.
     */
    suspend fun describe(lat: Double, lng: Double): FoundPlace? = null

    companion object {
        /** For platforms (and tests) without location: the customer types the address. */
        val Unavailable = PlaceFinder { Located.Failed }
    }
}
