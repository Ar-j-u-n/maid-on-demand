package com.maidondemand.core

import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.Payment
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.ServiceType
import com.maidondemand.testing.BookingEvent
import com.maidondemand.testing.BookingTransitions
import com.maidondemand.builtin.CancelDecision
import com.maidondemand.core.api.CancelDenial
import com.maidondemand.testing.CancellationPolicy
import com.maidondemand.core.input.Validation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class BookingRulesTest {
    private val start = ist("2026-12-21", 15)
    private fun booking(status: BookingStatus, paid: Boolean = status == BookingStatus.CONFIRMED) = Booking(
        id = "MOD-1", customerId = "c", professionalId = "pro-asha", professionalName = "Asha", area = "Indiranagar",
        service = ServiceType.CLEANING, startAt = start, pricePaise = 44_900, customer = ASHA_DETAILS, status = status,
        createdAt = MONDAY_9AM, holdExpiresAt = MONDAY_9AM + 10.minutes,
        payment = if (paid) Payment("p", PaymentMethod.UPI, 44_900, PaymentStatus.SUCCEEDED, MONDAY_9AM) else null,
    )

    @Test
    fun `booking state machine allows only the documented transitions`() {
        assertEquals(BookingStatus.CONFIRMED, BookingTransitions.next(BookingStatus.PENDING_PAYMENT, BookingEvent.PAYMENT_SUCCEEDED))
        assertEquals(BookingStatus.CANCELLED, BookingTransitions.next(BookingStatus.PENDING_PAYMENT, BookingEvent.CANCEL))
        assertEquals(BookingStatus.EXPIRED, BookingTransitions.next(BookingStatus.PENDING_PAYMENT, BookingEvent.HOLD_EXPIRED))
        assertEquals(BookingStatus.CANCELLED, BookingTransitions.next(BookingStatus.CONFIRMED, BookingEvent.CANCEL))
        assertNull(BookingTransitions.next(BookingStatus.CONFIRMED, BookingEvent.PAYMENT_SUCCEEDED))
        assertNull(BookingTransitions.next(BookingStatus.CONFIRMED, BookingEvent.HOLD_EXPIRED))
        BookingEvent.entries.forEach { event ->
            assertNull(BookingTransitions.next(BookingStatus.CANCELLED, event), "CANCELLED is final")
            assertNull(BookingTransitions.next(BookingStatus.EXPIRED, event), "EXPIRED is final")
        }
        assertFailsWith<IllegalStateException> { BookingTransitions.apply(booking(BookingStatus.CANCELLED), BookingEvent.CANCEL) }
    }

    @Test
    fun `a paid upcoming booking cancels with a full refund`() {
        assertEquals(CancelDecision.Allowed(449), CancellationPolicy.evaluate(booking(BookingStatus.CONFIRMED), MONDAY_9AM))
        // One minute before the start is still fine.
        assertEquals(CancelDecision.Allowed(449), CancellationPolicy.evaluate(booking(BookingStatus.CONFIRMED), start - 1.minutes))
    }

    @Test
    fun `an unpaid hold cancels with nothing to refund`() {
        assertEquals(CancelDecision.Allowed(0), CancellationPolicy.evaluate(booking(BookingStatus.PENDING_PAYMENT), MONDAY_9AM))
    }

    @Test
    fun `cancelled - expired and started bookings can't be cancelled`() {
        assertEquals(CancelDecision.Denied(CancelDenial.ALREADY_CANCELLED), CancellationPolicy.evaluate(booking(BookingStatus.CANCELLED), MONDAY_9AM))
        assertEquals(CancelDecision.Denied(CancelDenial.NOT_ACTIVE), CancellationPolicy.evaluate(booking(BookingStatus.EXPIRED), MONDAY_9AM))
        assertEquals(CancelDecision.Denied(CancelDenial.ALREADY_STARTED), CancellationPolicy.evaluate(booking(BookingStatus.CONFIRMED), start))
        assertEquals(CancelDecision.Denied(CancelDenial.ALREADY_STARTED), CancellationPolicy.evaluate(booking(BookingStatus.CONFIRMED), start + 30.minutes))
    }

    @Test
    fun `upcoming means live and not finished`() {
        assertTrue(booking(BookingStatus.CONFIRMED).isUpcoming(MONDAY_9AM))
        assertTrue(booking(BookingStatus.CONFIRMED).isUpcoming(start + 30.minutes)) // in progress
        assertFalse(booking(BookingStatus.CONFIRMED).isUpcoming(start + 60.minutes))
        assertFalse(booking(BookingStatus.CANCELLED).isUpcoming(MONDAY_9AM))
    }

    @Test
    fun `mobile numbers`() {
        assertEquals("9876543210", Validation.normalizeMobile("9876543210"))
        assertEquals("9876543210", Validation.normalizeMobile("98765 43210"))
        assertEquals("9876543210", Validation.normalizeMobile("+91 98765 43210"))
        assertEquals("9876543210", Validation.normalizeMobile("098765-43210"))
        assertNull(Validation.normalizeMobile("987654321")) // 9 digits
        assertNull(Validation.normalizeMobile("98765432101")) // 11 digits
        assertNull(Validation.normalizeMobile("5876543210")) // must start 6-9
        assertNull(Validation.normalizeMobile("98765abc10"))
        assertNotNull(Validation.mobileError(""))
    }

    @Test
    fun `names and addresses`() {
        assertNull(Validation.nameError("Priya"))
        assertNotNull(Validation.nameError("   "))
        assertNotNull(Validation.nameError("P"))
        assertNotNull(Validation.nameError("R2D2"))
        assertNull(Validation.addressError("Flat 4B, Rose Apartments, Indiranagar"))
        assertNotNull(Validation.addressError("   "))
        assertNotNull(Validation.addressError("Flat 4"))
    }
}
