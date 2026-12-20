package com.maidondemand.app

import androidx.lifecycle.SavedStateHandle
import com.maidondemand.app.feature.pros.ProfessionalViewModel
import com.maidondemand.app.feature.pros.ResultsViewModel
import com.maidondemand.app.feature.pros.ReviewPayViewModel
import com.maidondemand.app.feature.pros.SearchViewModel
import com.maidondemand.app.feature.pros.refundsAhead
import com.maidondemand.app.feature.pros.toQuery
import com.maidondemand.app.feature.pros.toRoute
import com.maidondemand.app.navigation.ResultsRoute
import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.RefundStep
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.TimeOfDay
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import com.maidondemand.core.ui.Load
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

/** Choosing a professional yourself: search, results, profile, review and pay (against the fake server). */
class ChooseProfessionalTest : ViewModelTest() {

    private val indiranagar = Address(
        id = "home-1", house = "Flat 4B, Rose Apartments", street = "12th Main", area = "Indiranagar",
        cityId = "bengaluru", pincode = "560038",
    )

    private suspend fun TestScope.signedIn(app: TestApp) {
        app.graph.session.signInForTest(MOBILE)
        app.graph.place.set(indiranagar)
        advanceUntilIdle()
    }

    private fun search(app: TestApp, saved: SavedStateHandle = SavedStateHandle(), service: ServiceType? = null) =
        SearchViewModel(app.graph.place, app.graph.clock, saved, service)

    private fun results(app: TestApp, query: SearchQuery) = ResultsViewModel(query, app.graph.catalog, app.graph.connectivity)

    private fun profile(app: TestApp, id: String = "pro-asha", date: LocalDate = LocalDate.parse("2026-12-22"), saved: SavedStateHandle = SavedStateHandle()) =
        ProfessionalViewModel(id, ServiceType.CLEANING, date, app.graph.catalog, app.graph.clock, app.graph.connectivity, saved)

    private fun pay(app: TestApp, start: Instant = TUESDAY_10AM, saved: SavedStateHandle = SavedStateHandle(), id: String = "pro-asha") =
        ReviewPayViewModel(
            id, ServiceType.CLEANING, start, app.graph.catalog, app.graph.bookings, app.graph.session, app.graph.place,
            app.graph.ids, app.graph.connectivity, app.graph.clock, saved,
        )

    // ---- Search ----

    @Test
    fun `the search starts in the customer's area and city - today - for the service it was opened for`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = search(app, service = ServiceType.COOKING)
        val form = vm.state.value.form
        assertEquals("Indiranagar", form.area)
        assertEquals(ServiceType.COOKING, form.service)
        assertEquals(7, vm.state.value.days.size)
        assertEquals(LocalDate.parse("2026-12-21"), vm.state.value.days.first())

