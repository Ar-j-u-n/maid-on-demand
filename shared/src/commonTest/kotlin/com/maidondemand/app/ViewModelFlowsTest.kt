package com.maidondemand.app

import com.maidondemand.core.live.LiveChange
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.lifecycle.SavedStateHandle
import com.maidondemand.app.feature.bookings.BookingDetailViewModel
import com.maidondemand.app.feature.bookings.BookingsViewModel
import com.maidondemand.app.feature.cart.CartViewModel
import com.maidondemand.app.feature.home.HomeViewModel
import com.maidondemand.app.feature.login.LoginViewModel
import com.maidondemand.app.feature.place.PlaceViewModel
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.location.Located
import com.maidondemand.core.location.PlaceFinder
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.FoundPlace
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.ui.Load
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class LoginViewModelTest : ViewModelTest() {
    @Test
    fun `login rejects a bad number locally then signs in with the code`() = runTest {
        val app = testApp()
        val vm = LoginViewModel(app.graph.session, app.clock, SavedStateHandle())
        vm.onMobileChange("12345")
        vm.sendCode()
        assertNotNull(vm.state.value.mobileError)
        assertFalse(vm.state.value.busy)

        // A pasted number keeps only its own 10 digits (the +91 is the country code), and the tenth digit sends the code.
        vm.onMobileChange("+91 98765-43210x")
        assertEquals("9876543210", vm.state.value.mobile)
        runCurrent()
        assertTrue(vm.state.value.onCodeStep)

        vm.onCodeChange("111111")
        vm.verifyCode()
        runCurrent()
        assertNotNull(vm.state.value.codeError)
        assertNull(app.graph.session.session.value)

        vm.onCodeChange(DEMO_SIGN_IN_CODE)
        vm.verifyCode()
        advanceUntilIdle()
        assertTrue(vm.state.value.signedIn)
        assertEquals("cust-$MOBILE", app.graph.session.session.value?.customerId)
    }

    @Test
    fun `typed mobile survives process death`() = runTest {
        val app = testApp()
        val saved = SavedStateHandle()
        LoginViewModel(app.graph.session, app.clock, saved).onMobileChange("98765")
        assertEquals("98765", LoginViewModel(app.graph.session, app.clock, saved.afterProcessDeath()).state.value.mobile)
    }

}

class StoreFlowsTest : ViewModelTest() {
    private fun cart(app: TestApp) = CartViewModel(
        app.graph.cart, app.graph.storefront, app.graph.storeApi, app.graph.place, app.graph.bookings, app.graph.ids, app.graph.connectivity,
    )

    private fun places(app: TestApp, finder: PlaceFinder = PlaceFinder.Unavailable) =
        PlaceViewModel(app.graph.places, app.graph.place, finder, app.graph.storeApi) { LatLng(12.97, 77.59) }

    /** Signs in and saves an address through the map, as a customer would. */
    private suspend fun kotlinx.coroutines.test.TestScope.signedInWithAddress(app: TestApp): PlaceViewModel {
        app.graph.session.signInForTest(MOBILE)
        val vm = places(app)
        vm.openMap()
        vm.pinMoved(12.93, 80.13)
        advanceUntilIdle()
        vm.confirmPin()
        vm.editDraft("house") { it.copy(house = "Flat 3") }
        vm.save()
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `the server's words and catalogue are kept on the phone for the next launch`() = runTest {
        val app = testApp()
        assertNull(app.graph.storefront.bootstrap.value)
        app.graph.storefront.refreshBootstrap()
        app.graph.storefront.refreshCatalogue("bengaluru")
        assertEquals("Test", app.graph.storefront.copy["app.name"])
        assertEquals("missing.key", app.graph.storefront.copy["missing.key"])
        assertEquals("http://test/media/x.jpg", app.graph.storefront.image("/media/x.jpg"))
        assertNotNull(app.graph.storefront.service("bengaluru", "utensils"))
    }

    @Test
    fun `home shows the server's page for the chosen address`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        val home = HomeViewModel(app.graph.storefront, app.graph.storeApi, app.graph.place, app.graph.connectivity)
        advanceUntilIdle()
        val state = home.state.value
        assertEquals("chennai", state.place?.cityId)
        assertEquals("Home", state.home.valueOrNull?.header?.title)
        assertEquals(2, state.catalogue?.services?.size)
    }

