package com.maidondemand.core.partner

/**
 * The professional rates the household after a visit they did: 1 to 5 stars and an optional note, once per visit
 * and within the server's window. Only admins see these ratings.
 */
interface HouseholdRatingApi {
    /** The visits this professional has already rated the household for. */
    suspend fun householdRated(maidId: String): List<String>

    /** Refused (Invalid "rating") when already rated, too late, or the visit isn't done. */
    suspend fun rateHousehold(bookingId: String, visitId: String, stars: Int, note: String)
}
