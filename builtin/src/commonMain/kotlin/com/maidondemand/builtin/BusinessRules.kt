package com.maidondemand.builtin

import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.QuoteLine
import com.maidondemand.core.api.RefundStep
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.WalletTerms
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Extra charge for a visit that starts in a busy window. [days] empty means every day. */
data class Surcharge(val label: String, val days: Set<DayOfWeek>, val from: LocalTime, val until: LocalTime, val amount: Int)

/** Cancelling at least [hoursBefore] hours ahead refunds [refundPercent]% of the visit. */
data class RefundTier(val hoursBefore: Int, val refundPercent: Int)

/**
 * The built-in backend's copy of the maid-booking server's business rules (version 1 there, see its
 * `RuleSet.standard()`), so the app behaves the same offline. Against the server the app never uses this:
 * prices, surcharges and refunds come from the server's quotes and bookings.
 *
 * Prices include GST; tips go to the professional in full, outside GST, and are always refunded.
 */
data class BusinessRules(
    val version: Int,
    val durationsMinutes: List<Int>,
    val gstPercent: Int,
    val surcharges: List<Surcharge>,
    val tipOptions: List<Int>,
    val maxTip: Int,
    /** Most notice first. */
    val refundTiers: List<RefundTier>,
    val arrivalWindow: Duration,
    /** Money: top-ups, bonus and referral rewards. */
    val wallet: WalletTerms = WalletTerms.STANDARD,
) {
    /** The largest surcharge for a visit starting at [start], if any. */
    fun surchargeFor(start: Instant, zone: TimeZone): Surcharge? {
        val local = start.toLocalDateTime(zone)
        return surcharges
            .filter { (it.days.isEmpty() || local.dayOfWeek in it.days) && local.time >= it.from && local.time < it.until }
            .maxByOrNull { it.amount }
    }

    fun tipProblem(tip: Int): String? = if (tip in 0..maxTip) null else "A tip can be ₹0 to ₹$maxTip."

    /** Refund percentage for this much notice. */
    fun refundPercent(notice: Duration): Int = refundTiers.firstOrNull { notice >= it.hoursBefore.hours }?.refundPercent ?: 0

    /** Refund of [paid], of which [tip] is the tip, with [notice] before the visit (whole rupees, rounded down). */
    fun refund(paid: Int, tip: Int, notice: Duration): Int = refundAt(paid, tip, refundPercent(notice))

    /** The checkout quote for one one-hour visit with a professional charging [rate]. */
    fun quote(
        professionalName: String,
        service: ServiceType,
        rate: Int,
        startAt: Instant,
        tip: Int,
        zone: TimeZone,
    ): PriceQuote {
        val busy = surchargeFor(startAt, zone)
        val taxed = rate + (busy?.amount ?: 0)
        val total = taxed + tip
        val lines = buildList {
            add(QuoteLine(QuoteLine.Kind.VISIT, "${service.label}, 60 min", rate))
            busy?.let { add(QuoteLine(QuoteLine.Kind.SURCHARGE, it.label, it.amount)) }
            if (tip > 0) add(QuoteLine(QuoteLine.Kind.TIP, "Tip for ${professionalName.substringBefore(' ')}", tip))
        }
        return PriceQuote(
            ruleVersion = version,
            lines = lines,
            total = total,
            gstPercent = gstPercent,
            gstIncluded = ((taxed * gstPercent * 100.0) / (100 + gstPercent)).roundToInt() / 100.0,
            arriveBy = startAt + arrivalWindow,
            refunds = refundTiers.map { RefundStep(startAt - it.hoursBefore.hours, it.refundPercent, refundAt(total, tip, it.refundPercent)) },
            cancellationPolicy = summary(),
            tipOptions = tipOptions,
        )
    }

    /** The same sentence the server writes. */
    fun summary(): String {
        if (refundTiers.isEmpty() || refundTiers.first().refundPercent == 0) {
            return "Visits can't be refunded once booked. Tips and boosts are always refunded."
        }
        val steps = refundTiers.joinToString(", ") { tier ->
            val what = if (tier.refundPercent == 100) "Full refund" else "${tier.refundPercent}% refund"
            val hours = if (tier.hoursBefore == 1) "1 hour" else "${tier.hoursBefore} hours"
            what + if (tier.hoursBefore == 0) " until the visit starts" else " up to $hours before the visit"
        }
        val end = if (refundTiers.last().hoursBefore == 0) "." else ", then no refund."
        return "$steps$end Tips and boosts are always refunded."
    }

    /** Whole rupees, rounded down: the server refunds to the paisa and the app never shows more than that. */
    private fun refundAt(paid: Int, tip: Int, percent: Int): Int {
        val tipPart = tip.coerceIn(0, paid)
        return (paid - tipPart) * percent / 100 + tipPart
    }

    companion object {
        /** Mirrors the server's starting rules. */
        val STANDARD = BusinessRules(
            version = 1,
            durationsMinutes = listOf(30, 60, 90, 120),
            gstPercent = 5,
            surcharges = listOf(
                Surcharge("Weekend morning", setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), LocalTime(8, 0), LocalTime(11, 0), 20),
            ),
            tipOptions = listOf(20, 30, 50),
            maxTip = 500,
            refundTiers = listOf(RefundTier(24, 100), RefundTier(2, 50)),
            arrivalWindow = 30.minutes,
        )
    }
}
