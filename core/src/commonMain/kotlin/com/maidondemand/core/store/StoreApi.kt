package com.maidondemand.core.store

import com.maidondemand.core.model.Booking

/**
 * The server-driven part of the customer app: words, services, the home page, the cart and booking a
 * professional the server picks. See docs/SERVER_DRIVEN_API.md.
 */
interface StoreApi {
    /** Public. The app's words and settings. */
    suspend fun bootstrap(): Bootstrap

    /** Public. Every service in [cityId], with prices for that city. */
    suspend fun catalogue(cityId: String): Catalogue

    /** Optional sign-in. The home page for a city, or for one of the customer's saved addresses. */
    suspend fun home(cityId: String, addressId: String?): HomeContent

    /** Public. Which city and area the pin is in, and whether it's served. */
    suspend fun resolvePlace(query: PlaceQuery): ResolvedPlace

    suspend fun quote(request: CartRequest): CartQuote

    suspend fun slots(request: CartRequest): CartSlots

    /** Signed in. The server picks the professional; pay for the result as for any booking. */
    suspend fun book(request: CartBookingRequest, idempotencyKey: String): Booking

    /** Optional sign-in. Coupons the customer can use; signed out, only those open to everyone. */
    suspend fun coupons(): List<CouponOffer>

    /** Signed in. The Pass: its price and terms, and the customer's own if they have one. */
    suspend fun pass(): PassInfo

    /**
     * Signed in. Buys the Pass with UPI, a card or Money (simulated, except Money). Safe to repeat with the same
     * [idempotencyKey]: it charges once.
     */
    suspend fun buyPass(method: com.maidondemand.core.model.PaymentMethod, idempotencyKey: String): PassInfo

    /** Absolute URL of a server image path such as `/media/task_mopping.jpg`; null stays null. */
    fun imageUrl(path: String?): String?
}
