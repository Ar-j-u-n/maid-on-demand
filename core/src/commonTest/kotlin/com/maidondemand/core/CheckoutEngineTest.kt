package com.maidondemand.core

import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.checkout.CheckoutEngine
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.checkout.CheckoutSnapshot
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.payment.DemoPayments
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.payment.TestCardOutcome
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

class CheckoutEngineTest {
    private val hold = holdRequest(TUESDAY_10AM)

    private suspend fun TestScope.setup(pendingPaymentDelay: Duration = 8.seconds): TestBackend =
        TestBackend(TestClock(scheduler = testScheduler), pendingPaymentDelay = pendingPaymentDelay).also { it.loggedIn() }

    /** Runs the engine on the test scheduler in the foreground, so advanceUntilIdle() drives it. */
    private lateinit var engineScope: CoroutineScope

    private fun runCheckout(body: suspend TestScope.() -> Unit) = runTest {
        val job = SupervisorJob()
        engineScope = CoroutineScope(coroutineContext.minusKey(Job) + job)
        try { body() } finally { job.cancel() }
    }

    private fun engine(b: TestBackend, restored: CheckoutSnapshot? = null, existingBookingId: String? = null) =
        CheckoutEngine(b.bookings, b.ids, b.connectivity, engineScope, restored, existingBookingId)

    private suspend fun TestBackend.serverBookings() = api.bookings(CUSTOMER)

    @Test
    fun `happy path holds the slot - pays and confirms`() = runCheckout {
        val b = setup()
        val engine = engine(b)
        val seen = mutableListOf<CheckoutStep>()
        engineScope.launchCollect(engine) { seen += it.step }
        assertTrue(engine.pay(hold))
        advanceUntilIdle()
        val s = engine.snapshot
        assertEquals(CheckoutStep.CONFIRMED, s.step)
        val booking = b.serverBookings().single()
        assertEquals(s.confirmedBookingId, booking.id)
        assertEquals(BookingStatus.CONFIRMED, booking.status)
        assertEquals(PaymentStatus.SUCCEEDED, booking.payment?.status)
        assertTrue(CheckoutStep.HOLDING_SLOT in seen)
        assertFalse(engine.canPay)
    }

    @Test
    fun `double tap on Pay starts one attempt`() = runCheckout {
        val b = setup()
        val engine = engine(b)
        assertTrue(engine.pay(hold))
        assertFalse(engine.pay(hold)) // same frame
        runCurrent()
        assertFalse(engine.pay(hold))
        advanceUntilIdle()
        assertEquals(1, b.serverBookings().size)
        assertEquals("pay-1", b.serverBookings().single().payment?.id)
    }

    @Test
    fun `slot taken mid-checkout asks for a new slot and charges nothing`() = runCheckout {
        val b = setup()
        b.simulation.setFailure(Failure.SLOT_CONFLICT, FailureMode.ONCE)
        val engine = engine(b)
        engine.pay(hold)
        advanceUntilIdle()
        assertEquals(CheckoutFailure.SLOT_TAKEN, engine.snapshot.failure)
        assertTrue(engine.snapshot.failure!!.needsNewSlot)
        assertFalse(engine.canPay)
        assertFalse(engine.pay(hold))
        assertTrue(b.serverBookings().isEmpty())
    }

    @Test
    fun `declined payment keeps the hold and retries with a new key`() = runCheckout {
        val b = setup()
        b.simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        val engine = engine(b)
        engine.pay(hold)
        advanceUntilIdle()
        val failed = engine.snapshot
        assertEquals(CheckoutFailure.PAYMENT_DECLINED, failed.failure)
        assertTrue(engine.canPay)
        engine.selectMethod(PaymentMethod.CARD)
        assertTrue(engine.pay(hold))
        advanceUntilIdle()
        val done = engine.snapshot
        assertEquals(CheckoutStep.CONFIRMED, done.step)
        assertEquals(failed.bookingId, done.bookingId) // same hold, not a second booking
        assertEquals(failed.bookingKey, done.bookingKey)
        assertNotEquals(failed.paymentKey, done.paymentKey)
        val booking = b.serverBookings().single()
        assertEquals(PaymentMethod.CARD, booking.payment?.method)
    }

