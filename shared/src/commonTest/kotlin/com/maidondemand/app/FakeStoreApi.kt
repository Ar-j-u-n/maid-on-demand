package com.maidondemand.app

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.testing.FakeMaidApi
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.store.BillLine
import com.maidondemand.core.store.BillTotal
import com.maidondemand.core.store.Bootstrap
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.CartQuote
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.store.CartSlots
import com.maidondemand.core.store.CartPromo
import com.maidondemand.core.store.CartRepeat
import com.maidondemand.core.store.CartSummary
import com.maidondemand.core.store.CouponOffer
import com.maidondemand.core.store.OwnedPass
import com.maidondemand.core.store.PassInfo
import com.maidondemand.core.store.PassLine
import com.maidondemand.core.store.RepeatOption
import com.maidondemand.core.store.Catalogue
import com.maidondemand.core.store.Category
import com.maidondemand.core.store.DurationOption
import com.maidondemand.core.store.HomeContent
import com.maidondemand.core.store.HomeSection
import com.maidondemand.core.store.InstantOffer
import com.maidondemand.core.store.PlaceQuery
import com.maidondemand.core.store.QuotedItem
import com.maidondemand.core.store.ResolvedPlace
import com.maidondemand.core.store.SlotDay
import com.maidondemand.core.store.SlotPeriod
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.store.StoreService
import com.maidondemand.core.store.StoreSlot
import com.maidondemand.core.store.TitledText
import kotlin.time.Instant

/**
 * A stand-in for the server's shop endpoints: two services, a fixed bill, one slot, and bookings made on
 * the fake backend with the first professional. It records what it was asked.
 */
class FakeStoreApi(private val api: FakeMaidApi, private val customerId: () -> String?) : StoreApi {
    val catalogue = Catalogue(
        city = "bengaluru",
        categories = listOf(Category("cleaning", "Cleaning")),
        services = listOf(
            service("sweeping-mopping", "Sweeping & Mopping", pairs = listOf("utensils")),
            service("utensils", "Utensils", pairs = listOf("sweeping-mopping")),
        ),
    )
    val quotes = mutableListOf<CartRequest>()
    val booked = mutableListOf<Pair<CartBookingRequest, String>>()
    var resolved: ResolvedPlace? = null

    /** As the server when nobody is free then in their usual hours: the quote adds a ₹100 boost, and booking needs it. */
    var onlyWithBoost = false

    override suspend fun bootstrap() = Bootstrap("v1", mapOf("app.name" to "Test"))

    override suspend fun catalogue(cityId: String) = catalogue

    override suspend fun home(cityId: String, addressId: String?) = HomeContent(
        header = TitledText("Home", "Somewhere"),
        instant = InstantOffer(true, "Get Instant Service", "In about 20 min"),
        sections = listOf(HomeSection("All house help services", serviceIds = catalogue.services.map { it.id })),
    )

    override suspend fun resolvePlace(query: PlaceQuery) = (resolved ?: ResolvedPlace(
        area = "Adyar", street = "7 Lake View Road", cityId = "chennai", cityName = "Chennai", pincode = "600020",
        served = true, title = "Adyar", subtitle = "7 Lake View Road, Adyar, Chennai 600020",
    )).copy(lat = query.lat, lng = query.lng)

    override suspend fun quote(request: CartRequest): CartQuote {
        quotes += request
        return CartQuote(
            summary = CartSummary("${request.items.size} service", request.items.joinToString { it.serviceId }),
            items = request.items.map { QuotedItem(it.serviceId, it.serviceId, null, it.minutes, "${it.minutes} mins", "₹47") },
            lines = listOf(BillLine("Item total", "₹47")) + if (onlyWithBoost) listOf(BillLine("Boost", "₹100")) else emptyList(),
            total = if (onlyWithBoost) BillTotal("To pay", "₹154.62", 15462) else BillTotal("To pay", "₹54.62", 5462),
            boostPaise = if (onlyWithBoost) 10_000 else null,
            // As the server: WELCOME50 is taken, any other code is refused; the Pass works once bought.
            promo = CartPromo(
                coupon = request.coupon?.takeIf { it == "WELCOME50" },
                couponProblem = request.coupon?.takeIf { it != "WELCOME50" }?.let { "$it isn't a coupon we know. Check the code." },
                pass = PassLine(owned = passInfo.current != null, applied = request.usePass && passInfo.current != null, title = "Pass"),
            ),
            repeat = CartRepeat(
                visits = if (request.mode == CartMode.SCHEDULED) request.repeat else 1,
                options = listOf(1, 2, 4, 8).map { RepeatOption(it, if (it == 1) "Just once" else "$it weeks") },
            ),
        )
    }

    /** Coupons on offer, and the Pass the customer has (or not). */
    var offers = listOf(CouponOffer("WELCOME50", "50% off your first visit", conditions = "First visit only."))
    var passInfo = PassInfo(onSale = true, price = 165, visits = 3, validityDays = 30, maxMinutes = 60, title = "Get the Pass")
    val passPurchases = mutableListOf<Pair<PaymentMethod, String>>()

    override suspend fun coupons() = offers

    override suspend fun pass() = passInfo

    override suspend fun buyPass(method: PaymentMethod, idempotencyKey: String): PassInfo {
        if (passPurchases.none { it.second == idempotencyKey }) passPurchases += method to idempotencyKey
        passInfo = passInfo.copy(title = "Your Pass", current = OwnedPass("pass-1", 3, 3, 60, "2027-02-03T03:30:00Z"))
        return passInfo
    }

    override suspend fun slots(request: CartRequest) = CartSlots(
        instant = InstantOffer(true, "Get Instant Service"),
        days = listOf(SlotDay("2026-12-22", "Tomorrow", listOf(SlotPeriod("morning", "Morning", listOf(StoreSlot(TUESDAY_10AM.toString(), "10:00 am")))))),
    )

    override suspend fun book(request: CartBookingRequest, idempotencyKey: String): Booking {
        if (onlyWithBoost && !request.boost) {
            throw ApiError.BoostNeeded("Nobody is free at 10:00 am in their usual hours now. Add a ₹100 boost to ask more professionals.")
        }
        booked += request to idempotencyKey
        val start = request.start?.let(Instant::parse) ?: TUESDAY_10AM
        check(request.mode == CartMode.SCHEDULED || request.start == null)
        return api.createBooking(CreateBookingRequest(customerId()!!, "pro-asha", ServiceType.CLEANING, start, DETAILS), idempotencyKey)
    }

    override fun imageUrl(path: String?) = path?.let { "http://test$it" }

    private fun service(id: String, name: String, pairs: List<String>) = StoreService(
        id = id, name = name, category = "cleaning", image = "/media/$id.jpg", fromPriceLabel = "₹47", defaultMinutes = 30,
        durations = listOf(DurationOption(30, "30 mins", "₹47", "₹125"), DurationOption(60, "60 mins", "₹79", "₹250")),
        pairsWith = pairs,
    )
}