    @Test
    fun `pulling home down shows the spinner until the page is back - the page stays up meanwhile`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        val home = HomeViewModel(app.graph.storefront, app.graph.storeApi, app.graph.place, app.graph.connectivity)
        advanceUntilIdle()

        home.refresh() // coming back to home
        assertEquals(false, home.state.value.refreshing)
        advanceUntilIdle()

        home.pull()
        assertEquals(true, home.state.value.refreshing)
        assertEquals("Home", home.state.value.home.valueOrNull?.header?.title)
        advanceUntilIdle()
        assertEquals(false, home.state.value.refreshing)
        assertEquals("Home", home.state.value.home.valueOrNull?.header?.title)
    }

    @Test
    fun `an address deleted elsewhere stops being the place - so home doesn't ask for it`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        val gone = assertNotNull(app.graph.place.current.value)
        app.graph.place.set(gone.copy(id = "deleted-on-another-phone"))

        places(app) // loads the saved list, as the app does on start
        advanceUntilIdle()

        assertEquals(gone.id, app.graph.place.current.value?.id) // back to one that exists
    }

    @Test
    fun `the map asks the server what's under the pin - and saving makes it the place`() = runTest {
        val app = testApp()
        val vm = signedInWithAddress(app)
        val current = assertNotNull(app.graph.place.current.value)
        assertEquals("chennai", current.cityId)
        assertEquals("Flat 3", current.house)
        assertEquals(12.93, current.lat)
        assertTrue(vm.state.value.savedFromMap)
        assertNull(vm.state.value.map)
    }

    @Test
    fun `the phone's location opens the map there - a refusal says why`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        var opened = 0
        val found = places(app, PlaceFinder { Located.Found(FoundPlace("Adyar", "", "Chennai", "600020", 13.0, 80.25)) })
        found.locate { opened++ }
        advanceUntilIdle()
        assertEquals(1, opened)
        assertEquals(LatLng(13.0, 80.25), found.state.value.map?.target)

        val refused = places(app, PlaceFinder { Located.Denied })
        refused.locate { opened++ }
        advanceUntilIdle()
        assertEquals(1, opened)
        assertEquals("denied", refused.state.value.locateProblem)
    }

    @Test
    fun `locate me at the same spot still moves the map back - and keeps the address shown`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val vm = places(app, PlaceFinder { Located.Found(FoundPlace("Adyar", "", "Chennai", "600020", 13.0, 80.25)) })
        vm.locate {}
        advanceUntilIdle()
        vm.pinMoved(13.0, 80.25)
        advanceUntilIdle()
        val first = assertNotNull(vm.state.value.map)
        assertNotNull(first.place)

        // The customer drags away, then asks for their location again: the phone gives the same point.
        vm.locate {}
        advanceUntilIdle()
        val again = assertNotNull(vm.state.value.map)
        assertEquals(first.target, again.target)
        assertTrue(again.move > first.move, "the map must be told to move even to the same point")
        assertEquals(first.place, again.place, "what the pin is on stays shown until the map settles")
    }

    @Test
    fun `adding and lengthening tasks moves through the server's lengths - and the server prices each change`() = runTest {
        val app = testApp()
        app.graph.storefront.refreshCatalogue("bengaluru")
        val vm = cart(app)
        val sweeping = assertNotNull(app.graph.storefront.service("bengaluru", "sweeping-mopping"))
        vm.add(sweeping)
        advanceUntilIdle()
        assertEquals(listOf(CartItem("sweeping-mopping", 30)), vm.state.value.items)
        assertEquals("₹54.62", vm.state.value.quote?.total?.value)

        vm.longer(sweeping)
        advanceUntilIdle()
        assertEquals(60, vm.minutes("sweeping-mopping"))
        assertFalse(vm.canLengthen(sweeping)) // 60 is the longest
        vm.longer(sweeping)
        assertEquals(60, vm.minutes("sweeping-mopping"))

        vm.shorter(sweeping)
        vm.shorter(sweeping) // below the shortest: out of the cart
        advanceUntilIdle()
        assertTrue(vm.state.value.isEmpty)
        assertNull(vm.state.value.quote)
        assertEquals(listOf(30, 60), app.store.quotes.map { it.items.single().minutes })
    }

    @Test
    fun `booking the cart lets the server pick the professional - pays once - and empties the cart`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        app.graph.storefront.refreshCatalogue("chennai")
        val vm = cart(app)
        vm.add(assertNotNull(app.graph.storefront.service("chennai", "utensils")))
        vm.loadSlots()
        advanceUntilIdle()
        val slot = assertNotNull(vm.state.value.slots?.valueOrNull).days.single().periods.single().slots.single()
        vm.chooseSlot(slot, "Tomorrow")
        advanceUntilIdle()
        assertTrue(vm.state.value.canPay)

        vm.pay()
        vm.pay() // a double tap is ignored
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        val (request, _) = app.store.booked.single()
        assertEquals(CartMode.SCHEDULED, request.mode)
        assertEquals(slot.start, request.start)
        assertEquals(app.graph.place.current.value?.id, request.addressId)
        val id = assertNotNull(vm.state.value.checkout.confirmedBookingId)
        assertEquals(BookingStatus.CONFIRMED, app.graph.bookings.booking(id).status)

        vm.finished()
        advanceUntilIdle()
        assertTrue(vm.state.value.isEmpty)
        assertEquals(CheckoutStep.READY, vm.state.value.checkout.step)
    }

    @Test
    fun `a coupon is booked with only once the bill has taken it`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        app.graph.storefront.refreshCatalogue("chennai")
        val vm = cart(app)
        vm.add(assertNotNull(app.graph.storefront.service("chennai", "utensils")))
        vm.applyCoupon("nope 1")
        advanceUntilIdle()
        assertEquals("NOPE1", app.store.quotes.last().coupon)
        assertEquals("NOPE1 isn't a coupon we know. Check the code.", vm.state.value.quote?.promo?.couponProblem)

        vm.applyCoupon("welcome50")
        advanceUntilIdle()
        assertEquals("WELCOME50", vm.state.value.quote?.promo?.coupon)
        vm.pay()
        advanceUntilIdle()
        assertEquals("WELCOME50", app.store.booked.single().first.coupon)
    }

    @Test
    fun `weekly visits need a time - and every one is booked at once`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        app.graph.storefront.refreshCatalogue("chennai")
        val vm = cart(app)
        vm.add(assertNotNull(app.graph.storefront.service("chennai", "utensils")))
        vm.chooseRepeat(4)
        advanceUntilIdle()
        assertTrue(vm.state.value.needsTimeToRepeat)
        assertFalse(vm.state.value.canPay)

        vm.loadSlots()
        advanceUntilIdle()
        val slot = assertNotNull(vm.state.value.slots?.valueOrNull).days.single().periods.single().slots.single()
        vm.chooseSlot(slot, "Tomorrow")
        advanceUntilIdle()
        assertEquals(4, vm.state.value.quote?.repeat?.visits)
        assertTrue(vm.state.value.canPay)
        vm.pay()
        advanceUntilIdle()
        assertEquals(4, app.store.booked.single().first.repeat)

        vm.finished()
        advanceUntilIdle()
        assertEquals(1, vm.state.value.promo.repeat)
    }

    @Test
    fun `when only a boost would find someone the bill shows it and paying again agrees to it`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        app.graph.storefront.refreshCatalogue("chennai")
        val vm = cart(app)
        vm.add(assertNotNull(app.graph.storefront.service("chennai", "utensils")))
        vm.loadSlots()
        advanceUntilIdle()
        vm.chooseSlot(assertNotNull(vm.state.value.slots?.valueOrNull).days.single().periods.single().slots.single(), "Tomorrow")
        advanceUntilIdle()
        assertNull(vm.state.value.quote?.boostPaise)

        // Everyone in their usual hours was taken meanwhile: nothing is booked or charged, and the bill changes.
        app.store.onlyWithBoost = true
        vm.pay()
        advanceUntilIdle()
        assertEquals(CheckoutFailure.BOOST_NEEDED, vm.state.value.checkout.failure)
        assertTrue(app.store.booked.isEmpty())
        assertEquals(10_000L, vm.state.value.quote?.boostPaise)
        assertTrue(vm.state.value.quote!!.lines.any { it.label == "Boost" })
        assertTrue(vm.state.value.canPay)

        vm.pay()
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        assertTrue(app.store.booked.single().first.boost)
    }

    @Test
    fun `the cart can't be paid for without a saved address`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        app.graph.storefront.refreshCatalogue("bengaluru")
        val vm = cart(app)
        vm.add(assertNotNull(app.graph.storefront.service("bengaluru", "utensils")))
        advanceUntilIdle()
        assertFalse(vm.state.value.canPay)
        vm.pay()
        advanceUntilIdle()
        assertTrue(app.store.booked.isEmpty())
    }

    @Test
    fun `a payment lost on the way is checked - never paid twice`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        app.graph.storefront.refreshCatalogue("chennai")
        val vm = cart(app)
        vm.add(assertNotNull(app.graph.storefront.service("chennai", "utensils")))
        advanceUntilIdle()
        app.graph.simulation.setFailure(Failure.TIMEOUT, FailureMode.ONCE)
        vm.pay()
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        val id = assertNotNull(vm.state.value.checkout.confirmedBookingId)
        assertEquals(PaymentMethod.UPI, app.graph.bookings.booking(id).payment?.method)
        assertEquals(1, app.graph.bookings.bookings().size)
    }
}

