package com.maidondemand.app

import com.maidondemand.app.feature.bookings.cancelNote
import com.maidondemand.core.api.CancelDenial
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CancelState
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.VisitStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** The line under a booking that says why it can't be cancelled: only while the visit is still ahead or under way. */
class CancelNoteTest {
    private val start = Instant.parse("2026-12-21T03:30:00Z")

    private fun booking(visit: VisitStatus?, reason: CancelDenial?, status: BookingStatus = BookingStatus.CONFIRMED) = Booking(
        id = "bk-1", customerId = "c-1", professionalId = "pro-1", professionalName = "Sunita Devi", area = "Koramangala",
        service = ServiceType.CLEANING, startAt = start, pricePaise = 10_395, customer = CustomerDetails("Kiran", "9000000000", "Flat 4B"),
        status = status, createdAt = start - 1.hours, holdExpiresAt = start - 50.minutes,
        visitStatus = visit, cancel = CancelState(allowed = reason == null, reason = reason),
    )

    @Test
    fun aVisitUnderWaySaysWhyItCantBeCancelled() {
        val b = booking(VisitStatus.IN_PROGRESS, CancelDenial.ALREADY_STARTED)
        assertEquals(CancelDenial.ALREADY_STARTED, cancelNote(b, start + 10.minutes))
    }

    @Test
    fun aFinishedVisitSaysNothingAboutCancelling() {
        // The professional marked it done early: the clock hasn't reached the end, the visit is still over.
        assertNull(cancelNote(booking(VisitStatus.COMPLETED, CancelDenial.ALREADY_STARTED), start + 20.minutes))
        // Nobody reported it, but its time has passed.
        assertNull(cancelNote(booking(null, CancelDenial.ALREADY_STARTED), start + 2.hours))
    }

    @Test
    fun aCancelledOrCancellableBookingSaysNothing() {
        assertNull(cancelNote(booking(null, CancelDenial.ALREADY_CANCELLED, BookingStatus.CANCELLED), start - 2.hours))
        assertNull(cancelNote(booking(null, null), start - 2.hours))
    }

    @Test
    fun anExpiredHoldStillSaysThereIsNothingToCancel() {
        val b = booking(null, CancelDenial.NOT_ACTIVE, BookingStatus.EXPIRED)
        assertEquals(CancelDenial.NOT_ACTIVE, cancelNote(b, start - 2.hours))
    }
}