    @Test
    fun `a lost payment response is retried with the same key and charged once`() = runCheckout {
        val b = setup()
        val held = b.bookings.createBooking(hold, "hold-key")
        b.simulation.setFailure(Failure.TIMEOUT, FailureMode.ONCE)
        val engine = engine(b, existingBookingId = held.id)
        engine.pay(hold)
        advanceTimeBy(7.seconds + 1.seconds)
        assertEquals(2, engine.snapshot.attempt) // the UI shows "Retrying (2 of 3)"
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
        assertEquals("pay-1", b.serverBookings().single().payment?.id)
    }

    @Test
    fun `a 500 on payment is retried and succeeds`() = runCheckout {
        val b = setup()
        val held = b.bookings.createBooking(hold, "hold-key")
        b.simulation.setFailure(Failure.SERVER_ERROR, FailureMode.ONCE)
        val engine = engine(b, existingBookingId = held.id)
        engine.pay(hold)
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
    }

    @Test
    fun `persistent 500s while holding say not charged and allow a safe retry`() = runCheckout {
        val b = setup()
        b.simulation.setFailure(Failure.SERVER_ERROR, FailureMode.ALWAYS)
        val engine = engine(b)
        engine.pay(hold)
        advanceUntilIdle()
        assertEquals(CheckoutFailure.NOT_CHARGED, engine.snapshot.failure)
        assertEquals(3, engine.snapshot.attempt)
        b.simulation.setFailure(Failure.SERVER_ERROR, FailureMode.OFF)
        assertTrue(engine.pay(hold))
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
        assertEquals(1, b.serverBookings().size)
    }

    @Test
    fun `offline while holding fails clearly - then works once back online`() = runCheckout {
        val b = setup()
        b.simulation.setOffline(true)
        val engine = engine(b)
        engine.pay(hold)
        advanceUntilIdle()
        assertEquals(CheckoutFailure.OFFLINE, engine.snapshot.failure)
        b.simulation.setOffline(false)
        engine.pay(hold)
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
    }

    @Test
    fun `bank-pending payment is confirmed by polling`() = runCheckout {
        val b = setup()
        b.simulation.setFailure(Failure.PAYMENT_PENDING, FailureMode.ONCE)
        val engine = engine(b)
        engine.pay(hold)
        advanceTimeBy(2.seconds)
        assertEquals(CheckoutStep.CONFIRMING, engine.snapshot.step)
        assertFalse(engine.pay(hold)) // never pay again while the outcome is open
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
        assertEquals(1, b.serverBookings().size)
    }

    @Test
    fun `an outcome still unknown after polling blocks Pay until status is checked`() = runCheckout {
        val b = setup(pendingPaymentDelay = 2.minutes)
        b.simulation.setFailure(Failure.PAYMENT_PENDING, FailureMode.ONCE)
        val engine = engine(b)
        engine.pay(hold)
        advanceTimeBy(40.seconds)
        assertEquals(CheckoutFailure.PAYMENT_UNKNOWN, engine.snapshot.failure)
        assertFalse(engine.canPay)
        assertFalse(engine.pay(hold))
        advanceTimeBy(2.minutes)
        assertTrue(engine.checkStatus())
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
    }

    @Test
    fun `restored mid-payment - it checks status instead of paying again`() = runCheckout {
        val b = setup()
        val held = b.bookings.createBooking(hold, "hold-key")
        b.bookings.pay(held.id, PaymentMethod.UPI, "pay-key") // landed before the process died
        val restored = CheckoutSnapshot("hold-key", "pay-key", held.id, CheckoutStep.PAYING, holdRequested = true)
        val engine = engine(b, restored = restored)
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
        assertEquals("pay-1", b.serverBookings().single().payment?.id)
    }

    @Test
    fun `restored mid-payment where the payment never arrived offers a safe retry`() = runCheckout {
        val b = setup()
        val held = b.bookings.createBooking(hold, "hold-key")
        val restored = CheckoutSnapshot("hold-key", "pay-key", held.id, CheckoutStep.PAYING, holdRequested = true)
        val engine = engine(b, restored = restored)
        advanceUntilIdle()
        assertEquals(CheckoutFailure.NOT_CHARGED, engine.snapshot.failure)
        assertTrue(engine.pay(hold))
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
    }

