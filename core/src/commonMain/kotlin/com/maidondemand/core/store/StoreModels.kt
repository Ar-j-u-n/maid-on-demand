package com.maidondemand.core.store

import kotlinx.serialization.Serializable

// What the server sends for the customer app's screens (docs/SERVER_DRIVEN_API.md). Every string here is
// ready to show as it is: the app doesn't format money, count things or pick words.

// ---- Bootstrap ------------------------------------------------------------------------------------------

@Serializable
data class Bootstrap(
    val version: String = "",
    val copy: Map<String, String> = emptyMap(),
    val config: StoreConfig = StoreConfig(),
)

@Serializable
data class StoreConfig(
    val map: MapConfig = MapConfig(),
    val cart: CartLimits = CartLimits(),
)

@Serializable
data class MapConfig(
    val tileUrl: String = "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
    val attribution: String = "© OpenStreetMap contributors",
    val userAgent: String = "MaidOnDemandDemo/1.0",
    val minZoom: Int = 5,
    val maxZoom: Int = 19,
    val defaultZoom: Int = 17,
    val fallback: LatLng = LatLng(12.9716, 77.5946),
)

@Serializable
data class LatLng(val lat: Double, val lng: Double)

@Serializable
data class CartLimits(val maxItems: Int = 8, val maxMinutes: Int = 240)

// ---- Catalogue ------------------------------------------------------------------------------------------

@Serializable
data class Catalogue(
    val city: String = "",
    val categories: List<Category> = emptyList(),
    val services: List<StoreService> = emptyList(),
) {
    private val byId by lazy { services.associateBy { it.id } }
    operator fun get(id: String): StoreService? = byId[id]
}

@Serializable
data class Category(val id: String, val name: String)

@Serializable
data class StoreService(
    val id: String,
    val name: String,
    val category: String = "",
    val image: String? = null,
    val badge: String? = null,
    val ratingLabel: String? = null,
    val fromPriceLabel: String = "",
    val fromMrpLabel: String? = null,
    val defaultMinutes: Int = 30,
    val durations: List<DurationOption> = emptyList(),
    val summary: String? = null,
    val included: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
    val steps: List<ServiceStep> = emptyList(),
    val faqs: List<Faq> = emptyList(),
    val pairsWith: List<String> = emptyList(),
    /** The professional skill it needs ("CLEANING"), to look for who offers it; null from an older server. */
    val skill: String? = null,
)

@Serializable
data class DurationOption(
    val minutes: Int,
    val label: String,
    val priceLabel: String,
    val mrpLabel: String? = null,
)

@Serializable
data class ServiceStep(val title: String, val body: String, val image: String? = null)

@Serializable
data class Faq(val question: String, val answer: String)

// ---- Home -----------------------------------------------------------------------------------------------

@Serializable
data class HomeContent(
    val header: TitledText = TitledText(),
    val wallet: Badge = Badge(),
    val gift: Badge = Badge(),
    val hero: Hero = Hero(),
    val instant: InstantOffer = InstantOffer(),
    val schedule: ScheduleOffer = ScheduleOffer(),
    val sections: List<HomeSection> = emptyList(),
    val notice: Notice? = null,
    val signOff: SignOff? = null,
)

@Serializable
data class TitledText(val title: String = "", val subtitle: String? = null)

@Serializable
data class Badge(val badge: String? = null)

@Serializable
data class Hero(val title: String = "")

@Serializable
data class InstantOffer(
    val available: Boolean = false,
    val title: String = "",
    val caption: String? = null,
    /** Only someone outside their usual hours is free now, so Instant adds the boost. */
    val boosted: Boolean = false,
)

@Serializable
data class ScheduleOffer(val title: String = "", val action: String? = null)

@Serializable
data class HomeSection(val title: String, val subtitle: String? = null, val serviceIds: List<String> = emptyList())

/** The brand name set large and greyed out at the foot of the home page. */
@Serializable
data class SignOff(val wordmark: String)

@Serializable
data class Notice(val title: String, val body: String? = null, val action: String? = null)

// ---- Places ---------------------------------------------------------------------------------------------

/** What the device's geocoder found under the map pin, sent for the server to judge. */
@Serializable
data class PlaceQuery(
    val lat: Double,
    val lng: Double,
    val street: String? = null,
    val area: String? = null,
    val city: String? = null,
    val pincode: String? = null,
)

@Serializable
data class ResolvedPlace(
    val area: String = "",
    val street: String = "",
    val cityId: String? = null,
    val cityName: String? = null,
    val pincode: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
    val served: Boolean = false,
    val title: String = "",
    val subtitle: String = "",
    val notice: String? = null,
)

// ---- Cart -----------------------------------------------------------------------------------------------

@Serializable
data class CartItem(val serviceId: String, val minutes: Int)

@Serializable
enum class CartMode { INSTANT, SCHEDULED }

@Serializable
data class CartRequest(
    val city: String,
    val items: List<CartItem>,
    val mode: CartMode = CartMode.INSTANT,
    /** ISO-8601 instant of a chosen slot; null for Instant. */
    val start: String? = null,
    val tip: Int = 0,
    val area: String? = null,
    val addressId: String? = null,
    /** A coupon code to try; the bill says whether it worked ([CartQuote.promo]). */
    val coupon: String? = null,
    /** Take the services off the customer's Pass. */
    val usePass: Boolean = false,
    /** Weekly visits: 1 for a single visit (see [CartQuote.repeat] for the choices). */
    val repeat: Int = 1,
    /** A favourite professional to ask first ([CartQuote.preferred] says whether they're free). */
    val preferredMaidId: String? = null,
)

