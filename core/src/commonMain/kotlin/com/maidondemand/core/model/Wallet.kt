package com.maidondemand.core.model

import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * The customer's in-app balance, shown as "Money". Amounts are paise: a top-up's bonus can be ₹12.50.
 *
 * Two buckets, as on the server: cash (added or refunded money, never expires) and bonus (given by the platform,
 * spent first, expires). The balance is always worked out from [entries]; nothing else is stored.
 */
data class Wallet(
    val cashPaise: Long,
    val bonusPaise: Long,
    /** Bonus that ran out before it was spent. */
    val expiredPaise: Long,
    /** The bonus that expires soonest, or null if none will. */
    val nextExpiry: BonusExpiry?,
    /** Newest first. */
    val entries: List<WalletEntry>,
    val terms: WalletTerms,
) {
    val totalPaise: Long get() = cashPaise + bonusPaise

    /** Whether the balance can pay [rupees] on its own: bonus first, up to the terms' share, then cash. */
    fun covers(rupees: Int): Boolean = split(rupees) != null

    /** How [rupees] would be paid (bonus, cash) in paise, or null when the balance is short. */
    fun split(rupees: Int): Pair<Long, Long>? {
        val price = rupees * 100L
        val fromBonus = minOf(bonusPaise, terms.bonusCapPaise(rupees), price).coerceAtLeast(0)
        val fromCash = price - fromBonus
        return if (fromCash > cashPaise) null else fromBonus to fromCash
    }

    companion object {
        fun empty(terms: WalletTerms = WalletTerms.STANDARD) = Wallet(0, 0, 0, null, emptyList(), terms)
    }
}

data class BonusExpiry(val paise: Long, val at: Instant)

@Serializable
enum class WalletEntryType(val title: String) {
    TOP_UP("Money added"),
    TOP_UP_BONUS("Top-up bonus"),
    PAYMENT("Paid for a booking"),
    REFUND("Refund"),
    REFERRAL_REWARD("Friend's first visit"),
    WELCOME_REWARD("Welcome bonus"),
    ADJUSTMENT("Adjustment by support"),
    GIFT_CARD("Gift card"),
    GOODWILL("Bonus for a missed visit"),
}

/** One movement of the balance. [amountPaise] is signed: money in is positive. */
@Serializable
data class WalletEntry(
    val id: String,
    val type: WalletEntryType,
    /** In the bonus bucket (spent first, expires) rather than cash. */
    val bonus: Boolean,
    val amountPaise: Long,
    val note: String,
    @Serializable(with = InstantMillisSerializer::class) val at: Instant,
    @Serializable(with = InstantMillisSerializer::class) val expiresAt: Instant? = null,
    /** Unique per account: the same event is never recorded twice. */
    val reference: String = "",
)

/** Top-up chips, limits, bonus and referral rewards. The server sends its own; this mirrors its version 1. */
data class WalletTerms(
    val topUpOptions: List<Int>,
    val minTopUp: Int,
    val maxTopUp: Int,
    val bonusPercent: Int,
    /** The smallest top-up that earns the bonus. */
    val bonusMinTopUp: Int,
    val bonusExpiryDays: Int,
    /** The most of a price bonus may pay, in percent. */
    val bonusMaxSharePercent: Int,
    val referrerReward: Int,
    val refereeReward: Int,
) {
    /** Bonus earned by adding [rupees]: rounded half up to the paisa, as on the server. */
    fun bonusPaiseFor(rupees: Int): Long = if (bonusPercent > 0 && rupees >= bonusMinTopUp) rupees.toLong() * bonusPercent else 0

    fun bonusCapPaise(rupees: Int): Long = rupees.toLong() * bonusMaxSharePercent

    fun topUpProblem(rupees: Int): String? =
        if (rupees in minTopUp..maxTopUp) null else "Add between ₹$minTopUp and ₹${grouped(maxTopUp)}."

    private fun grouped(rupees: Int) = com.maidondemand.core.format.rupees(rupees).removePrefix("₹")

    companion object {
        /** The server's `WalletRules.standard()`. */
        val STANDARD = WalletTerms(
            topUpOptions = listOf(250, 500, 1000),
            minTopUp = 100,
            maxTopUp = 10_000,
            bonusPercent = 5,
            bonusMinTopUp = 250,
            bonusExpiryDays = 15,
            bonusMaxSharePercent = 100,
            referrerReward = 100,
            refereeReward = 50,
        )
    }
}

/** Where a cancelled card or UPI payment goes back to. A payment from Money always goes back to Money. */
@Serializable
enum class RefundTo { ORIGINAL, BALANCE }

/**
 * Inviting friends. The code appears after the customer's first confirmed visit ([unlocked]). A new customer may
 * use one friend's code before their first paid visit ([canUseCode]).
 */
data class ReferralStatus(
    val code: String?,
    val unlocked: Boolean,
    val referrerReward: Int,
    val refereeReward: Int,
    val friendsJoined: Int,
    val friendsRewarded: Int,
    val earnedPaise: Long,
    /** The friend's code this customer joined with, if any. */
    val joinedWith: String?,
    val canUseCode: Boolean,
)
