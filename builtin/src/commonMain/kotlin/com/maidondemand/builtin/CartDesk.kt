package com.maidondemand.builtin

import com.maidondemand.builtin.CartRules.Companion.DAYS_AHEAD
import com.maidondemand.builtin.CartRules.Companion.FIRST_HOUR
import com.maidondemand.builtin.CartRules.Companion.LAST_HOUR
import com.maidondemand.builtin.CartRules.Companion.LIMITS
import com.maidondemand.builtin.CartRules.Companion.MIN_LEAD
import com.maidondemand.builtin.CartRules.Companion.visitMinutes
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.Professional
import com.maidondemand.core.store.BillLine
import com.maidondemand.core.store.BillTotal
import com.maidondemand.core.store.BookedTask
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.CartQuote
import com.maidondemand.core.store.CartRepeat
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.store.CartSlots
import com.maidondemand.core.store.InstantOffer
import com.maidondemand.core.store.PreferredPro
import com.maidondemand.core.store.QuotedItem
import com.maidondemand.core.store.RepeatOption
import com.maidondemand.core.store.SlotDay
import com.maidondemand.core.store.SlotPeriod
import com.maidondemand.core.store.StoreSlot
import com.maidondemand.core.store.TipOffer
import com.maidondemand.core.store.TipOption
import com.maidondemand.core.store.TitledCaption
import com.maidondemand.core.time.AppClock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/**
 * The cart's three calls, as the server's /cart endpoints: the bill line by line ([quote]), Instant and the times on
 * offer ([slots]), and booking it ([book]) with a professional who is free for the whole visit and can do every task.
 * The rules they share are [CartRules]'; coupons and the Pass are [Promotions]'.
 *
 * Not here: weekly repeats and the boost (only the server books those); the cart then offers a single visit.
 */
