package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.City
import com.maidondemand.core.model.Professional
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.CartLimits
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.CartSummary
import com.maidondemand.core.store.InstantOffer
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.inZone
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/**
 * The rules every cart call shares, as the server's CartService has them: reading the cart's lines against the
 * catalogue, who could do all of it, what stops it, the bill (services at the city's prices, the fee, any busy-time
 * surcharge, GST, the tip, less a coupon or the Pass), and when it can start (a picked time on the grid, or Instant:
 * the professional at the door within the arrival window).
 */
internal class CartRules(
    private val server: BuiltInServer,
    private val clock: AppClock,
    private val business: BusinessRules,
) {
    private val zone get() = clock.zone

    /** The cart's lines, priced for the city; every wrong line is a field error, the first one leading. */
    fun cart(cityId: String, items: List<CartItem>, c: ServerContent): CartLines {
        val w = c.words
        val place = city(cityId)
        if (items.isEmpty()) throw ApiError.Invalid("items", w.say("cart.items.empty"))
        val errors = linkedMapOf<String, String>()
        val seen = mutableSetOf<String>()
        val lines = mutableListOf<CartLine>()
        items.forEachIndexed { i, line ->
            val field = "items[$i]"
            val item = c.catalogue.service(line.serviceId)?.takeUnless { it.hidden }
            when {
                item == null -> errors["$field.serviceId"] = w.say("cart.items.gone")
                !seen.add(item.id) -> errors["$field.serviceId"] = w.say("cart.items.twice", "name" to item.name)
                item.duration(line.minutes) == null -> errors["$field.minutes"] = w.say(
                    "cart.items.minutes", "name" to item.name, "choices" to item.durations.joinToString(", ") { it.minutes.toString() },
                )
                else -> {
                    val d = item.duration(line.minutes)!!
                    lines += CartLine(item, line.minutes, c.catalogue.price(d.price, place.id) * 100L, c.catalogue.price(d.mrp, place.id) * 100L)
                }
            }
        }
        if (errors.isNotEmpty()) throw ApiError.Invalid(errors.keys.first(), errors.values.first(), errors)
        return CartLines(place, lines)
    }

    /** Everyone in the cart's city who does every task in it. */
    fun candidates(cart: CartLines): List<Professional> {
        val skills = cart.items.map { it.item.serviceType }.toSet()
        return server.professionals.filter { pro -> pro.cityId == cart.city.id && skills.all { it in pro.prices } }
    }

    /** Why the cart can't be booked as it is (too much in it, or nobody to do it), or null. */
    fun problem(cart: CartLines, candidates: List<Professional>, w: Words): String? = when {
        cart.items.size > LIMITS.maxItems -> w.say("cart.problem.items", "count" to LIMITS.maxItems)
        cart.totalMinutes > LIMITS.maxMinutes -> w.say("cart.problem.minutes", "most" to Labels.minutes(LIMITS.maxMinutes))
        candidates.isNotEmpty() -> null
        server.professionals.none { it.cityId == cart.city.id } -> w.say("cart.problem.city", "city" to cart.city.name)
        else -> w.say("cart.problem.skills", "city" to cart.city.name)
    }

    /**
     * The bill for a visit starting at [start] (null: not known yet, so no busy-time surcharge), less what [offer]
     * takes off the services. GST is on the services and fees; a discount never makes the visit free.
     */
    fun bill(cart: CartLines, start: Instant?, tipRupees: Int, offer: Offer?): Bill {
        val itemTotal = cart.itemTotal
        val mrpTotal = cart.items.sumOf { it.mrpPaise }
        val surcharge = start?.let { business.surchargeFor(it, zone) }
        val before = itemTotal + FEE_PAISE + (surcharge?.amount ?: 0) * 100L
        val off = offer?.let { minOf(it.offPaise, itemTotal, before - 100).coerceAtLeast(0) } ?: 0
        val taxable = before - off
        val gst = gstOn(taxable)
        val discount = off + (gstOn(before) - gst)
        val tip = tipRupees * 100L
        return Bill(itemTotal, mrpTotal, FEE_PAISE, surcharge, gst, tip, taxable + gst + tip, off, discount)
    }

    /** When the visit starts: the picked time, or Instant's when Instant is open now; null when not known. */
    fun visitStart(cart: CartLines, mode: CartMode, start: Instant?): Instant? = when (mode) {
        CartMode.SCHEDULED -> start
        CartMode.INSTANT -> instantPlan(visitMinutes(cart.totalMinutes).minutes, clock.now(), null).takeIf { it.inHours }?.start
    }

    /** The picked time, if it can be booked: far enough ahead, inside the booking window and the service hours. */
    fun scheduledStart(start: Instant?, length: Duration, now: Instant, w: Words): Instant {
        start ?: throw ApiError.Invalid("start", w.say("cart.start.missing"))
        if (start < now + MIN_LEAD) throw ApiError.Invalid("start", w.say("cart.start.lead", "minutes" to MIN_LEAD.inWholeMinutes))
        val today = now.toLocalDateTime(zone).date
        val local = start.toLocalDateTime(zone)
        if (local.date > today.plus(DAYS_AHEAD - 1, DateTimeUnit.DAY)) {
            throw ApiError.Invalid("start", w.say("cart.start.ahead", "days" to DAYS_AHEAD))
        }
        val end = (start + length).toLocalDateTime(zone)
        val endsLate = end.date != local.date || end.time > LocalTime(LAST_HOUR, 0)
        if (local.time < LocalTime(FIRST_HOUR, 0) || endsLate) {
            throw ApiError.Invalid("start", w.say("cart.start.hours", "from" to Labels.hour(LocalTime(FIRST_HOUR, 0)), "to" to Labels.hour(LocalTime(LAST_HOUR, 0))))
        }
        return start
    }

    /** Instant: the professional gets there within the arrival window of now (rounded up to 5 minutes). */
    fun instantPlan(length: Duration, now: Instant, w: Words?): InstantPlan {
        val step = 5.minutes.inWholeMilliseconds
        val from = Instant.fromEpochMilliseconds(((now.toEpochMilliseconds() + step - 1) / step) * step)
        val start = from + business.arrivalWindow
        val end = start + length
        val day = from.toLocalDateTime(zone).date
        val open = LocalDateTime(day, LocalTime(FIRST_HOUR, 0)).inZone(zone)
        val close = LocalDateTime(day, LocalTime(LAST_HOUR, 0)).inZone(zone)
        val inHours = from >= open && end <= close
        val closed = if (inHours || w == null) null else when {
            from < open -> w.say("cart.instant.back", "time" to Labels.hour(LocalTime(FIRST_HOUR, 0)))
            start + 30.minutes > close -> w.say("cart.instant.backTomorrow", "time" to Labels.hour(LocalTime(FIRST_HOUR, 0)))
            else -> w.say("cart.instant.tooLong", "time" to Labels.hour(LocalTime(LAST_HOUR, 0)))
        }
        return InstantPlan(inHours, closed, start, end, from)
    }

    /** Instant as offered: open when [plan] is in service hours and one of [candidates] is free for it. */
    fun instantOffer(plan: InstantPlan, candidates: List<Professional>, free: BuiltInServer.Availability, w: Words): InstantOffer {
        val title = w.say("cart.instant.title")
        if (!plan.inHours) return InstantOffer(false, title, plan.closedCaption)
        if (candidates.none { free.isFree(it, plan.freeFrom, plan.start, plan.end) }) return InstantOffer(false, title, w.say("cart.instant.none"))
        val minutes = business.arrivalWindow.inWholeMinutes
        val caption = business.surchargeFor(plan.start, zone)
            ?.let { w.say("cart.instant.free.busyTime", "minutes" to minutes, "amount" to Labels.rupees(it.amount)) }
            ?: w.say("cart.instant.free", "minutes" to minutes)
        return InstantOffer(true, title, caption)
    }

    /** Instant for the home page: open when anyone in the city is free for the shortest visit now. */
    suspend fun instantFor(place: City, c: ServerContent): InstantOffer {
        val shortest = c.catalogue.services.filterNot { it.hidden }.minOfOrNull { it.durations.first().minutes } ?: 30
        val plan = instantPlan(visitMinutes(shortest).minutes, clock.now(), c.words)
        val here = server.professionals.filter { it.cityId == place.id }
        return server.availability { instantOffer(plan, here, it, c.words) }
    }

    /** Every start on the grid (on the hour, 7 am to 9 pm) for a visit of [length] on [date]. */
    fun grid(date: LocalDate, length: Duration): List<Instant> {
        val lastStart = LAST_HOUR * 60 - length.inWholeMinutes
        return (FIRST_HOUR * 60..lastStart step 60).map { minute ->
            LocalDateTime(date, LocalTime((minute / 60).toInt(), (minute % 60).toInt())).inZone(zone)
        }
    }

    /** "morning", "afternoon" or "evening": the part of the day a time is listed under. */
    fun period(time: LocalTime): String = when {
        time.hour < 12 -> "morning"
        time.hour < 17 -> "afternoon"
        else -> "evening"
    }

    fun summary(cart: CartLines): CartSummary {
        val names = cart.items.map { it.item.name }
        return CartSummary(Labels.plural(names.size, "service", "services"), names.joinToString(", "), Labels.minutes(cart.totalMinutes), cart.totalMinutes)
    }

    /** The city by id or name; none given is the default city. */
    fun city(id: String?): City {
        if (id.isNullOrBlank()) return Cities.DEFAULT
        return Cities.byId(id) ?: Cities.match(name = id) ?: throw ApiError.Invalid("city", "Pick a city from the list")
    }

    private fun gstOn(paise: Long): Long = (paise * business.gstPercent / 100.0).roundToLong()

    companion object {
        /** The cart's limits, as the server's application.yml sets them. */
        val LIMITS = CartLimits(maxItems = 8, maxMinutes = 240)
        const val FEE_PAISE = 500L
        const val FIRST_HOUR = 7
        const val LAST_HOUR = 21
        const val DAYS_AHEAD = 7
        val MIN_LEAD = 30.minutes

        /** The visit's length: the tasks' minutes added up, rounded up to 30. */
        fun visitMinutes(totalMinutes: Int): Int = ((totalMinutes + 29) / 30) * 30
    }
}

/** One line of the cart, priced for the city. */
internal class CartLine(val item: ServiceFile, val minutes: Int, val pricePaise: Long, val mrpPaise: Long)

internal class CartLines(val city: City, val items: List<CartLine>) {
    val totalMinutes: Int = items.sumOf { it.minutes }
    val itemTotal: Long = items.sumOf { it.pricePaise }
}

/** A coupon or the Pass, for one visit: [offPaise] comes off its services, before GST. */
internal class Offer(val label: String, val offPaise: Long)

/** The bill, in paise: [off] is what the offer took off the services, [discount] that plus the GST it saved. */
internal class Bill(
    val itemTotal: Long, val mrpTotal: Long, val fee: Long, val surcharge: Surcharge?, val gst: Long, val tip: Long,
    val total: Long, val off: Long, val discount: Long,
)

/** An Instant visit now: whether it fits in service hours (else why not), when it starts and ends, and from when the professional must be free. */
internal class InstantPlan(val inHours: Boolean, val closedCaption: String?, val start: Instant, val end: Instant, val freeFrom: Instant)
