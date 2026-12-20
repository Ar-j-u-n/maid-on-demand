package com.maidondemand.core.admin

import com.maidondemand.core.http.paise
import com.maidondemand.core.http.parseInstant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.serialization.Serializable

/*
 * The rule set on the wire (/api/v1/admin/rules), as the server's RuleSet record writes it. Times are "HH:mm:ss",
 * days are MONDAY..SUNDAY, and rupee amounts kept to the paisa are JSON numbers.
 */

@Serializable
internal data class RuleSetDto(
    val version: Int,
    val effectiveFrom: String,
    val createdAt: String,
    val createdBy: String? = null,
    val note: String? = null,
    val pricing: PricingDto,
    val slots: SlotsDto,
    val cancellation: CancellationDto,
    val partner: PartnerRulesDto,
    val wallet: MoneyRulesDto,
    /** Older servers send none: the starting Pass. */
    val pass: PassRulesDto = PassRulesDto(),
)

@Serializable
internal data class PassRulesDto(
    val enabled: Boolean = true,
    val price: Int = 165,
    val visits: Int = 3,
    val validityDays: Int = 30,
    val maxMinutes: Int = 60,
)

@Serializable
internal data class PricingDto(
    val durationsMinutes: List<Int>,
    val gstPercent: Int,
    val surcharges: List<SurchargeDto> = emptyList(),
    val tipOptions: List<Int> = emptyList(),
    val maxTip: Int,
    val serviceFee: Double,
    val boost: Double,
)

@Serializable
internal data class SurchargeDto(val label: String, val days: List<String> = emptyList(), val from: String, val until: String, val amount: Double)

@Serializable
internal data class SlotsDto(
    val firstStart: String,
    val lastEnd: String,
    val startEveryMinutes: Int,
    val minLeadMinutes: Int,
    val daysAhead: Int,
    val arrivalWindowMinutes: Int,
)

@Serializable
internal data class CancellationDto(val tiers: List<RefundTierDto> = emptyList())

@Serializable
internal data class RefundTierDto(val hoursBefore: Int, val refundPercent: Int)

@Serializable
internal data class PartnerRulesDto(val commissionPercent: Int, val acceptWithinMinutes: Int)

@Serializable
internal data class MoneyRulesDto(
    val topUpOptions: List<Int> = emptyList(),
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

/** The server's RulesDraft. */
@Serializable
internal data class RulesDraftDto(
    val baseVersion: Int,
    val effectiveFrom: String? = null,
    val note: String,
    val pricing: PricingDto,
    val slots: SlotsDto,
    val cancellation: CancellationDto,
    val partner: PartnerRulesDto,
    val wallet: MoneyRulesDto,
    /** Older servers send none: the starting Pass. */
    val pass: PassRulesDto = PassRulesDto(),
)

/** Null for a version the portal can't read (a day or time it doesn't know): such a version is left out. */
internal fun RuleSetDto.toVersion(): RuleVersion? {
    val days = pricing.surcharges.map { s -> s.days.map { d -> DayOfWeek.entries.firstOrNull { it.name == d } ?: return null } }
    return RuleVersion(
        version = version,
        effectiveFrom = parseInstant(effectiveFrom) ?: return null,
        createdAt = parseInstant(createdAt) ?: return null,
        createdBy = createdBy.orEmpty(),
        note = note.orEmpty(),
        rules = Rules(
            pricing = Rules.Pricing(
                durationsMinutes = pricing.durationsMinutes,
                gstPercent = pricing.gstPercent,
                surcharges = pricing.surcharges.mapIndexed { i, s ->
                    Rules.Surcharge(
                        label = s.label,
                        days = days[i].toSet(),
                        from = timeOf(s.from) ?: return null,
                        until = timeOf(s.until) ?: return null,
                        amountPaise = paise(s.amount),
                    )
                },
                tipOptionsRupees = pricing.tipOptions,
                maxTipRupees = pricing.maxTip,
                serviceFeePaise = paise(pricing.serviceFee),
                boostRupees = pricing.boost.toInt(),
            ),
            slots = Rules.Slots(
                firstStart = timeOf(slots.firstStart) ?: return null,
                lastEnd = timeOf(slots.lastEnd) ?: return null,
                startEveryMinutes = slots.startEveryMinutes,
                minLeadMinutes = slots.minLeadMinutes,
                daysAhead = slots.daysAhead,
                arrivalWindowMinutes = slots.arrivalWindowMinutes,
            ),
            refunds = cancellation.tiers.map { Rules.RefundTier(it.hoursBefore, it.refundPercent) },
            partner = Rules.Partner(partner.commissionPercent, partner.acceptWithinMinutes),
            money = with(wallet) {
                Rules.Money(
                    topUpOptions, minTopUp, maxTopUp, topUpBonusPercent, bonusMinTopUp, bonusExpiryDays,
                    bonusMaxSharePercent, referrerReward, refereeReward, referralExpiryDays,
                )
            },
            pass = with(pass) { Rules.Pass(enabled, price, visits, validityDays, maxMinutes) },
        ),
    )
}

internal fun Rules.toDraft(baseVersion: Int, effectiveFrom: kotlin.time.Instant?, note: String) = RulesDraftDto(
    baseVersion = baseVersion,
    effectiveFrom = effectiveFrom?.toString(),
    note = note.trim(),
    pricing = PricingDto(
        durationsMinutes = pricing.durationsMinutes,
        gstPercent = pricing.gstPercent,
        surcharges = pricing.surcharges.map { s ->
            SurchargeDto(s.label, s.days.sortedBy { it.ordinal }.map { it.name }, s.from.toString(), s.until.toString(), rupeesOf(s.amountPaise))
        },
        tipOptions = pricing.tipOptionsRupees,
        maxTip = pricing.maxTipRupees,
        serviceFee = rupeesOf(pricing.serviceFeePaise),
        boost = pricing.boostRupees.toDouble(),
    ),
    slots = SlotsDto(
        slots.firstStart.toString(), slots.lastEnd.toString(), slots.startEveryMinutes, slots.minLeadMinutes,
        slots.daysAhead, slots.arrivalWindowMinutes,
    ),
    cancellation = CancellationDto(refunds.map { RefundTierDto(it.hoursBefore, it.refundPercent) }),
    partner = PartnerRulesDto(partner.commissionPercent, partner.acceptWithinMinutes),
    wallet = with(money) {
        MoneyRulesDto(
            topUpOptions, minTopUp, maxTopUp, topUpBonusPercent, bonusMinTopUp, bonusExpiryDays, bonusMaxSharePercent,
            referrerReward, refereeReward, referralExpiryDays,
        )
    },
    pass = with(pass) { PassRulesDto(onSale, priceRupees, visits, validityDays, maxMinutes) },
)

private fun timeOf(text: String): LocalTime? = runCatching { LocalTime.parse(text) }.getOrNull()

/** Paise as the JSON number of rupees the server reads to the paisa (2050 is 20.5). */
private fun rupeesOf(paise: Long): Double = paise / 100.0
