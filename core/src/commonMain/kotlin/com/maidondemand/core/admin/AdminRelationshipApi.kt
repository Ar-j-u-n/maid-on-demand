package com.maidondemand.core.admin

import com.maidondemand.core.http.parseInstant
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * What admins read about customers' relationships with the platform: every gift card sold (never the code, only its
 * last four characters) and how professionals rated a household.
 */
interface AdminRelationshipApi {
    suspend fun giftCards(): List<AdminGiftCard>

    suspend fun householdRatings(accountId: String): HouseholdRatings
}

/** A gift card as admins see it. [state]: UNUSED, USED or EXPIRED. */
data class AdminGiftCard(
    val id: String,
    val lastFour: String,
    val amount: Int,
    val buyerId: String?,
    val buyerName: String?,
    val purchasedAt: Instant?,
    val expiresAt: Instant?,
    val state: String,
    val redeemedBy: String?,
    val redeemedByName: String?,
    val redeemedAt: Instant?,
)

/** Professionals' ratings of one household: the [average] (null before any) and each one, newest first. */
data class HouseholdRatings(val average: Double?, val count: Int, val ratings: List<HouseholdRatingLine>)

data class HouseholdRatingLine(
    val bookingId: String,
    val maidName: String?,
    val stars: Int,
    val note: String?,
    val at: Instant?,
)

/* On the wire (/api/v1/admin/gift-cards, /api/v1/admin/customers/{id}/household-ratings). */

@Serializable
internal data class AdminGiftCardDto(
    val id: String,
    val lastFour: String = "",
    val amount: Int = 0,
    val buyerId: String? = null,
    val buyerName: String? = null,
    val purchasedAt: String? = null,
    val expiresAt: String? = null,
    val state: String = "UNUSED",
    val redeemedBy: String? = null,
    val redeemedByName: String? = null,
    val redeemedAt: String? = null,
) {
    fun toCard() = AdminGiftCard(
        id, lastFour, amount, buyerId, buyerName, purchasedAt?.let(::parseInstant), expiresAt?.let(::parseInstant), state,
        redeemedBy, redeemedByName, redeemedAt?.let(::parseInstant),
    )
}

@Serializable
internal data class HouseholdRatingsDto(val average: Double? = null, val count: Int = 0, val ratings: List<HouseholdLineDto> = emptyList()) {
    fun toRatings() = HouseholdRatings(
        average,
        count,
        ratings.map { HouseholdRatingLine(it.bookingId, it.maidName, it.stars, it.note, it.createdAt?.let(::parseInstant)) },
    )
}

@Serializable
internal data class HouseholdLineDto(
    val bookingId: String,
    val maidId: String? = null,
    val maidName: String? = null,
    val stars: Int = 0,
    val note: String? = null,
    val createdAt: String? = null,
)
