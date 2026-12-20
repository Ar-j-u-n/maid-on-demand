package com.maidondemand.app

import androidx.lifecycle.SavedStateHandle
import com.maidondemand.app.feature.cart.CartViewModel
import com.maidondemand.app.feature.payment.PaymentViewModel
import com.maidondemand.app.feature.payment.UpiStage
import com.maidondemand.app.feature.payment.clockText
import com.maidondemand.app.feature.place.PlaceViewModel
import com.maidondemand.app.feature.pros.ReviewPayViewModel
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.location.PlaceFinder
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.payment.CardField
import com.maidondemand.core.payment.CardProblem
import com.maidondemand.core.payment.DemoPayments
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.payment.TestCardOutcome
import com.maidondemand.core.payment.UpiProblem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The simulated card and UPI pages, alone and paying for both checkouts (the cart, and review and pay). */
class PaymentPagesTest : ViewModelTest() {
    private val good = DemoPayments.TEST_CARDS.single { it.outcome == TestCardOutcome.SUCCEEDS }
    private val declining = DemoPayments.TEST_CARDS.single { it.outcome == TestCardOutcome.DECLINED }

    /** A page whose payments are only recorded. */
    private class Recorder(var accept: Boolean = true) {
        val sent = mutableListOf<PaymentInstrument>()
        fun pay(instrument: PaymentInstrument): Boolean { sent += instrument; return accept }
    }

    private fun TestScope.page(method: PaymentMethod, recorder: Recorder) =
        PaymentViewModel(method, TestClock(MONDAY_9AM, testScheduler), recorder::pay)

    // ---- The card page ----

    @Test
    fun `a real card number is refused - cleared at once - and never sent`() = runTest {
        val r = Recorder()
        val vm = page(PaymentMethod.CARD, r)
        vm.setNumber("5555 5555 5555 4444")
        vm.setExpiry("12/29")
        vm.setCvv("321")
        vm.setName("Priya Sharma")
        assertEquals("5555555555554444", vm.card.value.form.number)
        assertEquals("1229", vm.card.value.form.expiry)

        assertFalse(vm.payByCard())

        val s = vm.card.value
        assertTrue(s.refusedRealCard)
        assertEquals(CardProblem.NOT_A_TEST_CARD, s.problem(CardField.NUMBER))
        assertEquals("", s.form.number)
        assertEquals("", s.form.cvv)
        assertTrue(r.sent.isEmpty())
        assertFalse("5555555555554444" in vm.card.value.toString())

        // Typing again clears the warning.
        vm.setNumber("4")
        assertFalse(vm.card.value.refusedRealCard)
    }

    @Test
    fun `a test card pays with its token - the code is cleared afterwards`() = runTest {
        val r = Recorder()
        val vm = page(PaymentMethod.CARD, r)
        vm.useTestCard(good)
        val filled = vm.card.value.form
        assertEquals(good.number, filled.number)
        assertEquals("1229", filled.expiry) // December, three years ahead
        assertEquals(DemoPayments.SCANNED_NAME, filled.name)

        assertTrue(vm.payByCard())
        assertEquals(listOf(PaymentInstrument(PaymentMethod.CARD, "tok_visa_4242")), r.sent)
        assertEquals("", vm.card.value.form.cvv)
    }

    @Test
    fun `mistakes are shown per field and nothing is sent until they're fixed`() = runTest {
        val r = Recorder()
        val vm = page(PaymentMethod.CARD, r)
        vm.setNumber("4242 4242")
        vm.setExpiry("1325")
        assertFalse(vm.payByCard())
        val s = vm.card.value
        assertEquals(CardProblem.NUMBER_INCOMPLETE, s.problem(CardField.NUMBER))
        assertEquals(CardProblem.EXPIRY_INVALID, s.problem(CardField.EXPIRY))
        assertEquals(CardProblem.CVV_INVALID, s.problem(CardField.CVV))
        assertEquals(CardProblem.NAME_MISSING, s.problem(CardField.NAME))
        vm.setExpiry("1229")
        assertNull(vm.card.value.problem(CardField.EXPIRY))
        assertTrue(r.sent.isEmpty())
    }

