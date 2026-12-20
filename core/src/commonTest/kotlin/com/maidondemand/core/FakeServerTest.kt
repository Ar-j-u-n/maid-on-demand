package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.PayRequest
import com.maidondemand.testing.FakeServer
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.api.CancelDenial
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.storage.InMemoryKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

class FakeServerTest {
    private val tuesday = LocalDate.parse("2026-12-22")
    private fun request(customer: String = CUSTOMER, start: kotlin.time.Instant = TUESDAY_10AM, details: CustomerDetails = ASHA_DETAILS) =
        CreateBookingRequest(customer, "pro-asha", ServiceType.CLEANING, start, details)

    private suspend fun FakeServer.ashaOpenAt10(): Boolean =
        professional("pro-asha", ServiceType.CLEANING, tuesday).openSlots.any { it.start == TUESDAY_10AM }

    @Test
    fun `concurrent holds on one slot - exactly one wins`() = runTest {
        val server = TestBackend(TestClock()).server
        val outcomes = withContext(Dispatchers.Default) {
            (1..50).map { i ->
                async { runCatching { server.createBooking(request(customer = "cust-$i"), key = "key-$i") } }
            }.awaitAll()
        }
        assertEquals(1, outcomes.count { it.isSuccess })
        assertTrue(outcomes.filter { it.isFailure }.all { it.exceptionOrNull() is ApiError.SlotUnavailable })
        assertFalse(server.ashaOpenAt10())
    }

    @Test
    fun `same idempotency key returns the same booking and a different request with that key is rejected`() = runTest {
        val server = TestBackend(TestClock()).server
        val first = server.createBooking(request(), "k1")
        val again = server.createBooking(request(), "k1")
        assertEquals(first, again)
        assertEquals(1, server.bookings(CUSTOMER).size)
        assertFailsWith<ApiError.IdempotencyMismatch> { server.createBooking(request(start = ist("2026-12-22", 11)), "k1") }
    }

    @Test
    fun `the customer's own new key for a held slot gets slot unavailable`() = runTest {
        val server = TestBackend(TestClock()).server
        server.createBooking(request(), "k1")
        assertFailsWith<ApiError.SlotUnavailable> { server.createBooking(request(customer = "cust-other"), "k2") }
    }

