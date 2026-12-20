package com.maidondemand.core.admin

import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

/**
 * One version of the business rules. Versions are never edited: a change is published as the next version, and
 * each booking keeps the version it was sold under.
 *
 * @param createdBy the account that published it, or "system" for the starting rules
 */
data class RuleVersion(
    val version: Int,
    val effectiveFrom: Instant,
    val createdAt: Instant,
    val createdBy: String,
    val note: String,
    val rules: Rules,
)

/**
 * The newest version whose start has come, from [versions] newest first; null if none has started. The server
 * applies the same rule.
 */
fun inForce(versions: List<RuleVersion>, now: Instant): RuleVersion? =
    versions.filter { it.effectiveFrom <= now }.maxByOrNull { it.version }

/**
 * Every number the business runs on, as the server's rule set holds them. Rupee amounts the server keeps to the
 * paisa are in paise; those it keeps in whole rupees are in rupees, as named.
 */
data class Rules(
    val pricing: Pricing,
    val slots: Slots,
    /** Most notice first. With less notice than every tier, nothing is refunded. */
    val refunds: List<RefundTier>,
    val partner: Partner,
    val money: Money,
    val pass: Pass = Pass(),
) {
    /**
     * @param durationsMinutes the visit lengths customers can choose, shortest first
     * @param surcharges the busy-time charges; when several apply, the largest is charged
     * @param boostRupees what a customer adds to reach professionals outside their hours; 0 turns boosts off
     */
    data class Pricing(
        val durationsMinutes: List<Int>,
        val gstPercent: Int,
        val surcharges: List<Surcharge>,
        val tipOptionsRupees: List<Int>,
        val maxTipRupees: Int,
        val serviceFeePaise: Long,
        val boostRupees: Int,
    )

    /** Charged on visits starting from [from] until (not at) [until] on [days]; empty [days] is every day. */
    data class Surcharge(
        val label: String,
        val days: Set<DayOfWeek>,
        val from: LocalTime,
        val until: LocalTime,
        val amountPaise: Long,
    )

    /** Visits start every [startEveryMinutes] from [firstStart], end by [lastEnd], and open [daysAhead] days ahead. */
    data class Slots(
        val firstStart: LocalTime,
        val lastEnd: LocalTime,
        val startEveryMinutes: Int,
        val minLeadMinutes: Int,
        val daysAhead: Int,
        val arrivalWindowMinutes: Int,
    )

    /** Cancelling at least [hoursBefore] hours before the visit refunds [refundPercent]% of it. */
    data class RefundTier(val hoursBefore: Int, val refundPercent: Int)

    /** The platform's share of each visit, and how long a professional has to accept a booking. */
    data class Partner(val commissionPercent: Int, val acceptWithinMinutes: Int)

    /** The customers' in-app balance ("Money"), in whole rupees. */
    data class Money(
        val topUpOptions: List<Int>,
        val minTopUp: Int,
        val maxTopUp: Int,
        val topUpBonusPercent: Int,
        val bonusMinTopUp: Int,
        val bonusExpiryDays: Int,
        val bonusMaxSharePercent: Int,
        val referrerReward: Int,
        val refereeReward: Int,
        val referralExpiryDays: Int,
    )

    /**
     * The Pass: [priceRupees] for the services of [visits] visits of up to [maxMinutes], within [validityDays].
     * [onSale] false stops new ones; passes already bought keep working.
     */
    data class Pass(
        val onSale: Boolean = true,
        val priceRupees: Int = 165,
        val visits: Int = 3,
        val validityDays: Int = 30,
        val maxMinutes: Int = 60,
    )
}