    @Test
    fun `scanning reads the drawn demo card after a moment - cancelling leaves the form alone`() = runTest {
        val vm = page(PaymentMethod.CARD, Recorder())
        vm.startScan()
        assertTrue(vm.card.value.scanning)
        advanceTimeBy(1.seconds)
        vm.cancelScan()
        advanceUntilIdle()
        assertEquals("", vm.card.value.form.number)

        vm.startScan()
        advanceTimeBy(2300.milliseconds)
        val s = vm.card.value
        assertFalse(s.scanning)
        assertTrue(s.scanned)
        assertEquals(DemoPayments.SCANNED_CARD.number, s.form.number)
        assertEquals(DemoPayments.SCANNED_NAME, s.form.name)
        vm.scanShown()
        assertFalse(vm.card.value.scanned)
    }

    // ---- The UPI page ----

    @Test
    fun `a UPI id must look like one - and only the demo id is taken`() = runTest {
        val r = Recorder()
        val vm = page(PaymentMethod.UPI, r)
        vm.setUpiId("priya")
        assertFalse(vm.payWithUpiId())
        assertEquals(UpiProblem.MALFORMED, vm.upi.value.problem)
        vm.setUpiId("priya @ okbank")
        assertEquals("priya@okbank", vm.upi.value.id)
        assertNull(vm.upi.value.problem)
        assertFalse(vm.payWithUpiId())
        assertEquals(UpiProblem.NOT_THE_DEMO_ID, vm.upi.value.problem)
        assertEquals(UpiStage.CHOOSE, vm.upi.value.stage)
        advanceUntilIdle()
        assertTrue(r.sent.isEmpty())

        vm.useDemoUpiId()
        assertEquals(HttpMaidApi.DEMO_UPI_ID, vm.upi.value.id)
        assertTrue(vm.payWithUpiId())
        assertEquals(UpiStage.WAITING, vm.upi.value.stage)
    }

    @Test
    fun `the request counts down and is approved by itself - only then is it paid`() = runTest {
        val r = Recorder()
        val vm = page(PaymentMethod.UPI, r)
        assertTrue(vm.payWithUpiApp())
        assertFalse(vm.payWithUpiApp()) // a second tap while waiting
        runCurrent()
        assertEquals(300, vm.upi.value.secondsLeft)
        advanceTimeBy(3.seconds)
        runCurrent()
        assertEquals(297, vm.upi.value.secondsLeft)
        assertEquals("4:57", clockText(vm.upi.value.secondsLeft))
        assertTrue(vm.upi.value.fraction < 1f)
        assertTrue(r.sent.isEmpty())

        advanceTimeBy(3.seconds)
        runCurrent()
        assertEquals(UpiStage.APPROVED, vm.upi.value.stage)
        assertEquals(listOf(DemoPayments.UPI), r.sent)
        vm.paymentEnded() // say it was declined
        assertEquals(UpiStage.CHOOSE, vm.upi.value.stage)
    }

    @Test
    fun `cancelling the request sends nothing`() = runTest {
        val r = Recorder()
        val vm = page(PaymentMethod.UPI, r)
        vm.payWithUpiApp()
        advanceTimeBy(2.seconds)
        vm.cancelRequest()
        advanceUntilIdle()
        assertEquals(UpiStage.CHOOSE, vm.upi.value.stage)
        assertTrue(r.sent.isEmpty())
    }

    @Test
    fun `a request that runs out before approval says so`() = runTest {
        val r = Recorder()
        val vm = PaymentViewModel(PaymentMethod.UPI, TestClock(MONDAY_9AM, testScheduler), r::pay, approveAfter = 10.seconds, requestWindow = 4.seconds)
        vm.payWithUpiApp()
        advanceUntilIdle()
        assertEquals(UpiStage.CHOOSE, vm.upi.value.stage)
        assertTrue(vm.upi.value.expired)
        assertTrue(r.sent.isEmpty())
    }

    // ---- Paying for the cart ----

    private suspend fun TestScope.cartReady(app: TestApp): CartViewModel {
        app.graph.session.signInForTest(MOBILE)
        val places = PlaceViewModel(app.graph.places, app.graph.place, PlaceFinder.Unavailable, app.graph.storeApi) { LatLng(12.97, 77.59) }
        places.openMap()
        places.pinMoved(12.93, 80.13)
        advanceUntilIdle()
        places.confirmPin()
        places.editDraft("house") { it.copy(house = "Flat 3") }
        places.save()
        advanceUntilIdle()
        app.graph.storefront.refreshCatalogue("chennai")
        val cart = CartViewModel(
            app.graph.cart, app.graph.storefront, app.graph.storeApi, app.graph.place, app.graph.bookings, app.graph.ids, app.graph.connectivity,
        )
        cart.add(assertNotNull(app.graph.storefront.service("chennai", "utensils")))
        advanceUntilIdle()
        return cart
    }

