package com.maidondemand.core.store

import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.Wallet
import kotlinx.serialization.Serializable

/**
 * The signed-in customer's own account beyond bookings: deleting it, gift cards, rating visits and favourite
 * professionals. The maid-booking server answers all of it.
 */
interface RelationshipApi {
    /** What deleting the account would remove and keep, and what has to be sorted out first. */
    suspend fun deletionCheck(): DeletionCheck

    /** Deletes the account (the server ends every session). Refused while anything blocks it. */
    suspend fun deleteAccount()

    /** The gift card values on sale, and the cards this customer bought with their codes. */
    suspend fun giftCards(): GiftCards

    /** Buys a card with UPI or a card (simulated). Once per key: a retry returns the same card. */
    suspend fun buyGiftCard(amount: Int, method: PaymentMethod, idempotencyKey: String): GiftCard

    /** Adds a card to Money as cash; answers with the new balance. */
    suspend fun redeemGiftCard(code: String): Wallet

    /** The booking's visits that are done, with their ratings or whether they can still be rated. */
    suspend fun bookingRatings(bookingId: String): BookingRatings

    /** Visits done recently and not rated yet, most recent first. */
    suspend fun pendingRatings(): List<PendingRating>

    suspend fun rateVisit(bookingId: String, occurrenceId: String, stars: Int, tags: List<String>, comment: String)

    suspend fun favourites(): List<FavouritePro>

    /** Keeps or forgets a professional; answers with the whole list. */
    suspend fun setFavourite(maidId: String, favourite: Boolean): List<FavouritePro>
}

@Serializable
data class GiftCards(val terms: GiftCardTerms = GiftCardTerms(), val cards: List<GiftCard> = emptyList())

@Serializable
data class GiftCardTerms(val amounts: List<Int> = emptyList(), val validityDays: Int = 0)

/** A card the customer bought. [state]: UNUSED, USED or EXPIRED. Times are ISO-8601. */
@Serializable
data class GiftCard(
    val id: String,
    val code: String,
    val amount: Int,
    val purchasedAt: String? = null,
    val expiresAt: String? = null,
    val state: String = "UNUSED",
    val redeemedAt: String? = null,
) {
    val unused: Boolean get() = state == "UNUSED"
}

@Serializable
data class BookingRatings(
    val bookingId: String,
    val maidId: String? = null,
    val maidName: String? = null,
    val tagOptions: List<String> = emptyList(),
    val visits: List<VisitRating> = emptyList(),
)

/** One done visit: [stars] is null until rated; [canRate] while it may still be rated. */
@Serializable
data class VisitRating(
    val occurrenceId: String,
    val startAt: String? = null,
    val completedAt: String? = null,
    val canRate: Boolean = false,
    val rateBy: String? = null,
    val stars: Int? = null,
    val tags: List<String> = emptyList(),
    val comment: String? = null,
)

@Serializable
data class PendingRating(
    val bookingId: String,
    val occurrenceId: String,
    val maidId: String? = null,
    val maidName: String? = null,
    val title: String = "",
    val completedAt: String? = null,
    val rateBy: String? = null,
)

/** A favourite professional, with what the customer booked with them last time ([lastItems], in [city]). */
@Serializable
data class FavouritePro(
    val maidId: String,
    val name: String,
    val rating: Double = 0.0,
    val ratingCount: Int = 0,
    val ratingLabel: String? = null,
    val city: String? = null,
    val bookable: Boolean = true,
    val lastVisit: String? = null,
    val lastBookingId: String? = null,
    val lastItems: List<CartItem> = emptyList(),
)
