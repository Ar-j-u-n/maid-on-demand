package com.maidondemand.builtin

import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.store.Bootstrap
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartQuote
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.store.CartSlots
import com.maidondemand.core.store.Catalogue
import com.maidondemand.core.store.CouponOffer
import com.maidondemand.core.store.HomeContent
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.store.PassInfo
import com.maidondemand.core.store.PlaceQuery
import com.maidondemand.core.store.ResolvedPlace
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * The server's shop, built in: words and settings, the catalogue priced per city, the home page, places, the cart
 * (bill, times, Instant, booking a professional who can do every task), coupons and the Pass. It follows the
 * maid-booking server's rules (CartService, HomeService, CatalogueService, PromoService, CityService) and writes its
 * sentences from the same word list.
 *
 * This class is the shop's counter: what it shows before the cart is [ShopWindow]'s, the cart's calls [CartDesk]'s
 * (with the rules in [CartRules]), coupons and the Pass [Promotions]'. They share what the shop keeps ([ShopState]).
 *
 * Not here: weekly repeats and the boost (only the server books those); the cart then offers a single visit.
 */
internal class Shop(
    server: BuiltInServer,
    clock: AppClock,
    ids: IdGenerator,
    store: KeyValueStore,
    /** Who is signed in, as the server reads it from the token. */
    session: () -> Session?,
    content: suspend () -> ServerContent = { ServerContent.load() },
    business: BusinessRules = BusinessRules.STANDARD,
) {
    private val saved = Saved(store, KEY, ShopState.serializer()) { ShopState() }
    private val rules = CartRules(server, clock, business)
    private val promotions = Promotions(server, clock, ids, saved, session, content)
    private val window = ShopWindow(server, rules, session, content, business)
    private val cart = CartDesk(server, rules, promotions, saved, clock, session, content, business)

    // ---- Bootstrap, catalogue, home, places ------------------------------------------------------------------

    suspend fun bootstrap(): Bootstrap = window.bootstrap()

    suspend fun catalogue(cityId: String): Catalogue = window.catalogue(cityId)

    suspend fun home(cityId: String, addressId: String?): HomeContent = window.home(cityId, addressId)

    /** Which city and area the pin is in, and whether we work there: as the server's CityService. */
    suspend fun resolvePlace(query: PlaceQuery): ResolvedPlace = window.resolvePlace(query)

    // ---- The cart ---------------------------------------------------------------------------------------------

    suspend fun quote(request: CartRequest): CartQuote = cart.quote(request)

    /** Instant, and the times on offer over the booking window, by day and part of the day. */
    suspend fun slots(request: CartRequest): CartSlots = cart.slots(request)

    /**
     * Books the cart for the signed-in customer at one of their addresses with a professional who is free for the
     * whole visit and can do every task: from the same area first, then by rating. Held unpaid; pay it as any booking.
     */
    suspend fun book(request: CartBookingRequest, key: String): Booking = cart.book(request, key)

    // ---- Coupons and the Pass ---------------------------------------------------------------------------------

    suspend fun coupons(): List<CouponOffer> = promotions.coupons()

    suspend fun pass(): PassInfo = promotions.pass()

    /** Buys the Pass (simulated UPI or card, or real Money), once per key. */
    suspend fun buyPass(method: PaymentMethod, key: String): PassInfo = promotions.buyPass(method, key)

    // ---- What other parts of the built-in backend ask -------------------------------------------------------

    /** Where the booking's visit is, for the map: the saved address's pin, if it had one. */
    suspend fun homeOf(bookingId: String): LatLng? = saved.get().homes[bookingId]?.let { LatLng(it.lat, it.lng) }

    /** The Pass the customer has now with visits left, for Account deletion: visits left and when it ends. */
    suspend fun passLeft(customerId: String): Pair<Int, Instant>? = promotions.activePass(customerId)?.let { it.left to it.expiresAt }

    /** Forgets everything the shop keeps about the customer: their Passes and their homes' pins. */
    suspend fun forget(customerId: String) = saved.update { s ->
        s.copy(
            passes = s.passes.filterNot { it.customerId == customerId },
            names = s.names - customerId,
            homes = s.homes.filterValues { it.customerId != customerId },
        )
    }

    companion object {
        /** How a visit paid with the Pass names its discount. */
        const val PASS_LABEL = "Pass"
        private const val KEY = "shop_state_v1"
    }
}

/** What the shop keeps between calls: Passes bought, names customers gave, and each booking's map point. */
@Serializable
internal data class ShopState(
    val passes: List<PassRecord> = emptyList(),
    val names: Map<String, String> = emptyMap(),
    val homes: Map<String, HomePoint> = emptyMap(),
)

@Serializable
internal data class HomePoint(val customerId: String, val lat: Double, val lng: Double)

@Serializable
internal data class PassRecord(
    val id: String,
    val customerId: String,
    /** The idempotency key it was bought with: a repeat buys nothing more. */
    val key: String,
    @Serializable(with = com.maidondemand.core.model.InstantMillisSerializer::class) val boughtAt: Instant,
    @Serializable(with = com.maidondemand.core.model.InstantMillisSerializer::class) val expiresAt: Instant,
)
