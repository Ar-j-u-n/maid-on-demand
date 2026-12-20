package com.maidondemand.builtin

import com.maidondemand.builtin.Shop.Companion.PASS_LABEL
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.store.CartPromo
import com.maidondemand.core.store.CouponOffer
import com.maidondemand.core.store.OwnedPass
import com.maidondemand.core.store.PassInfo
import com.maidondemand.core.store.PassLine
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime

/**
 * Coupons and the Pass, as the server's PromoService has them: the coupons on offer and why one doesn't apply to a
 * cart, buying the Pass (simulated UPI or card, or real Money) and taking a visit's services off it. Uses are counted
 * from the customer's bookings, never stored, so a cancelled visit or a lapsed hold gives its use back.
 */
internal class Promotions(
    private val server: BuiltInServer,
    private val clock: AppClock,
    private val ids: IdGenerator,
    private val saved: Saved<ShopState>,
    /** Who is signed in, as the server reads it from the token. */
    private val session: () -> Session?,
    private val content: suspend () -> ServerContent,
) {
    private val zone get() = clock.zone

    suspend fun coupons(): List<CouponOffer> = COUPONS.map { CouponOffer(it.code, it.title, it.description, it.conditions) }

    suspend fun pass(): PassInfo {
        val w = content().words
        val me = session() ?: throw ApiError.Unauthorized()
        val active = activePass(me.customerId)
        return if (active != null) {
            PassInfo(
                onSale = true, price = PASS.price, visits = PASS.visits, validityDays = PASS.days, maxMinutes = PASS.maxMinutes,
                title = w.say("promo.yourPass"),
                caption = w.say("promo.pass.left", "visits" to Labels.plural(active.left, "visit", "visits"), "day" to shortDay(active.expiresAt)),
                current = OwnedPass(active.id, PASS.visits, active.left, PASS.maxMinutes, active.expiresAt.toString()),
            )
        } else {
            PassInfo(
                onSale = true, price = PASS.price, visits = PASS.visits, validityDays = PASS.days, maxMinutes = PASS.maxMinutes,
                title = w.say("promo.getPass"),
                caption = w.say("promo.pass.terms", "visits" to PASS.visits, "minutes" to Labels.minutes(PASS.maxMinutes),
                    "price" to Labels.rupees(PASS.price), "days" to PASS.days),
            )
        }
    }

    /** Buys the Pass (simulated UPI or card, or real Money), once per key. */
    suspend fun buyPass(method: PaymentMethod, key: String): PassInfo {
        val w = content().words
        val me = session() ?: throw ApiError.Unauthorized()
        val already = saved.get().passes.any { it.key == key }
        if (!already) {
            if (activePass(me.customerId) != null) throw ApiError.Invalid("pass", w.say("promo.youAlreadyHavePass"))
            when (method) {
                PaymentMethod.BALANCE -> server.spendMoney(me.customerId, PASS.price, "Pass", "pass:$key")
                else -> if (server.paymentDeclined()) throw ApiError.PaymentDeclined("Your bank declined the payment (simulated).")
            }
            val now = clock.now()
            saved.update { it.copy(passes = it.passes + PassRecord("pass-" + ids.idempotencyKey().take(8), me.customerId, key, now, now + PASS.days.days)) }
        }
        return pass()
    }

    /** The customer's Pass while it has visits and time left: visits held or paid with it count as used. */
    suspend fun activePass(customerId: String): ActivePass? {
        val now = clock.now()
        val record = saved.get().passes.filter { it.customerId == customerId && it.expiresAt > now }.maxByOrNull { it.boughtAt } ?: return null
        val used = server.allBookings(customerId).count { it.discountLabel == PASS_LABEL && it.counts(now) && it.createdAt >= record.boughtAt }
        val left = PASS.visits - used
        return if (left > 0) ActivePass(record.id, left, record.expiresAt) else null
    }

    /**
     * What comes off the cart: the Pass when asked for and it fits, else the coupon when it applies, with the line
     * the bill shows for each. [strict] (booking) refuses what doesn't apply; a quote says why instead.
     */
    suspend fun promos(cart: CartLines, coupon: String?, usePass: Boolean, strict: Boolean, w: Words): Promos {
        val me = session()
        val wantsCoupon = coupon?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        var offer: Offer? = null
        var passLine: PassLine? = null
        var passApplied = false
        if (me != null) {
            val active = activePass(me.customerId)
            var problem: String? = null
            if (active != null) {
                val fits = cart.totalMinutes <= PASS.maxMinutes
                if (usePass && fits) {
                    offer = Offer(PASS_LABEL, cart.itemTotal)
                    passApplied = true
                } else if (usePass) {
                    problem = w.say("cart.pass.tooLong", "most" to Labels.minutes(PASS.maxMinutes), "minutes" to Labels.minutes(cart.totalMinutes))
                }
                passLine = PassLine(true, passApplied, w.say("cart.pass.yours"),
                    w.say("cart.pass.yours.caption", "visits" to Labels.plural(active.left, "visit", "visits"), "most" to Labels.minutes(PASS.maxMinutes)), problem)
            } else {
                if (usePass) problem = w.say("cart.pass.none")
                passLine = PassLine(false, false, w.say("cart.pass.get"),
                    w.say("cart.pass.get.caption", "visits" to PASS.visits, "price" to Labels.rupees(PASS.price)), problem)
            }
            if (strict && problem != null) throw ApiError.Invalid("usePass", problem)
        } else if (strict && usePass) {
            throw ApiError.Invalid("usePass", w.say("cart.pass.signIn"))
        }
        var applied: String? = null
        var note: String? = null
        var couponProblem: String? = null
        if (wantsCoupon != null) {
            if (passApplied) {
                couponProblem = w.say("cart.coupon.notWithPass")
            } else {
                val found = COUPONS.firstOrNull { it.code == wantsCoupon }
                couponProblem = when {
                    me == null -> w.say("promo.signUseCoupon")
                    found == null -> w.say("promo.coupon.unknown", "code" to wantsCoupon)
                    else -> couponRefusal(found, me.customerId, cart.itemTotal, w)
                }
                if (couponProblem == null && found != null) {
                    offer = Offer(w.say("cart.bill.coupon", "code" to found.code), found.discountOn(cart.itemTotal))
                    applied = found.code
                    note = found.title
                }
            }
            if (strict && couponProblem != null) throw ApiError.Invalid("coupon", couponProblem)
        }
        return Promos(offer, CartPromo(applied, note, couponProblem, passLine))
    }

    private suspend fun couponRefusal(coupon: Coupon, customerId: String, itemTotal: Long, w: Words): String? {
        val now = clock.now()
        val mine = server.allBookings(customerId)
        val label = w.say("cart.bill.coupon", "code" to coupon.code)
        val uses = mine.count { it.discountLabel == label && it.counts(now) }
        return when {
            coupon.firstVisitOnly && mine.any { it.payment?.status == PaymentStatus.SUCCEEDED } ->
                w.say("promo.coupon.firstOnly", "code" to coupon.code)
            uses >= coupon.perCustomer && coupon.perCustomer == 1 -> w.say("promo.coupon.used", "code" to coupon.code)
            uses >= coupon.perCustomer -> w.say("promo.coupon.usedUp", "code" to coupon.code, "visits" to coupon.perCustomer)
            itemTotal < coupon.minOrder * 100L -> w.say(
                "promo.coupon.minOrder", "code" to coupon.code, "minimum" to Labels.rupees(coupon.minOrder),
                "more" to Labels.rupees(coupon.minOrder * 100L - itemTotal),
            )
            else -> null
        }
    }

    private fun shortDay(at: Instant): String {
        val date = at.toLocalDateTime(zone).date
        return "${date.day} " + date.month.name.lowercase().replaceFirstChar(Char::uppercase).take(3)
    }

    /** Held or paid: it uses a coupon or a Pass visit. A cancelled or lapsed one gives it back. */
    private fun Booking.counts(now: Instant): Boolean = status == BookingStatus.CONFIRMED || (status == BookingStatus.PENDING_PAYMENT && holdsSlot(now))

    /** The coupons on offer, as the server's demo data has them. */
    private class Coupon(
        val code: String, val title: String, val description: String, val percent: Int?, val flat: Int?, val maxOff: Int?,
        val minOrder: Int, val firstVisitOnly: Boolean, val perCustomer: Int,
    ) {
        fun discountOn(itemTotal: Long): Long {
            val off = when {
                flat != null -> flat * 100L
                else -> (itemTotal * percent!! / 100 / 100) * 100 // whole rupees, rounded down
            }
            return minOf(maxOff?.let { minOf(off, it * 100L) } ?: off, itemTotal)
        }

        val conditions: String get() = buildList {
            if (percent != null && maxOff != null) add("Up to ₹$maxOff off.")
            if (minOrder > 0) add("On services of ₹$minOrder or more.")
            add(if (firstVisitOnly) "First visit only." else if (perCustomer > 1) "Use it on up to $perCustomer visits." else "Once per customer.")
        }.joinToString(" ")
    }

    private class PassTerms(val price: Int, val visits: Int, val days: Int, val maxMinutes: Int)

    private companion object {
        val PASS = PassTerms(price = 165, visits = 3, days = 30, maxMinutes = 60)
        val COUPONS = listOf(
            Coupon("WELCOME50", "50% off your first visit", "For your first booking with us.", percent = 50, flat = null,
                maxOff = 150, minOrder = 0, firstVisitOnly = true, perCustomer = 1),
            Coupon("CLEAN100", "₹100 off services of ₹499 or more", "Any visit, up to three times.", percent = null, flat = 100,
                maxOff = null, minOrder = 499, firstVisitOnly = false, perCustomer = 3),
        )
    }
}

/** The customer's Pass now: its id, visits left and when it ends. */
internal class ActivePass(val id: String, val left: Int, val expiresAt: Instant)

/** What comes off the cart ([offer], if anything) and what the quote says about coupons and the Pass ([view]). */
internal class Promos(val offer: Offer?, val view: CartPromo)