    @Test
    fun `restored while holding waits for the customer`() = runCheckout {
        val b = setup()
        val restored = CheckoutSnapshot("hold-key", "pay-key", step = CheckoutStep.HOLDING_SLOT, holdRequested = true)
        val engine = engine(b, restored = restored)
        advanceUntilIdle()
        assertEquals(CheckoutStep.READY, engine.snapshot.step)
        assertTrue(engine.snapshot.holdRequested) // details stay locked: the hold may exist
        assertTrue(b.serverBookings().isEmpty())
    }

    @Test
    fun `an expired hold sends the customer back to pick a slot`() = runCheckout {
        val b = setup()
        val held = b.bookings.createBooking(hold, "hold-key")
        b.clock.advance(11.minutes)
        val engine = engine(b, existingBookingId = held.id)
        engine.pay(hold)
        advanceUntilIdle()
        assertEquals(CheckoutFailure.HOLD_EXPIRED, engine.snapshot.failure)
        assertTrue(engine.snapshot.failure!!.needsNewSlot)
    }

    @Test
    fun `method change rotates the payment key only when nothing is in flight`() = runCheckout {
        val b = setup()
        val engine = engine(b)
        val before = engine.snapshot.paymentKey
        engine.selectMethod(PaymentMethod.CARD)
        assertNotEquals(before, engine.snapshot.paymentKey)
        engine.pay(hold)
        val during = engine.snapshot
        engine.selectMethod(PaymentMethod.UPI)
        assertEquals(during, engine.snapshot)
    }

    @Test
    fun `the decline test card is declined - then the good test card pays on the same hold with a new key`() = runCheckout {
        val b = setup()
        val engine = engine(b)
        val declining = DemoPayments.TEST_CARDS.single { it.outcome == TestCardOutcome.DECLINED }
        val good = DemoPayments.TEST_CARDS.single { it.outcome == TestCardOutcome.SUCCEEDS }
        assertTrue(engine.use(PaymentInstrument(PaymentMethod.CARD, declining.token)))
        assertEquals(PaymentMethod.CARD, engine.snapshot.method)
        engine.pay(hold)
        advanceUntilIdle()
        val failed = engine.snapshot
        assertEquals(CheckoutFailure.PAYMENT_DECLINED, failed.failure)

        assertTrue(engine.use(PaymentInstrument(PaymentMethod.CARD, good.token)))
        assertNotEquals(failed.paymentKey, engine.snapshot.paymentKey)
        engine.pay(hold)
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
        val booking = b.serverBookings().single() // one hold for both attempts
        assertEquals(PaymentStatus.SUCCEEDED, booking.payment?.status)
    }

    @Test
    fun `choosing the same instrument keeps the key - another method forgets it - nothing changes mid-payment`() = runCheckout {
        val b = setup()
        val engine = engine(b)
        val upi = DemoPayments.UPI
        assertTrue(engine.use(upi))
        val key = engine.snapshot.paymentKey
        assertTrue(engine.use(upi))
        assertEquals(key, engine.snapshot.paymentKey)
        engine.selectMethod(PaymentMethod.CARD)
        assertNull(engine.snapshot.instrument)
        engine.use(upi)
        engine.pay(hold)
        val during = engine.snapshot
        assertFalse(engine.use(PaymentInstrument(PaymentMethod.CARD, "tok_visa_4242")))
        assertEquals(during, engine.snapshot)
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, engine.snapshot.step)
    }

    @Test
    fun `snapshot survives serialization`() {
        val snapshot = CheckoutSnapshot("a", "b", "MOD-1", CheckoutStep.FAILED, CheckoutFailure.PAYMENT_DECLINED, "no", PaymentMethod.CARD, 2, true)
        val json = Json.encodeToString(CheckoutSnapshot.serializer(), snapshot)
        assertEquals(snapshot, Json.decodeFromString(CheckoutSnapshot.serializer(), json))
        assertNull(CheckoutSnapshot("a", "b").bookingId)
        val withCard = snapshot.copy(instrument = PaymentInstrument(PaymentMethod.CARD, "tok_visa_4242"))
        assertEquals(withCard, Json.decodeFromString(CheckoutSnapshot.serializer(), Json.encodeToString(CheckoutSnapshot.serializer(), withCard)))
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchCollect(engine: CheckoutEngine, onEach: (CheckoutSnapshot) -> Unit) =
    launch(kotlinx.coroutines.Dispatchers.Unconfined) { engine.state.collect { onEach(it) } }
