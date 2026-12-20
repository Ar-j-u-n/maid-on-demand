package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.time.AppClock
import kotlin.time.Instant

/**
 * Cancelling and refunding, by the server's rules: whether a booking can be cancelled is [CancellationPolicy]'s call,
 * and how much comes back the refund tiers' ([BusinessRules.refund]) by the notice given. A refund goes back to the
 * card or UPI that paid (simulated) or, when asked or when Money paid, into Money at once. A visit is refunded once.
 *
 * Not locked itself: [BuiltInServer] calls it with its lock held.
 */
internal class RefundDesk(
    private val records: ServerRecords,
    private val money: MoneyDesk,
    private val clock: AppClock,
    private val business: BusinessRules,
) {
    private val state get() = records.state

    fun cancel(customerId: String, bookingId: String, key: String, refundTo: RefundTo): Booking {
        val fingerprint = "cancel|$customerId|$bookingId|$refundTo"
        records.idempotent(key, fingerprint)?.let { return records.out(records.bookingById(it.bookingId)) }
        val booking = records.ownBooking(customerId, bookingId)
        val refund = refundPaiseFor(booking) // throws first if it can't be cancelled
        val payment = booking.payment?.takeIf { it.status == PaymentStatus.SUCCEEDED }
        val destination = when {
            refund == 0L || payment == null -> null
            payment.method == PaymentMethod.BALANCE || refundTo == RefundTo.BALANCE -> RefundTo.BALANCE
            else -> RefundTo.ORIGINAL
        }
        val credits = if (destination == RefundTo.BALANCE) money.refundCredits(booking, payment!!, refund) else emptyList()
        val cancelled = BookingTransitions.apply(booking, BookingEvent.CANCEL)
            .copy(refundPaise = refund, refundedTo = destination)
        records.save(
            state.copy(
                bookings = state.bookings.replace(cancelled),
                idempotency = state.idempotency + (key to IdempotencyRecord(fingerprint, booking.id)),
                ledger = state.ledger.append(customerId, credits),
                refundedAt = if (refund > 0 && destination != null) state.refundedAt + (booking.id to clock.now().toEpochMilliseconds()) else state.refundedAt,
            ),
        )
        return records.out(cancelled)
    }

    /** What cancelling now would refund, in whole rupees (rounded down). */
    fun refundPreview(customerId: String, bookingId: String): Int = refundFor(records.ownBooking(customerId, bookingId))

    /** What cancelling now would refund, in paise: all of it to the paisa when it is all, else [refundPreview]'s. */
    fun refundPreviewPaise(customerId: String, bookingId: String): Long = refundPaiseFor(records.ownBooking(customerId, bookingId))

    /**
     * Pays a whole visit back, tip included: into Money when [refundTo] is BALANCE or Money paid for it, else to the
     * card or UPI that paid (simulated). Null when it was never paid or is refunded already.
     */
    fun refundVisit(customerId: String, bookingId: String, refundTo: RefundTo): Booking? {
        val booking = records.ownBooking(customerId, bookingId)
        val payment = booking.payment?.takeIf { it.status == PaymentStatus.SUCCEEDED }
        if (payment == null || booking.refundPaise != null) return null
        val destination = if (payment.method == PaymentMethod.BALANCE || refundTo == RefundTo.BALANCE) RefundTo.BALANCE else RefundTo.ORIGINAL
        val credits = if (destination == RefundTo.BALANCE) money.refundCredits(booking, payment, booking.pricePaise) else emptyList()
        val refunded = booking.copy(refundPaise = booking.pricePaise, refundedTo = destination)
        records.save(
            state.copy(
                bookings = state.bookings.replace(refunded),
                ledger = state.ledger.append(customerId, credits),
                refundedAt = state.refundedAt + (booking.id to clock.now().toEpochMilliseconds()),
            ),
        )
        return records.out(refunded)
    }

    /** When the booking's money went back, if it did. */
    fun refundedAt(bookingId: String): Instant? = state.refundedAt[bookingId]?.let(Instant::fromEpochMilliseconds)

    /** A full refund is every paisa paid (a cart's GST leaves paise); a partial one is whole rupees, rounded down. */
    private fun refundPaiseFor(booking: Booking): Long {
        val rupees = refundFor(booking)
        val full = rupees > 0 && business.refundPercent(booking.startAt - clock.now()) == 100
        return if (full) booking.pricePaise else rupees * 100L
    }

    /** What cancelling now refunds; throws when it can't be cancelled. Paid bookings follow the refund tiers. */
    private fun refundFor(booking: Booking): Int {
        val now = clock.now()
        return when (val decision = CancellationPolicy.evaluate(booking, now)) {
            is CancelDecision.Denied -> throw ApiError.NotCancellable(decision.reason)
            is CancelDecision.Allowed ->
                if (decision.refund == 0) 0 else business.refund(decision.refund, booking.tipRupees, booking.startAt - now)
        }
    }
}