    @Test
    fun `an unpaid hold expires after 10 minutes and frees the slot`() = runTest {
        val clock = TestClock()
        val server = TestBackend(clock).server
        val hold = server.createBooking(request(), "k1")
        assertFalse(server.ashaOpenAt10())
        clock.advance(10.minutes)
        assertTrue(server.ashaOpenAt10())
        assertEquals(BookingStatus.EXPIRED, server.booking(CUSTOMER, hold.id).status)
        assertFailsWith<ApiError.HoldExpired> { server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p1") }
    }

    @Test
    fun `payment is idempotent per key and a decline is replayed - not re-run`() = runTest {
        val backend = TestBackend(TestClock())
        val server = backend.server
        val hold = server.createBooking(request(), "k1")

        backend.simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        assertFailsWith<ApiError.PaymentDeclined> { server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.CARD), "p1") }
        // Same key again: still declined (replayed), even though the simulated decline was used up.
        assertFailsWith<ApiError.PaymentDeclined> { server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.CARD), "p1") }

        val paid = server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p2")
        val replay = server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p2")
        assertEquals(BookingStatus.CONFIRMED, paid.booking.status)
        assertEquals(paid.payment.id, replay.payment.id)
        assertEquals("pay-2", paid.payment.id) // decline was pay-1; no third payment was made
        assertFailsWith<ApiError.IdempotencyMismatch> { server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.CARD), "p2") }
        // Paying an already-paid booking with a new key doesn't charge again.
        assertEquals(paid.payment.id, server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p3").payment.id)
    }

    @Test
    fun `a bank-pending payment keeps the slot and settles later`() = runTest {
        val clock = TestClock()
        val backend = TestBackend(clock)
        val server = backend.server
        val hold = server.createBooking(request(), "k1")
        backend.simulation.setFailure(Failure.PAYMENT_PENDING, FailureMode.ONCE)
        val pending = server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p1")
        assertEquals(PaymentStatus.PENDING, pending.payment.status)
        assertEquals(BookingStatus.PENDING_PAYMENT, pending.booking.status)
        // A second attempt with a new key returns the in-flight payment instead of charging twice.
        assertEquals(pending.payment.id, server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p2").payment.id)
        clock.advance(8.seconds)
        val settled = server.booking(CUSTOMER, hold.id)
        assertEquals(BookingStatus.CONFIRMED, settled.status)
        assertEquals(PaymentStatus.SUCCEEDED, settled.payment?.status)
    }

    @Test
    fun `cancelling frees the slot at once and can't be repeated`() = runTest {
        val clock = TestClock()
        val server = TestBackend(clock).server
        val hold = server.createBooking(request(), "k1")
        server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p1")

        val cancelled = server.cancel(CUSTOMER, hold.id, "c1")
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertEquals(44_900L, cancelled.refundPaise)
        assertTrue(server.ashaOpenAt10())
        assertEquals(cancelled, server.cancel(CUSTOMER, hold.id, "c1")) // retry of the same cancel: same answer
        val again = assertFailsWith<ApiError.NotCancellable> { server.cancel(CUSTOMER, hold.id, "c2") }
        assertEquals(CancelDenial.ALREADY_CANCELLED, again.reason)
        // Someone else can book it straight away.
        server.createBooking(request(customer = "cust-other"), "k2")
    }

    @Test
    fun `a visit that has started can't be cancelled`() = runTest {
        val clock = TestClock()
        val server = TestBackend(clock).server
        val hold = server.createBooking(request(), "k1")
        server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p1")
        clock.advance(25.minutes + (TUESDAY_10AM - MONDAY_9AM))
        val denied = assertFailsWith<ApiError.NotCancellable> { server.cancel(CUSTOMER, hold.id, "c1") }
        assertEquals(CancelDenial.ALREADY_STARTED, denied.reason)
    }

    @Test
    fun `customers only see their own bookings`() = runTest {
        val server = TestBackend(TestClock()).server
        val hold = server.createBooking(request(), "k1")
        assertFailsWith<ApiError.NotFound> { server.booking("cust-other", hold.id) }
        assertFailsWith<ApiError.NotFound> { server.cancel("cust-other", hold.id, "c1") }
        assertTrue(server.bookings("cust-other").isEmpty())
    }

    @Test
    fun `simulated slot conflict takes the slot for real`() = runTest {
        val backend = TestBackend(TestClock())
        backend.simulation.setFailure(Failure.SLOT_CONFLICT, FailureMode.ONCE)
        assertFailsWith<ApiError.SlotUnavailable> { backend.server.createBooking(request(), "k1") }
        assertFalse(backend.server.ashaOpenAt10())
        backend.server.createBooking(request(start = ist("2026-12-22", 11)), "k2") // ONCE: next call is fine
    }

    @Test
    fun `invalid input is rejected by the server too`() = runTest {
        val server = TestBackend(TestClock()).server
        assertEquals("date", assertFailsWith<ApiError.Invalid> {
            server.search(SearchQuery("bengaluru", ServiceType.CLEANING, LocalDate.parse("2026-12-20"), area = "Indiranagar"))
        }.field)
        assertEquals("address", assertFailsWith<ApiError.Invalid> {
            server.createBooking(request(details = ASHA_DETAILS.copy(address = "   ")), "k1")
        }.field)
        assertEquals("mobile", assertFailsWith<ApiError.Invalid> {
            server.createBooking(request(details = ASHA_DETAILS.copy(mobile = "12345")), "k2")
        }.field)
        assertEquals("slot", assertFailsWith<ApiError.Invalid> { server.createBooking(request(start = ist("2026-12-21", 9)), "k3") }.field)
        assertEquals("slot", assertFailsWith<ApiError.Invalid> { server.createBooking(request(start = ist("2026-12-22", 10, 30)), "k4") }.field)
        assertEquals("mobile", assertFailsWith<ApiError.Invalid> { server.requestCode("98765") }.field)
        assertEquals("Idempotency-Key", assertFailsWith<ApiError.Invalid> { server.createBooking(request(), "") }.field)
    }

    @Test
    fun `bookings survive a restart`() = runTest {
        val store = InMemoryKeyValueStore()
        val clock = TestClock()
        val first = TestBackend(clock, store = store).server
        val hold = first.createBooking(request(), "k1")
        val restarted = FakeServer(clock, SimulationController(), SequentialIds(), store, otherCustomersLoad = 0)
        assertEquals(hold, restarted.booking(CUSTOMER, hold.id))
        assertEquals(hold, restarted.createBooking(request(), "k1")) // idempotency records survive too
    }
}
