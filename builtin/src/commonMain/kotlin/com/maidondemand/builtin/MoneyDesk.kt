package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.format.money
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.Payment
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.WalletEntry
import com.maidondemand.core.model.WalletEntryType
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * The customer's Money, built in: a ledger of entries per customer (cash, and bonus lots that expire), worked out into
 * a balance by [WalletBook]. Top-ups, referral codes and their rewards, spending and adding Money for the shop, and the
 * entries a payment from Money or a refund into it writes. Each entry has a reference that is unique per customer, as
 * the server's unique key, so nothing is credited or debited twice.
 *
 * Not locked itself: [BuiltInServer] calls it with its lock held.
 */
internal class MoneyDesk(
    private val records: ServerRecords,
    private val clock: AppClock,
    private val ids: IdGenerator,
    private val simulation: SimulationController,
    business: BusinessRules,
) {
    private val terms = business.wallet
    private val state get() = records.state

    fun walletOf(customerId: String): Wallet = WalletBook.balance(state.ledger[customerId].orEmpty(), clock.now(), terms)

    /** Adds whole rupees with UPI or a card. A repeated key answers with the balance; a declined one can be retried. */
    fun topUp(customerId: String, amount: Int, method: PaymentMethod, key: String): Wallet {
        if (key.isBlank()) throw ApiError.Invalid("Idempotency-Key", "Idempotency key is required.")
        val fingerprint = "topup|$customerId|$amount|$method"
        state.topUps[key]?.let { earlier ->
            if (earlier != fingerprint) throw ApiError.IdempotencyMismatch()
            return walletOf(customerId)
        }
        if (method == PaymentMethod.BALANCE) throw ApiError.Invalid("method", "Top up with UPI or a card.")
        terms.topUpProblem(amount)?.let { throw ApiError.Invalid("amount", it) }
        if (simulation.shouldFail(Failure.PAYMENT_DECLINED)) {
            throw ApiError.PaymentDeclined("Your bank declined the payment (simulated).")
        }
        val now = clock.now()
        val credits = buildList {
            add(entry(WalletEntryType.TOP_UP, bonus = false, amount * 100L, "Added with ${method.label}", now, "topup:$key"))
            val extra = terms.bonusPaiseFor(amount)
            if (extra > 0) add(bonusEntry(WalletEntryType.TOP_UP_BONUS, extra, "${terms.bonusPercent}% extra on ₹$amount", now, "topup-bonus:$key"))
        }
        records.save(state.copy(ledger = state.ledger.append(customerId, credits), topUps = state.topUps + (key to fingerprint)))
        return walletOf(customerId)
    }

    /** The customer's code to share (once they have a paid visit), their rewards and the friends who joined. */
    fun referral(customerId: String): ReferralStatus {
        val unlocked = state.bookings.any { it.customerId == customerId && it.status == BookingStatus.CONFIRMED }
        var code = state.referralCodes[customerId]
        if (code == null && unlocked) {
            code = newCode(customerId)
            records.save(state.copy(referralCodes = state.referralCodes + (customerId to code)))
        }
        val friends = state.referrals.values.filter { it.referrerId == customerId }
        return ReferralStatus(
            code = code,
            unlocked = unlocked,
            referrerReward = terms.referrerReward,
            refereeReward = terms.refereeReward,
            friendsJoined = friends.size,
            friendsRewarded = friends.count { it.rewarded },
            earnedPaise = state.ledger[customerId].orEmpty().filter { it.type == WalletEntryType.REFERRAL_REWARD }.sumOf { it.amountPaise },
            joinedWith = state.referrals[customerId]?.code,
            canUseCode = state.referrals[customerId] == null && !hasPaidVisit(customerId),
        )
    }

    /** A new customer uses a friend's code: the welcome bonus now, the friend's reward after the first visit. */
    fun useReferralCode(customerId: String, code: String): Wallet {
        val normalized = code.trim().uppercase()
        val owner = state.referralCodes.entries.firstOrNull { it.value == normalized }?.key
            ?: throw ApiError.Invalid("code", if (normalized.isEmpty()) "Enter a referral code." else "No referral code $normalized.")
        when {
            owner == customerId -> throw ApiError.Invalid("code", "You can't use your own referral code.")
            state.referrals[customerId] != null -> throw ApiError.Invalid("code", "You have already used a referral code.")
            hasPaidVisit(customerId) -> throw ApiError.Invalid("code", "Referral codes are for new customers, before their first visit.")
        }
        val now = clock.now()
        val welcome = bonusEntry(WalletEntryType.WELCOME_REWARD, terms.refereeReward * 100L, "Joined with $normalized", now, "welcome:$customerId")
        records.save(
            state.copy(
                referrals = state.referrals + (customerId to ReferralRecord(normalized, owner, now.toEpochMilliseconds())),
                ledger = state.ledger.append(customerId, listOf(welcome)),
            ),
        )
        return walletOf(customerId)
    }

    /**
     * Pays [rupees] from the customer's Money (bonus first, as for a visit), once per [reference]. Not enough:
     * [ApiError.PaymentDeclined] with how much there is.
     */
    fun spendMoney(customerId: String, rupees: Int, note: String, reference: String) {
        val ledger = state.ledger[customerId].orEmpty()
        if (ledger.any { it.reference.startsWith("$reference:") }) return
        val wallet = walletOf(customerId)
        val (bonus, cash) = wallet.split(rupees) ?: throw ApiError.PaymentDeclined(notEnough(wallet, rupees))
        val debits = debits(bonus, cash, note, clock.now(), bonusReference = "$reference:bonus", cashReference = "$reference:cash")
        records.save(state.copy(ledger = state.ledger.append(customerId, debits)))
    }

    /** Adds [paise] to the customer's Money as cash, once per [reference]; answers with the balance. */
    fun addMoney(customerId: String, paise: Long, type: WalletEntryType, note: String, reference: String): Wallet {
        records.save(state.copy(ledger = state.ledger.append(customerId, listOf(entry(type, bonus = false, paise, note, clock.now(), reference)))))
        return walletOf(customerId)
    }

    /** What paying [bonus] and [cash] paise from Money writes: the bonus first, each only when there is some. */
    fun debits(bonus: Long, cash: Long, note: String, at: Instant, bonusReference: String, cashReference: String): List<WalletEntry> =
        listOfNotNull(
            bonus.takeIf { it > 0 }?.let { entry(WalletEntryType.PAYMENT, bonus = true, -it, note, at, bonusReference) },
            cash.takeIf { it > 0 }?.let { entry(WalletEntryType.PAYMENT, bonus = false, -it, note, at, cashReference) },
        )

    /** "Not enough balance: ₹120 available for ₹449." */
    fun notEnough(wallet: Wallet, rupees: Int): String = "Not enough balance: ${money(wallet.totalPaise)} available for ₹$rupees."

    /**
     * A refund into Money. From a Money payment: cash first, up to what cash paid, the rest as bonus with a fresh
     * expiry. From a card or UPI payment: all cash.
     */
    fun refundCredits(booking: Booking, payment: Payment, refund: Long): List<WalletEntry> {
        val now = clock.now()
        val note = "Refund for ${booking.id}"
        if (payment.method != PaymentMethod.BALANCE) {
            return listOf(entry(WalletEntryType.REFUND, bonus = false, refund, note, now, "refund:${booking.id}"))
        }
        val cashPaid = -(state.ledger[booking.customerId].orEmpty().firstOrNull { it.reference == "pay:${payment.id}" }?.amountPaise ?: 0)
        val cashBack = minOf(refund, cashPaid)
        return listOfNotNull(
            cashBack.takeIf { it > 0 }?.let { entry(WalletEntryType.REFUND, bonus = false, it, note, now, "refund:${booking.id}") },
            (refund - cashBack).takeIf { it > 0 }?.let { bonusEntry(WalletEntryType.REFUND, it, note, now, "refund-bonus:${booking.id}") },
        )
    }

    /**
     * The friend who shared the code earns their reward once this customer's first visit is over: the referrals and
     * ledger after rewarding everyone due by [bookings], or null when nobody is.
     */
    fun settleReferrals(bookings: List<Booking>, now: Instant): Pair<Map<String, ReferralRecord>, Map<String, List<WalletEntry>>>? {
        var referrals = state.referrals
        var ledger = state.ledger
        for ((refereeId, record) in state.referrals) {
            if (record.rewarded) continue
            val visited = bookings.any { it.customerId == refereeId && it.status == BookingStatus.CONFIRMED && it.hasEnded(now) }
            if (!visited) continue
            val reward = bonusEntry(WalletEntryType.REFERRAL_REWARD, terms.referrerReward * 100L, "A friend finished their first visit", now, "referral:$refereeId")
            ledger = ledger.append(record.referrerId, listOf(reward))
            referrals = referrals + (refereeId to record.copy(rewardedAt = now.toEpochMilliseconds()))
        }
        return if (referrals == state.referrals) null else referrals to ledger
    }

    private fun hasPaidVisit(customerId: String): Boolean =
        state.bookings.any { it.customerId == customerId && it.payment?.status == PaymentStatus.SUCCEEDED }

    private fun newCode(customerId: String): String {
        val taken = state.referralCodes.values.toSet()
        var seed = customerId.hashCode().toLong()
        while (true) {
            val random = kotlin.random.Random(seed++)
            val code = (1..6).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")
            if (code !in taken) return code
        }
    }

    private fun entry(type: WalletEntryType, bonus: Boolean, paise: Long, note: String, at: Instant, reference: String) =
        WalletEntry(ids.idempotencyKey(), type, bonus, paise, note, at, null, reference)

    private fun bonusEntry(type: WalletEntryType, paise: Long, note: String, at: Instant, reference: String) =
        WalletEntry(ids.idempotencyKey(), type, true, paise, note, at, at + terms.bonusExpiryDays.days, reference)

    private companion object {
        const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}

/** Appends unless an entry with the same reference is there already (the server's unique key). */
internal fun Map<String, List<WalletEntry>>.append(customerId: String, entries: List<WalletEntry>): Map<String, List<WalletEntry>> {
    if (entries.isEmpty()) return this
    val current = this[customerId].orEmpty()
    val references = current.map { it.reference }.toSet()
    return this + (customerId to current + entries.filter { it.reference !in references })
}