        vm.setDay(1)
        vm.setTimeOfDay(TimeOfDay.MORNING)
        vm.setMinRating(4.5)
        vm.setMaxPrice(500)
        vm.setArea("  ")
        assertEquals(
            SearchQuery("bengaluru", ServiceType.COOKING, LocalDate.parse("2026-12-22"), TimeOfDay.MORNING, 4.5, 500, area = null),
            vm.query(),
        )
    }

    @Test
    fun `the search form comes back as it was after process death`() = runTest {
        val app = testApp()
        signedIn(app)
        val saved = SavedStateHandle()
        search(app, saved).apply {
            setService(ServiceType.DISHWASHING)
            setArea("Koramangala")
            setDay(3)
            setTimeOfDay(TimeOfDay.EVENING)
            setMaxPrice(300)
        }
        val again = search(app, saved.afterProcessDeath()).state.value.form
        assertEquals(ServiceType.DISHWASHING, again.service)
        assertEquals("Koramangala", again.area)
        assertEquals(3, again.day)
        assertEquals(TimeOfDay.EVENING, again.timeOfDay)
        assertEquals(300, again.maxPrice)
        assertNull(again.minRating)
    }

    @Test
    fun `a search survives the trip through its route - an unreadable route is refused`() {
        val query = SearchQuery("bengaluru", ServiceType.CLEANING, LocalDate.parse("2026-12-22"), TimeOfDay.AFTERNOON, 4.0, 400, "HSR Layout")
        assertEquals(query, query.toRoute().toQuery())
        val plain = SearchQuery("pune", ServiceType.COOKING, LocalDate.parse("2026-12-25"))
        assertEquals(plain, plain.toRoute().toQuery())
        assertNull(ResultsRoute("bengaluru", "GARDENING", "2026-12-22").toQuery())
        assertNull(ResultsRoute("bengaluru", "CLEANING", "tomorrow").toQuery())
    }

    // ---- Results ----

    @Test
    fun `results list who can come - those from the customer's area first - with price - rating and earliest time`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = results(app, SearchQuery("bengaluru", ServiceType.CLEANING, LocalDate.parse("2026-12-22"), area = "Koramangala"))
        vm.load()
        advanceUntilIdle()
        val list = assertIs<Load.Ready<List<com.maidondemand.core.api.SearchResult>>>(vm.state.value).value
        assertTrue(list.isNotEmpty())
        assertTrue(list.all { it.professional.offers(ServiceType.CLEANING) && it.professional.cityId == "bengaluru" })
        assertEquals("Koramangala", list.first().professional.area)
        list.forEach { assertTrue(it.matchingSlots >= 1 && it.price == it.professional.priceFor(ServiceType.CLEANING)) }
    }

    @Test
    fun `filters narrow the results - and a search nobody matches is empty rather than failed`() = runTest {
        val app = testApp()
        signedIn(app)
        val day = LocalDate.parse("2026-12-22")
        val cheap = results(app, SearchQuery("bengaluru", ServiceType.CLEANING, day, minRating = 4.5, maxPrice = 450))
        cheap.load()
        advanceUntilIdle()
        val found = assertNotNull(cheap.state.value.valueOrNull)
        assertTrue(found.isNotEmpty())
        assertTrue(found.all { it.professional.rating >= 4.5 && it.price <= 450 })

        val nobody = results(app, SearchQuery("bengaluru", ServiceType.CLEANING, day, maxPrice = 100))
        nobody.load()
        advanceUntilIdle()
        assertEquals(emptyList(), nobody.state.value.valueOrNull)
    }

    @Test
    fun `results that fail offline load again by themselves when the phone is back online`() = runTest {
        val app = testApp()
        signedIn(app)
        app.graph.simulation.setOffline(true)
        val vm = results(app, SearchQuery("bengaluru", ServiceType.CLEANING, LocalDate.parse("2026-12-22")))
        vm.load()
        advanceUntilIdle()
        assertTrue(assertIs<Load.Failed>(vm.state.value).isOffline)

        app.graph.simulation.setOffline(false)
        advanceUntilIdle()
        assertIs<Load.Ready<*>>(vm.state.value)
    }

    @Test
    fun `pulling the results down shows the spinner until they're back - a list already up stays up`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = results(app, SearchQuery("bengaluru", ServiceType.CLEANING, LocalDate.parse("2026-12-22")))
        vm.load()
        advanceUntilIdle()
        vm.pull()
        assertTrue(vm.refreshing.value)
        assertIs<Load.Ready<*>>(vm.state.value)
        advanceUntilIdle()
        assertFalse(vm.refreshing.value)
    }

    // ---- Profile ----

    @Test
    fun `a profile shows the professional and their open hours - another day keeps the profile up while it loads`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = profile(app)
        vm.load()
        advanceUntilIdle()
        val detail = assertNotNull(vm.state.value.detail.valueOrNull)
        assertEquals("Asha Nair", detail.professional.name)
        assertEquals(449, detail.price)
        assertTrue(detail.openSlots.isNotEmpty())
        assertTrue(detail.openSlots.all { it.start >= ist("2026-12-22", 7) && it.start < ist("2026-12-23", 0) })

        vm.selectDate(LocalDate.parse("2026-12-24"))
        assertTrue(vm.state.value.switching)
        assertNotNull(vm.state.value.detail.valueOrNull) // the profile stays while the day loads
        advanceUntilIdle()
        assertFalse(vm.state.value.switching)
        assertEquals(LocalDate.parse("2026-12-24"), vm.state.value.date)
        assertTrue(assertNotNull(vm.state.value.detail.valueOrNull).openSlots.all { it.start >= ist("2026-12-24", 7) })
    }

    @Test
    fun `the chosen day survives process death`() = runTest {
        val app = testApp()
        signedIn(app)
        val saved = SavedStateHandle()
        profile(app, saved = saved).selectDate(LocalDate.parse("2026-12-25"))
        advanceUntilIdle()
        assertEquals(LocalDate.parse("2026-12-25"), profile(app, saved = saved.afterProcessDeath()).state.value.date)
    }

    @Test
    fun `a booked time disappears from the profile when it loads again`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = profile(app)
        vm.load()
        advanceUntilIdle()
        assertTrue(TUESDAY_10AM in assertNotNull(vm.state.value.detail.valueOrNull).openSlots.map { it.start })
        app.graph.book(TUESDAY_10AM)
        vm.load()
        advanceUntilIdle()
        assertFalse(TUESDAY_10AM in assertNotNull(vm.state.value.detail.valueOrNull).openSlots.map { it.start })
    }

    // ---- Review and pay ----

    @Test
    fun `review and pay starts with the visit - the server's bill - and the customer's mobile and address`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        val s = vm.state.value
        assertEquals("Asha Nair", assertNotNull(s.detail.valueOrNull).professional.name)
        val quote = assertNotNull(s.quote.valueOrNull)
        assertEquals(449, quote.total)
        assertEquals(MOBILE, s.contact.mobile)
        assertEquals(indiranagar.line(), s.contact.address)
        assertTrue(s.canPay)
    }

    @Test
    fun `paying holds the slot then pays once - a double tap is ignored - and the booking is in My bookings`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        vm.setName("Priya Sharma")
        vm.selectMethod(PaymentMethod.CARD)

        assertTrue(vm.pay())
        assertFalse(vm.pay()) // the second tap of a double tap
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(CheckoutStep.CONFIRMED, s.checkout.step)
        val id = assertNotNull(s.checkout.confirmedBookingId)
        val booking = app.graph.bookings.booking(id)
        assertEquals(BookingStatus.CONFIRMED, booking.status)
        assertEquals(PaymentMethod.CARD, booking.payment?.method)
        assertEquals("pro-asha", booking.professionalId)
        assertEquals(TUESDAY_10AM, booking.startAt)
        assertEquals("Priya Sharma", booking.customer.name)
        assertEquals(1, app.graph.bookings.bookings().size)
    }

    @Test
    fun `wrong details are shown on Pay and nothing is booked - fixing them lets it through`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        vm.setName("")
        vm.setMobile("12345")
        vm.setAddress("Flat 1")

        assertFalse(vm.pay())
        advanceUntilIdle()
        val s = vm.state.value
        assertTrue(s.showErrors && s.contact.nameInvalid && s.contact.mobileInvalid && s.contact.addressInvalid)
        assertEquals(CheckoutStep.READY, s.checkout.step)
        assertTrue(app.graph.bookings.bookings().isEmpty())

        vm.setName("Priya Sharma")
        vm.setMobile("+91 98765 43210")
        vm.setAddress("Flat 4B, Rose Apartments, Indiranagar")
        assertTrue(vm.pay())
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        assertEquals(MOBILE, app.graph.bookings.booking(assertNotNull(vm.state.value.checkout.confirmedBookingId)).customer.mobile)
    }

    @Test
    fun `a tip is priced by the server before paying - and charged with the visit`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        vm.setName("Priya Sharma")
        val tip = assertNotNull(vm.state.value.quote.valueOrNull).tipOptions.first()
        vm.selectTip(tip)
        assertFalse(vm.pay()) // waits for the new bill, so the total shown is the one charged
        advanceUntilIdle()
        assertEquals(449 + tip, assertNotNull(vm.state.value.quote.valueOrNull).total)

        vm.pay()
        advanceUntilIdle()
        val booking = app.graph.bookings.booking(assertNotNull(vm.state.value.checkout.confirmedBookingId))
        assertEquals((449L + tip) * 100, booking.pricePaise)
        assertEquals(tip * 100L, booking.tipPaise)
    }

    @Test
    fun `a time someone else just took sends the customer back for another - with nothing charged`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        vm.setName("Priya Sharma")
        app.graph.simulation.setFailure(Failure.SLOT_CONFLICT, FailureMode.ONCE)
        vm.pay()
        advanceUntilIdle()
        val s = vm.state.value
        assertEquals(CheckoutFailure.SLOT_TAKEN, s.checkout.failure)
        assertTrue(s.checkout.failure!!.needsNewSlot)
        assertFalse(s.canPay)
        assertTrue(app.graph.bookings.bookings().none { it.customerId == app.graph.session.session.value?.customerId })
    }

    @Test
    fun `a declined payment can be paid again - with the other method - once`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        vm.setName("Priya Sharma")
        app.graph.simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        vm.pay()
        advanceUntilIdle()
        assertEquals(CheckoutFailure.PAYMENT_DECLINED, vm.state.value.checkout.failure)
        assertTrue(vm.state.value.canPay)
        assertTrue(vm.state.value.locked) // the hold stays: the same details

        vm.selectMethod(PaymentMethod.CARD)
        vm.pay()
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        val bookings = app.graph.bookings.bookings()
        assertEquals(1, bookings.size)
        assertEquals(PaymentMethod.CARD, bookings.single().payment?.method)
    }

    @Test
    fun `a lost answer is retried with the same keys - one hold and one charge`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        vm.setName("Priya Sharma")
        app.graph.simulation.setFailure(Failure.TIMEOUT, FailureMode.ONCE)
        vm.pay()
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        assertEquals(1, app.graph.bookings.bookings().size)
    }

    @Test
    fun `a bank that's still deciding is checked - never paid twice`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        vm.setName("Priya Sharma")
        app.graph.simulation.setFailure(Failure.PAYMENT_PENDING, FailureMode.ONCE)
        vm.pay()
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        assertEquals(PaymentStatus.SUCCEEDED, app.graph.bookings.bookings().single().payment?.status)
    }

    @Test
    fun `a hold left unpaid past its time asks for another time`() = runTest {
        val app = testApp()
        signedIn(app)
        val vm = pay(app)
        advanceUntilIdle()
        vm.setName("Priya Sharma")
        app.graph.simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        vm.pay()
        advanceUntilIdle()
        app.clock.advance(11.minutes) // the 10-minute hold runs out
        vm.pay()
        advanceUntilIdle()
        val failure = assertNotNull(vm.state.value.checkout.failure)
        assertTrue(failure.needsNewSlot, "got $failure")
    }

    @Test
    fun `the details - the tip and a paid checkout come back after process death - without paying again`() = runTest {
        val app = testApp()
        signedIn(app)
        val saved = SavedStateHandle()
        val vm = pay(app, saved = saved)
        advanceUntilIdle()
        vm.setName("Priya Sharma")
        vm.setAddress("Flat 9, Lake View Road, Indiranagar")
        vm.pay()
        advanceUntilIdle()
        val id = assertNotNull(vm.state.value.checkout.confirmedBookingId)

        val again = pay(app, saved = saved.afterProcessDeath())
        advanceTimeBy(1)
        advanceUntilIdle()
        val s = again.state.value
        assertEquals("Priya Sharma", s.contact.name)
        assertEquals("Flat 9, Lake View Road, Indiranagar", s.contact.address)
        assertEquals(CheckoutStep.CONFIRMED, s.checkout.step)
        assertEquals(id, s.checkout.confirmedBookingId)
        assertFalse(again.pay())
        advanceUntilIdle()
        assertEquals(1, app.graph.bookings.bookings().size)
    }

    @Test
    fun `the name comes from the customer's last booking when they haven't typed one`() = runTest {
        val app = testApp()
        signedIn(app)
        app.graph.book(TUESDAY_10AM)
        val vm = pay(app, start = TUESDAY_10AM + 120.minutes)
        advanceUntilIdle()
        assertEquals(DETAILS.name, vm.state.value.contact.name)
    }

    @Test
    fun `only refund deadlines still ahead are offered`() {
        val visit = Instant.parse("2026-12-22T12:30:00Z") // Tue 22 Dec, 6 pm IST
        val quote = PriceQuote(
            ruleVersion = 1, lines = emptyList(), total = 449, gstPercent = 5, gstIncluded = 21.38, arriveBy = visit,
            refunds = listOf(RefundStep(visit - (24 * 60).minutes, 100, 449), RefundStep(visit - 120.minutes, 50, 224)),
            cancellationPolicy = "", tipOptions = emptyList(),
        )
        assertEquals(2, refundsAhead(quote, visit - (25 * 60).minutes).size)
        assertEquals(listOf(224), refundsAhead(quote, visit - (5 * 60).minutes).map { it.refund }) // booked the same day
        assertTrue(refundsAhead(quote, visit - 60.minutes).isEmpty())
    }
}