@Serializable
data class CartQuote(
    val summary: CartSummary = CartSummary(),
    val items: List<QuotedItem> = emptyList(),
    val lines: List<BillLine> = emptyList(),
    val total: BillTotal = BillTotal(),
    val savings: String? = null,
    val tips: TipOffer? = null,
    val about: TitledCaption? = null,
    val problem: String? = null,
    /** Set when nobody is free then in their usual hours: the total includes this boost (also a bill line). */
    val boostPaise: Long? = null,
    val promo: CartPromo? = null,
    val repeat: CartRepeat? = null,
    val preferred: PreferredPro? = null,
)

/** The professional the customer asked for: [free] is null until a time is picked. [note] says what happens. */
@Serializable
data class PreferredPro(val maidId: String, val name: String, val free: Boolean? = null, val note: String? = null)

/**
 * Coupons and the Pass on the bill. [coupon]: the code taken off, [couponNote] its offer; [couponProblem]: why the
 * code asked for wasn't. [pass]: null when signed out or when there's no Pass to offer.
 */
@Serializable
data class CartPromo(
    val coupon: String? = null,
    val couponNote: String? = null,
    val couponProblem: String? = null,
    val pass: PassLine? = null,
)

/** The Pass at checkout: [owned] with visits left, [applied] to this cart, or [problem] when it can't be. */
@Serializable
data class PassLine(
    val owned: Boolean = false,
    val applied: Boolean = false,
    val title: String = "",
    val caption: String? = null,
    val problem: String? = null,
)

/** Weekly visits as asked ([visits] 1 for one visit), what that means, and the choices. */
@Serializable
data class CartRepeat(
    val visits: Int = 1,
    val label: String = "",
    val note: String? = null,
    val options: List<RepeatOption> = emptyList(),
)

@Serializable
data class RepeatOption(val visits: Int, val label: String)

/** A coupon the customer can use, with its conditions in one line. */
@Serializable
data class CouponOffer(val code: String, val title: String, val description: String? = null, val conditions: String? = null)

/** The Pass: what it costs and, when the customer has one, how much is left ([current]). */
@Serializable
data class PassInfo(
    val onSale: Boolean = false,
    val price: Int = 0,
    val visits: Int = 0,
    val validityDays: Int = 0,
    val maxMinutes: Int = 0,
    val title: String = "",
    val caption: String? = null,
    val current: OwnedPass? = null,
)

@Serializable
data class OwnedPass(val id: String, val visits: Int, val visitsLeft: Int, val maxMinutes: Int, val expiresAt: String)

@Serializable
data class CartSummary(
    val title: String = "",
    val subtitle: String? = null,
    val durationLabel: String? = null,
    val totalMinutes: Int = 0,
)

@Serializable
data class QuotedItem(
    val serviceId: String,
    val name: String,
    val image: String? = null,
    val minutes: Int,
    val minutesLabel: String,
    val priceLabel: String,
    val mrpLabel: String? = null,
    val canAdd: Boolean = true,
    val canRemove: Boolean = true,
)

@Serializable
data class BillLine(val label: String, val value: String, val strike: String? = null, val info: String? = null)

@Serializable
data class BillTotal(val label: String = "", val value: String = "", val paise: Long = 0)

@Serializable
data class TipOffer(val title: String, val subtitle: String? = null, val options: List<TipOption> = emptyList())

@Serializable
data class TipOption(val amount: Int, val label: String, val tag: String? = null)

@Serializable
data class TitledCaption(val title: String, val caption: String? = null)

@Serializable
data class CartSlots(
    val instant: InstantOffer = InstantOffer(),
    val notice: String? = null,
    val days: List<SlotDay> = emptyList(),
    val note: String? = null,
    /** What a time tagged "Boost" means; null when none is shown. */
    val boostNote: String? = null,
)

@Serializable
data class SlotDay(val date: String, val label: String, val periods: List<SlotPeriod> = emptyList())

@Serializable
data class SlotPeriod(val id: String, val label: String, val slots: List<StoreSlot> = emptyList())

@Serializable
data class StoreSlot(val start: String, val label: String, val tag: String? = null)

@Serializable
data class CartBookingRequest(
    val addressId: String,
    val city: String,
    val items: List<CartItem>,
    val mode: CartMode,
    val start: String? = null,
    val tip: Int = 0,
    /** The customer agrees to the boost the quote showed; without it such a booking is refused (BOOST_NEEDED). */
    val boost: Boolean = false,
    val coupon: String? = null,
    val usePass: Boolean = false,
    /** Weekly visits; every one is paid at checkout. */
    val repeat: Int = 1,
    /** A favourite professional to try first, if they're free. */
    val preferredMaidId: String? = null,
)

// ---- Bookings, for display ------------------------------------------------------------------------------

@Serializable
data class BookedTask(val serviceId: String, val name: String, val minutes: Int)

@Serializable
data class BookingDisplay(
    val title: String = "",
    val subtitle: String? = null,
    val whenLabel: String? = null,
    val statusLabel: String? = null,
    val image: String? = null,
    /** "#C2C8593B": what the customer reads out to support. The raw booking id is never shown. */
    val reference: String? = null,
    /** What happened that the customer should know, e.g. "Asha couldn't take it, so we've asked Priya." */
    val note: String? = null,
)
