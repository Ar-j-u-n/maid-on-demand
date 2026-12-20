package com.maidondemand.builtin

import com.maidondemand.core.api.CancelDenial

import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentStatus
import kotlin.time.Instant

/**
 * Server-side life cycle of a booking:
 *
 *   PENDING_PAYMENT --payment succeeded--> CONFIRMED --cancel--> CANCELLED
 *   PENDING_PAYMENT --cancel----------------------------------> CANCELLED
 *   PENDING_PAYMENT --hold expired (no payment pending)-------> EXPIRED
 *
 * CANCELLED and EXPIRED are final. Anything else is an illegal transition.
 */
enum class BookingEvent { PAYMENT_SUCCEEDED, CANCEL, HOLD_EXPIRED }

object BookingTransitions {
    fun next(current: BookingStatus, event: BookingEvent): BookingStatus? = when (current) {
        BookingStatus.PENDING_PAYMENT -> when (event) {
            BookingEvent.PAYMENT_SUCCEEDED -> BookingStatus.CONFIRMED
            BookingEvent.CANCEL -> BookingStatus.CANCELLED
            BookingEvent.HOLD_EXPIRED -> BookingStatus.EXPIRED
        }
        BookingStatus.CONFIRMED -> if (event == BookingEvent.CANCEL) BookingStatus.CANCELLED else null
        BookingStatus.CANCELLED, BookingStatus.EXPIRED -> null
    }

    fun apply(booking: Booking, event: BookingEvent): Booking {
        val next = next(booking.status, event)
            ?: throw IllegalStateException("Booking ${booking.id}: $event is not allowed from ${booking.status}")
        return booking.copy(status = next)
    }
}

sealed interface CancelDecision {
    data class Allowed(val refund: Int) : CancelDecision
    data class Denied(val reason: CancelDenial) : CancelDecision
}

/**
 * Who can cancel what: any live booking whose visit has not started yet. A paid booking gets a full
 * refund (simulated); an unpaid hold is simply released. Either way the slot is free at once.
 */
object CancellationPolicy {
    fun evaluate(booking: Booking, now: Instant): CancelDecision = when {
        booking.status == BookingStatus.CANCELLED -> CancelDecision.Denied(CancelDenial.ALREADY_CANCELLED)
        booking.status == BookingStatus.EXPIRED -> CancelDecision.Denied(CancelDenial.NOT_ACTIVE)
        booking.hasStarted(now) -> CancelDecision.Denied(CancelDenial.ALREADY_STARTED)
        booking.status == BookingStatus.CONFIRMED -> CancelDecision.Allowed(refund = booking.priceRupees)
        booking.payment?.status == PaymentStatus.PENDING -> CancelDecision.Allowed(refund = 0)
        else -> CancelDecision.Allowed(refund = 0)
    }
}