class BookingsViewModelTest : ViewModelTest() {
    @Test
    fun `bookings split into upcoming and past`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val today = app.graph.book(ist("2026-12-21", 11))
        val tomorrow = app.graph.book(TUESDAY_10AM)
        val cancelled = app.graph.book(ist("2026-12-23", 9))
        app.graph.bookings.cancel(cancelled.id)
        app.clock.advance(3.hours) // 12:00 Monday: the 11 AM visit has ended
        val vm = BookingsViewModel(app.graph.bookings, app.graph.connectivity, app.clock)
        vm.load()
        advanceUntilIdle()
        val lists = assertNotNull(vm.state.value.valueOrNull)
        assertEquals(listOf(tomorrow.id), lists.upcoming.map { it.id })
        assertEquals(listOf(cancelled.id, today.id), lists.past.map { it.id })
    }

    @Test
    fun `pulling my bookings down shows the spinner until they are back - a quiet reload shows none`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val booking = app.graph.book()
        val vm = BookingsViewModel(app.graph.bookings, app.graph.connectivity, app.clock)
        vm.load()
        advanceUntilIdle()

        vm.load() // coming back to the tab, or a live update
        assertEquals(false, vm.refreshing.value)
        advanceUntilIdle()

        vm.pull()
        assertEquals(true, vm.refreshing.value)
        advanceUntilIdle()
        assertEquals(false, vm.refreshing.value)
        assertEquals(listOf(booking.id), vm.state.value.valueOrNull?.upcoming?.map { it.id })
    }

    @Test
    fun `a booking on screen updates itself when the server says it changed`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val booking = app.graph.book()
        val changes = MutableSharedFlow<LiveChange>()
        val vm = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle(), changes)
        val list = BookingsViewModel(app.graph.bookings, app.graph.connectivity, app.clock, changes)
        list.load()
        advanceUntilIdle()
        assertEquals(BookingStatus.CONFIRMED, vm.state.value.booking.valueOrNull?.status)

        app.graph.bookings.cancel(booking.id) // changed somewhere else, e.g. on another phone
        changes.emit(LiveChange.Booking(booking.id))
        advanceUntilIdle()

        assertEquals(BookingStatus.CANCELLED, vm.state.value.booking.valueOrNull?.status)
        assertEquals(listOf(booking.id), list.state.value.valueOrNull?.past?.map { it.id })
    }

    @Test
    fun `a booking's page starts loading rather than showing the list's copy - and uses that copy only offline`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val booking = app.graph.book()
        BookingsViewModel(app.graph.bookings, app.graph.connectivity, app.clock).load() // the list keeps a copy
        advanceUntilIdle()
        assertNotNull(app.graph.bookings.cached(booking.id))

        val online = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        assertEquals(Load.Loading, online.state.value.booking)
        advanceUntilIdle()
        assertEquals(booking.id, online.state.value.booking.valueOrNull?.id)

        app.graph.simulation.setOffline(true)
        val offline = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        assertEquals(Load.Loading, offline.state.value.booking)
        advanceUntilIdle()
        assertEquals(booking.id, offline.state.value.booking.valueOrNull?.id)
    }

    @Test
    fun `pulling a booking's page down shows the spinner until it is back`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val booking = app.graph.book()
        val vm = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        advanceUntilIdle()

        vm.pull()
        assertEquals(true, vm.state.value.refreshing)
        advanceUntilIdle()
        assertEquals(false, vm.state.value.refreshing)
        assertEquals(booking.id, vm.state.value.booking.valueOrNull?.id)
    }

    @Test
    fun `cancel frees the slot - and a second cancel is refused`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val booking = app.graph.book()
        val vm = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        advanceUntilIdle()
        vm.cancel()
        advanceUntilIdle()
        assertTrue(vm.state.value.justCancelled)
        assertEquals(44_900L, vm.state.value.booking.valueOrNull?.refundPaise)
        // The slot is free again: the same time can be booked.
        assertEquals(BookingStatus.CONFIRMED, app.graph.book().status)

        // Another screen still showing it as confirmed tries again.
        val stale = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        stale.cancel()
        advanceUntilIdle()
        assertEquals("This booking is already cancelled.", stale.state.value.cancelError)
    }

    @Test
    fun `the cancel sheet shows the refund for cancelling now`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val booking = app.graph.book() // Tuesday 10:00; it is Monday 09:00
        val vm = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        vm.previewRefund()
        advanceUntilIdle()
        assertEquals(44_900L, vm.state.value.refundPreview?.valueOrNull) // over 24 hours ahead: in full
        app.clock.advance(2.hours)
        vm.previewRefund()
        advanceUntilIdle()
        assertEquals(22_400L, vm.state.value.refundPreview?.valueOrNull) // half (the fake rounds down to rupees)
        vm.cancel()
        advanceUntilIdle()
        assertEquals(22_400L, vm.state.value.booking.valueOrNull?.refundPaise)
    }

    @Test
    fun `a visit that has started can't be cancelled`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val booking = app.graph.book()
        app.clock.advance(25.hours + 10.minutes) // Tuesday 10:10
        val vm = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        vm.cancel()
        advanceUntilIdle()
        assertEquals("This visit has already started, so it can't be cancelled.", vm.state.value.cancelError)
        assertEquals(BookingStatus.CONFIRMED, vm.state.value.booking.valueOrNull?.status)
    }

    @Test
    fun `an interrupted cancel is resent with the same key after process death`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val booking = app.graph.book()
        val saved = SavedStateHandle()
        app.graph.simulation.setFailure(Failure.TIMEOUT, FailureMode.ALWAYS)
        BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, saved).cancel()
        advanceTimeBy(1.seconds) // the cancel reached the server; its response is lost
        app.graph.simulation.setFailure(Failure.TIMEOUT, FailureMode.OFF)

        val restored = BookingDetailViewModel(booking.id, app.graph.bookings, app.graph.ids, app.clock, saved.afterProcessDeath())
        advanceUntilIdle()
        assertNull(restored.state.value.cancelError) // not "already cancelled": same key, same answer
        assertTrue(restored.state.value.justCancelled)
    }
}
