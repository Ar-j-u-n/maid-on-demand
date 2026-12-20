package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.PaymentResult
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.Payment
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Duration
import kotlin.time.Instant

/**
 * Paying for a held booking, by the server's rules and with simulated instruments only: UPI or a card (the decline
 * test card is declined, as the server's mock gateway declines it; the developer menu can decline or delay any), or
 * the customer's Money. Idempotent per key; a booking already paid, or with a payment in flight, is never charged
 * again. A bank-pending payment is answered after [pendingPaymentDelay] (see [BookingDesk.expireHolds]).
 *
 * Not locked itself: [BuiltInServer] calls it with its lock held.
 */
internal class PaymentDesk(
    private val records: ServerRecords,
    private val money: MoneyDesk,
    private val clock: AppClock,
    private val ids: IdGenerator,
    private val simulation: SimulationController,
    private val pendingPaymentDelay: Duration,
) {
    private val state get() = records.state

    fun pay(request: PayRequest, key: String): PaymentResult {
        // Like the server: the same key with other details (another test card) is a different request.
        val fingerprint = "pay|${request.customerId}|${request.bookingId}|${request.method}" +
            (request.instrument?.let { "|${it.token}" } ?: "")
        records.idempotent(key, fingerprint)?.let { record ->
            val booking = records.bookingById(record.bookingId)
            val payment = booking.payment?.takeIf { it.id == record.paymentId }
                ?: throw ApiError.Server() // record without payment: never happens, but don't guess
            if (payment.status == PaymentStatus.DECLINED) throw ApiError.PaymentDeclined(payment.declineReason ?: "Payment declined.")
            return PaymentResult(records.out(booking), payment)
        }

        val booking = records.ownBooking(request.customerId, request.bookingId)
        when (booking.status) {
            BookingStatus.PENDING_PAYMENT -> Unit
            BookingStatus.CONFIRMED -> return PaymentResult(records.out(booking), booking.payment!!) // already paid
            BookingStatus.EXPIRED -> throw ApiError.HoldExpired()
            BookingStatus.CANCELLED -> throw ApiError.Invalid("booking", "This booking was cancelled.")
        }
        booking.payment?.takeIf { it.status == PaymentStatus.PENDING }?.let {
            // A payment is already in flight with the bank; don't start a second one.
            return PaymentResult(records.out(booking), it)
        }

        val now = clock.now()
        if (request.method == PaymentMethod.BALANCE) return payFromBalance(booking, key, fingerprint, now)
        val status = when {
            // The decline test card is declined, as the server's gateway declines it.
            request.instrument?.declines == true -> PaymentStatus.DECLINED
            simulation.shouldFail(Failure.PAYMENT_DECLINED) -> PaymentStatus.DECLINED
            simulation.shouldFail(Failure.PAYMENT_PENDING) -> PaymentStatus.PENDING
            else -> PaymentStatus.SUCCEEDED
        }
        val payment = Payment(
            id = ids.paymentId(),
            method = request.method,
            amountPaise = booking.pricePaise,
            status = status,
            createdAt = now,
            declineReason = if (status == PaymentStatus.DECLINED) "Your bank declined the payment (simulated)." else null,
        )
        var updated = booking.copy(payment = payment)
        if (status == PaymentStatus.SUCCEEDED) updated = BookingTransitions.apply(updated, BookingEvent.PAYMENT_SUCCEEDED)
        records.save(
            state.copy(
                bookings = state.bookings.replace(updated),
                idempotency = state.idempotency + (key to IdempotencyRecord(fingerprint, booking.id, payment.id)),
                pendingPayments = if (status == PaymentStatus.PENDING) {
                    state.pendingPayments + (payment.id to (now + pendingPaymentDelay).toEpochMilliseconds())
                } else {
                    state.pendingPayments
                },
            ),
        )
        if (status == PaymentStatus.DECLINED) throw ApiError.PaymentDeclined(payment.declineReason!!)
        return PaymentResult(records.out(updated), payment)
    }

    /** Pays from Money, bonus first; not enough is a declined payment that says how much there is. */
    private fun payFromBalance(booking: Booking, key: String, fingerprint: String, now: Instant): PaymentResult {
        val wallet = money.walletOf(booking.customerId)
        val split = wallet.split(booking.priceRupees)
        val paymentId = ids.paymentId()
        val reason = if (split == null) money.notEnough(wallet, booking.priceRupees) else null
        val payment = Payment(
            id = paymentId,
            method = PaymentMethod.BALANCE,
            amountPaise = booking.pricePaise,
            status = if (split == null) PaymentStatus.DECLINED else PaymentStatus.SUCCEEDED,
            createdAt = now,
            declineReason = reason,
        )
        val debits = split?.let { (bonus, cash) ->
            money.debits(bonus, cash, "Paid for ${booking.id}", now, bonusReference = "pay-bonus:$paymentId", cashReference = "pay:$paymentId")
        }.orEmpty()
        var updated = booking.copy(payment = payment)
        if (split != null) updated = BookingTransitions.apply(updated, BookingEvent.PAYMENT_SUCCEEDED)
        records.save(
            state.copy(
                bookings = state.bookings.replace(updated),
                idempotency = state.idempotency + (key to IdempotencyRecord(fingerprint, booking.id, paymentId)),
                ledger = state.ledger.append(booking.customerId, debits),
            ),
        )
        if (reason != null) throw ApiError.PaymentDeclined(reason)
        return PaymentResult(records.out(updated), payment)
    }
}