internal class CartDesk(
    private val server: BuiltInServer,
    private val rules: CartRules,
    private val promotions: Promotions,
    private val saved: Saved<ShopState>,
    private val clock: AppClock,
    /** Who is signed in, as the server reads it from the token. */
    private val session: () -> Session?,
    private val content: suspend () -> ServerContent,
    private val business: BusinessRules,
) {
    private val zone get() = clock.zone

    suspend fun quote(request: CartRequest): CartQuote {
        val c = content()
        val w = c.words
        val cart = rules.cart(request.city, request.items, c)
        val candidates = rules.candidates(cart)
        val start = rules.visitStart(cart, request.mode, request.start?.let(::instant))
        business.tipProblem(request.tip)?.let { throw ApiError.Invalid("tip", it) }
        val promo = promotions.promos(cart, request.coupon, request.usePass, strict = false, w)
        val bill = rules.bill(cart, start, request.tip, promo.offer)
        val totalMinutes = cart.totalMinutes
        val items = cart.items.map { line ->
            val longer = line.item.durations.map { it.minutes }.sorted().firstOrNull { it > line.minutes }
            QuotedItem(
                serviceId = line.item.id, name = line.item.name, image = line.item.image, minutes = line.minutes,
                minutesLabel = Labels.minutes(line.minutes), priceLabel = Labels.rupees(line.pricePaise),
                mrpLabel = Labels.rupees(line.mrpPaise),
                canAdd = longer != null && totalMinutes - line.minutes + longer <= LIMITS.maxMinutes,
            )
        }
        val lines = buildList {
            add(BillLine(w.say("cart.bill.itemTotal"), Labels.rupees(bill.itemTotal), if (bill.mrpTotal > bill.itemTotal) Labels.rupees(bill.mrpTotal) else null))
            if (bill.off > 0) add(BillLine(promo.offer!!.label, "-" + Labels.rupees(bill.off), info = w.say("cart.bill.discount.info")))
            if (bill.fee > 0) add(BillLine(w.say("cart.bill.fee"), Labels.rupees(bill.fee), info = w.say("cart.bill.fee.info")))
            bill.surcharge?.let { add(BillLine(it.label, Labels.rupees(it.amount), info = w.say("cart.bill.surcharge.info"))) }
            add(BillLine(w.say("cart.bill.gst"), Labels.rupees(bill.gst), info = w.say("cart.bill.gst.info", "percent" to business.gstPercent)))
            if (bill.tip > 0) add(BillLine(w.say("cart.bill.tip"), Labels.rupees(bill.tip), info = w.say("cart.bill.tip.info")))
        }
        val saved = bill.mrpTotal - bill.itemTotal + bill.discount
        val tips = business.tipOptions.mapIndexed { i, amount ->
            TipOption(amount, Labels.rupees(amount), if (business.tipOptions.size > 1 && i == business.tipOptions.size / 2) w.say("cart.tip.popular") else null)
        }
        val included = cart.items.flatMap { it.item.included }.distinct().size
        val excluded = cart.items.flatMap { it.item.excluded }.distinct().size
        return CartQuote(
            summary = rules.summary(cart),
            items = items,
            lines = lines,
            total = BillTotal(w.say("cart.total"), Labels.rupees(bill.total), bill.total),
            savings = if (saved > 0) w.say("cart.saved", "amount" to Labels.rupees(saved)) else null,
            tips = TipOffer(w.say("cart.tips.title"), w.say("cart.tips.note"), tips),
            about = TitledCaption(
                w.say("cart.about.title"),
                w.say("cart.about.counts", "inclusions" to Labels.plural(included, "inclusion", "inclusions"),
                    "exclusions" to Labels.plural(excluded, "exclusion", "exclusions")),
            ),
            problem = rules.problem(cart, candidates, w),
            promo = promo.view,
            repeat = CartRepeat(1, w.say("cart.repeat.once"), null, listOf(RepeatOption(1, w.say("cart.repeat.once")))),
            preferred = preferred(request.preferredMaidId, cart, candidates, request.mode, start, w),
        )
    }

    /** Instant, and the times on offer over the booking window, by day and part of the day. */
    suspend fun slots(request: CartRequest): CartSlots {
        val c = content()
        val w = c.words
        val cart = rules.cart(request.city, request.items, c)
        val candidates = rules.candidates(cart)
        val note = w.say("cart.slots.note", "minutes" to business.arrivalWindow.inWholeMinutes)
        rules.problem(cart, candidates, w)?.let { problem ->
            return CartSlots(InstantOffer(false, w.say("cart.instant.title"), w.say("cart.instant.notForCart")), problem, emptyList(), note)
        }
        val now = clock.now()
        val length = visitMinutes(cart.totalMinutes).minutes
        val today = now.toLocalDateTime(zone).date
        val plan = rules.instantPlan(length, now, w)
        val earliest = now + MIN_LEAD
        val (instant, days) = server.availability { free ->
            val instant = rules.instantOffer(plan, candidates, free, w)
            val days = (0 until DAYS_AHEAD).mapNotNull { d ->
                val date = today.plus(d, DateTimeUnit.DAY)
                val byPeriod = rules.grid(date, length)
                    .filter { start -> start >= earliest && candidates.any { free.isFree(it, start, start, start + length) } }
                    .groupBy { rules.period(it.toLocalDateTime(zone).time) }
                if (byPeriod.isEmpty()) return@mapNotNull null
                SlotDay(
                    date.toString(), Labels.day(date, today),
                    byPeriod.map { (id, starts) ->
                        SlotPeriod(id, w.say("cart.period.$id"), starts.map { start ->
                            val tag = business.surchargeFor(start, zone)?.let { w.say("cart.slot.surcharge", "amount" to Labels.rupees(it.amount)) }
                            StoreSlot(start.toString(), Labels.time(start.toLocalDateTime(zone).time), tag)
                        })
                    },
                )
            }
            instant to days
        }
        var notice: String? = null
        if (!instant.available) {
            notice = if (plan.inHours) w.say("cart.instant.allBusy")
            else w.say("cart.instant.hours", "from" to Labels.hour(LocalTime(FIRST_HOUR, 0)), "to" to Labels.hour(LocalTime(LAST_HOUR, 0)))
        }
        if (days.isEmpty() && !instant.available) notice = w.say("cart.slots.none", "days" to DAYS_AHEAD)
        return CartSlots(instant, notice, days, note)
    }

    /**
     * Books the cart for the signed-in customer at one of their addresses with a professional who is free for the
     * whole visit and can do every task: from the same area first, then by rating. Held unpaid; pay it as any booking.
     */
    suspend fun book(request: CartBookingRequest, key: String): Booking {
        val c = content()
        val w = c.words
        val me = session() ?: throw ApiError.Unauthorized()
        val address = server.addresses(me.customerId).firstOrNull { it.id == request.addressId }
            ?: throw ApiError.Invalid("addressId", w.say("cart.book.address"))
        val city = address.city ?: throw ApiError.Invalid("addressId", w.say("cart.book.addressCity"))
        if (request.city.isNotBlank() && rules.city(request.city).id != city.id) {
            throw ApiError.Invalid("city", w.say("cart.book.otherCity", "city" to city.name))
        }
        if (request.repeat > 1) throw ApiError.Invalid("repeat", WEEKLY_NEEDS_SERVER)
        val cart = rules.cart(city.id, request.items, c)
        val candidates = rules.candidates(cart)
        if (cart.items.size > LIMITS.maxItems || cart.totalMinutes > LIMITS.maxMinutes) {
            throw ApiError.Invalid("items", rules.problem(cart, candidates, w)!!)
        }
        if (candidates.isEmpty()) throw ApiError.SlotUnavailable()
        business.tipProblem(request.tip)?.let { throw ApiError.Invalid("tip", it) }
        val now = clock.now()
        val length = visitMinutes(cart.totalMinutes).minutes
        val start: Instant
        val freeFrom: Instant
        if (request.mode == CartMode.INSTANT) {
            val plan = rules.instantPlan(length, now, w)
            if (!plan.inHours) throw ApiError.SlotUnavailable()
            start = plan.start
            freeFrom = plan.freeFrom
        } else {
            start = rules.scheduledStart(request.start?.let(::instant), length, now, w)
            freeFrom = start
        }
        val promo = promotions.promos(cart, request.coupon, request.usePass, strict = true, w)
        val bill = rules.bill(cart, start, request.tip, promo.offer)
        val ordered = candidates
            .sortedWith(compareByDescending<Professional> { it.area.equals(address.area, ignoreCase = true) }.thenByDescending { it.rating })
            .let { list -> request.preferredMaidId?.let { id -> list.sortedByDescending { it.id == id } } ?: list }
        val visit = BuiltInServer.CartVisit(
            customerId = me.customerId,
            candidates = ordered,
            start = start,
            minutes = length.inWholeMinutes.toInt(),
            freeFrom = freeFrom,
            service = cart.items.first().item.serviceType,
            tasks = cart.items.map { BookedTask(it.item.id, it.item.name, it.minutes) },
            customer = CustomerDetails(saved.get().names[me.customerId] ?: "Customer", me.mobile, address.line()),
            pricePaise = bill.total,
            surchargePaise = bill.surcharge?.amount?.times(100L) ?: 0,
            tipPaise = bill.tip,
            discountPaise = bill.discount,
            discountLabel = promo.offer?.label?.takeIf { bill.off > 0 },
            image = cart.items.first().item.image,
            title = w.taskTitle(cart.items.map { it.item.name }),
        )
        val booking = server.bookCart(visit, "cart|${me.customerId}|$request", key)
        val lat = address.lat
        val lng = address.lng
        if (lat != null && lng != null) saved.update { it.copy(homes = it.homes + (booking.id to HomePoint(me.customerId, lat, lng))) }
        return booking
    }

    /** Whether the customer's favourite professional can take this visit, and a sentence saying so. */
    private suspend fun preferred(maidId: String?, cart: CartLines, candidates: List<Professional>, mode: CartMode, start: Instant?, w: Words): PreferredPro? {
        if (maidId.isNullOrBlank()) return null
        val pro = server.professionals.firstOrNull { it.id == maidId } ?: return null
        val first = pro.name.substringBefore(' ')
        if (candidates.none { it.id == maidId }) return PreferredPro(maidId, pro.name, false, w.say("cart.preferred.cant", "name" to first))
        if (mode == CartMode.SCHEDULED && start == null) return PreferredPro(maidId, pro.name, null, w.say("cart.preferred.pickTime", "name" to first))
        val length = visitMinutes(cart.totalMinutes).minutes
        val plan = if (mode == CartMode.INSTANT) rules.instantPlan(length, clock.now(), w) else null
        val from = plan?.freeFrom ?: start ?: return null
        val begin = plan?.start ?: start!!
        val free = server.availability { it.isFree(pro, from, begin, begin + length) }
        return if (free) PreferredPro(maidId, pro.name, true, w.say("cart.preferred.free", "name" to first))
        else PreferredPro(maidId, pro.name, false, w.say("cart.preferred.busy", "name" to first))
    }

    private fun instant(text: String): Instant = runCatching { Instant.parse(text) }.getOrNull()
        ?: throw ApiError.Invalid("start", "That time isn't one we know")

    companion object {
        const val WEEKLY_NEEDS_SERVER = "Weekly visits need the maid-booking server. Book one visit here."
    }
}