    @Test
    fun `the cart is paid from the card page - declined first - then paid by the good card on the same booking`() = runTest {
        val app = testApp()
        val cart = cartReady(app)
        cart.selectMethod(PaymentMethod.CARD)
        assertTrue(cart.readyToPay())
        val card = PaymentViewModel(PaymentMethod.CARD, app.clock, cart::payWith)

        card.useTestCard(declining)
        assertTrue(card.payByCard())
        advanceUntilIdle()
        val failed = cart.state.value.checkout
        assertEquals(CheckoutFailure.PAYMENT_DECLINED, failed.failure)
        val bookingId = assertNotNull(failed.bookingId)

        card.useTestCard(good)
        assertTrue(card.payByCard())
        advanceUntilIdle()
        val done = cart.state.value.checkout
        assertEquals(CheckoutStep.CONFIRMED, done.step)
        assertEquals(bookingId, done.confirmedBookingId)
        val booking = app.graph.bookings.booking(bookingId)
        assertEquals(PaymentMethod.CARD, booking.payment?.method)
        assertEquals(1, app.graph.bookings.bookings().size)
    }

    @Test
    fun `the cart is paid by UPI once the request is approved`() = runTest {
        val app = testApp()
        val cart = cartReady(app)
        val upi = PaymentViewModel(PaymentMethod.UPI, app.clock, cart::payWith)
        upi.payWithUpiApp()
        advanceTimeBy(5.seconds)
        runCurrent()
        assertEquals(CheckoutStep.READY, cart.state.value.checkout.step) // nothing held or charged while waiting
        assertTrue(app.graph.bookings.bookings().isEmpty())
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, cart.state.value.checkout.step)
        val id = assertNotNull(cart.state.value.checkout.confirmedBookingId)
        assertEquals(PaymentMethod.UPI, app.graph.bookings.booking(id).payment?.method)
    }

    // ---- Paying for review and pay ----

    private suspend fun TestScope.review(app: TestApp): ReviewPayViewModel {
        app.graph.session.signInForTest(MOBILE)
        app.graph.place.set(
            Address(id = "home-1", house = "Flat 4B, Rose Apartments", street = "12th Main", area = "Indiranagar", cityId = "bengaluru", pincode = "560038"),
        )
        advanceUntilIdle()
        val vm = ReviewPayViewModel(
            "pro-asha", ServiceType.CLEANING, TUESDAY_10AM, app.graph.catalog, app.graph.bookings, app.graph.session, app.graph.place,
            app.graph.ids, app.graph.connectivity, app.graph.clock, SavedStateHandle(),
        )
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `review and pay opens the payment page only with good details`() = runTest {
        val app = testApp()
        val vm = review(app)
        vm.setName("")
        assertFalse(vm.readyToPay())
        advanceUntilIdle()
        assertTrue(vm.state.value.showErrors)
        vm.setName("Priya Sharma")
        assertTrue(vm.readyToPay())
        assertTrue(app.graph.bookings.bookings().isEmpty())
    }

    @Test
    fun `review and pay is paid by the test card - and by UPI - through its checkout`() = runTest {
        val app = testApp()
        val vm = review(app)
        vm.setName("Priya Sharma")
        val card = PaymentViewModel(PaymentMethod.CARD, app.clock, vm::payWith)
        card.useTestCard(declining)
        card.payByCard()
        advanceUntilIdle()
        assertEquals(CheckoutFailure.PAYMENT_DECLINED, vm.state.value.checkout.failure)

        val upi = PaymentViewModel(PaymentMethod.UPI, app.clock, vm::payWith)
        upi.setUpiId(HttpMaidApi.DEMO_UPI_ID)
        assertTrue(upi.payWithUpiId())
        advanceUntilIdle()
        val s = vm.state.value.checkout
        assertEquals(CheckoutStep.CONFIRMED, s.step)
        val booking = app.graph.bookings.booking(assertNotNull(s.confirmedBookingId))
        assertEquals(PaymentMethod.UPI, booking.payment?.method)
        assertEquals("pro-asha", booking.professionalId)
        assertEquals(1, app.graph.bookings.bookings().size)
    }
}
