package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.QuoteLine
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.Session
import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.payment.DemoPayments
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.release.AppKind
import com.maidondemand.core.release.AppPlatform
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.ReportDraft
import com.maidondemand.core.support.SupportKind
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.Ist
import com.maidondemand.core.time.inZone
import com.maidondemand.core.util.RandomIdGenerator
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime

/** The built-in backend's rules, through the same interfaces the app calls, with no latency. */
class BuiltInBackendTest {

    private class Clock(var at: Instant) : AppClock {
        override fun now() = at
        override val zone = Ist.zone
        fun advance(by: Duration) { at += by }
    }

    private val clock = Clock(ist(21, 9)) // Monday 21 Dec 2026, 9 am
    private val simulation = SimulationController(initial = SimulationSettings(latency = Latency.NONE))
    private val store = InMemoryKeyValueStore()
    private var session: Session? = null
    private val backend = BuiltInBackend(
        clock, simulation, SimulatedNetwork(simulation, Random(1)), RandomIdGenerator(Random(3)), store,
        session = { session }, otherCustomersLoad = 0,
    )
    private val tuesday10 = ist(22, 10)
    private val cleaning = listOf(CartItem("sweeping-mopping", 60), CartItem("utensils", 30))

    private suspend fun signIn(mobile: String = "9876543210"): Session {
        val signedIn = backend.api.verifyCode(backend.api.requestCode(mobile), DEMO_SIGN_IN_CODE)
        session = signedIn
        return signedIn
    }

    private suspend fun home(me: Session): Address = backend.api.saveAddress(
        me.customerId,
        Address(house = "Flat 4B", street = "12th Main", area = "Indiranagar", cityId = "bengaluru", pincode = "560038", lat = 12.9719, lng = 77.6412),
    )

    private suspend fun book(
        address: Address,
        items: List<CartItem> = cleaning,
        start: Instant = tuesday10,
        key: String = "key-" + Random.nextInt(),
        coupon: String? = null,
        usePass: Boolean = false,
    ): Booking = backend.store.book(
        CartBookingRequest(address.id, "bengaluru", items, CartMode.SCHEDULED, start.toString(), coupon = coupon, usePass = usePass),
        key,
    )

    private suspend fun pay(booking: Booking, method: PaymentMethod = PaymentMethod.UPI): Booking =
        backend.api.pay(PayRequest(booking.customerId, booking.id, method), "pay-" + booking.id).booking

    @Test
    fun theVersionCheckAnswersAsTheServersStandardSettings() = runTest {
        val current = backend.releases.release(InstalledApp(AppKind.CUSTOMER, AppPlatform.ANDROID, "1.0", 1))
        assertEquals(UpdateKind.NONE, current.update)
        assertEquals("1.0", current.latestVersion)
        assertEquals(1, current.minimumBuild)
        assertEquals("https://play.google.com/store/apps/details?id=com.maidondemand.app", current.storeUrl)
        assertNull(current.title)

        // Below the lowest supported build: the server's words for the customer app, none for the partner app.
        val tooOld = backend.releases.release(InstalledApp(AppKind.CUSTOMER, AppPlatform.IOS, "0.9", 0))
        assertEquals(UpdateKind.HARD, tooOld.update)
        assertEquals("Update needed", tooOld.title)
        assertEquals(
            "This version of Maid on Demand no longer works. Update to version 1.0 to keep booking.",
            tooOld.message,
        )
        assertNull(backend.releases.release(InstalledApp(AppKind.PARTNER, AppPlatform.ANDROID, "0.9", 0)).title)
    }

    @Test
    fun theShopHasTheServersServicesAndBengalurusThreeAreas() = runTest {
        val catalogue = backend.store.catalogue("bengaluru")
        assertTrue(catalogue.services.size >= 15)
        val here = backend.server.professionals.filter { it.cityId == "bengaluru" }
        assertTrue(here.size >= 8)
        assertEquals(setOf("Indiranagar", "Koramangala", "HSR Layout"), here.map { it.area }.toSet())
        here.forEach { pro ->
            assertTrue(pro.bio.isNotBlank() && pro.languages.isNotEmpty() && pro.reviewCount > 0 && pro.experienceYears > 0, pro.name)
        }
        // Someone in Bengaluru can do every service on sale.
        val skills = here.flatMap { it.prices.keys }.toSet()
        assertEquals(ServiceType.entries.toSet() - ServiceType.DEEP_CLEANING, skills)
        assertTrue(backend.store.bootstrap().copy.size > 500)
        // The home page ends on the greyed brand name, as the server's does; a city we don't serve yet too.
        assertEquals("Maid on Demand", backend.store.home("bengaluru", null).signOff?.wordmark)
        assertEquals("Maid on Demand", backend.store.home("jaipur", null).signOff?.wordmark)
    }

    @Test
    fun aChosenProfessionalIsFoundProfiledQuotedAndBookedForAnHour() = runTest {
        // Every service says whose skill it needs, so the app can offer "See all professionals" for it.
        assertTrue(backend.store.catalogue("bengaluru").services.all { it.skill != null })

        val me = signIn()
        val address = home(me)
        val tuesday = tuesday10.toLocalDateTime().date
        val results = backend.api.search(SearchQuery("bengaluru", ServiceType.CLEANING, tuesday, minRating = 4.0))
        assertTrue(results.isNotEmpty())
        assertTrue(results.all { it.professional.rating >= 4.0 && it.matchingSlots > 0 })

        val chosen = results.first()
        val profile = backend.api.professional(chosen.professional.id, ServiceType.CLEANING, tuesday)
        assertTrue(chosen.earliestSlot in profile.openSlots)
        val slot = profile.openSlots.first()
        val quote = backend.api.quote(QuoteRequest(chosen.professional.id, ServiceType.CLEANING, slot.start))
        assertEquals(profile.price, quote.lines.first { it.kind == QuoteLine.Kind.VISIT }.amount)

        val held = backend.api.createBooking(
            CreateBookingRequest(me.customerId, chosen.professional.id, ServiceType.CLEANING, slot.start,
                CustomerDetails("Test Customer", me.mobile, address.line())),
            "hold-1",
        )
        assertEquals(BookingStatus.CONFIRMED, pay(held).status)
        assertEquals(60.minutes, held.endAt - held.startAt)
        assertFalse(slot in backend.api.professional(chosen.professional.id, ServiceType.CLEANING, tuesday).openSlots)
    }

    @Test
    fun theCartIsPricedAndBookedWithSomeoneWhoCanDoEveryTask() = runTest {
        val me = signIn()
        val address = home(me)
        val quote = backend.store.quote(CartRequest("bengaluru", cleaning, CartMode.SCHEDULED, tuesday10.toString()))
        assertEquals("Item total", quote.lines.first().label)
        assertTrue(quote.total.paise > 0)
        assertNull(quote.problem)
        val slots = backend.store.slots(CartRequest("bengaluru", cleaning, CartMode.SCHEDULED))
        assertTrue(slots.days.isNotEmpty())
        val times = slots.days.flatMap { day -> day.periods.flatMap { it.slots } }.map { Instant.parse(it.start).toLocalDateTime() }
        assertTrue(times.all { it.hour in 7..19 && it.minute == 0 }, "starts on the hour, ending by 9 pm")

        val held = book(address)
        assertEquals(BookingStatus.PENDING_PAYMENT, held.status)
        assertEquals(90, held.minutes)
        assertEquals(quote.total.paise, held.pricePaise)
        val first = backend.store.catalogue("bengaluru").services.first { it.id == cleaning.first().serviceId }.name
        assertEquals("$first + 1 more", held.display?.title)
        val pro = backend.server.professionals.first { it.id == held.professionalId }
        assertTrue(held.tasks.size == 2 && pro.cityId == "bengaluru")

        val paid = pay(held)
        assertEquals(BookingStatus.CONFIRMED, paid.status)
        assertEquals(listOf(paid.id), backend.api.bookings(me.customerId).map { it.id })
        assertTrue(paid.cancel?.allowed == true)
    }

    @Test
    fun theDeclineTestCardIsDeclinedAndTheGoodOnePaysAsOnTheServer() = runTest {
        val me = signIn()
        val address = home(me)
        val held = book(address)
        val declining = PaymentInstrument(PaymentMethod.CARD, DemoPayments.DECLINE_CARD_TOKEN)
        val good = PaymentInstrument(PaymentMethod.CARD, HttpMaidApi.DEMO_CARD_TOKEN)

        assertFailsWith<ApiError.PaymentDeclined> { backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.CARD, declining), "k1") }
        assertFailsWith<ApiError.PaymentDeclined> { backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.CARD, declining), "k1") }
        // The same key with another card is another request, as on the server.
        assertFailsWith<ApiError.IdempotencyMismatch> { backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.CARD, good), "k1") }

        val paid = backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.CARD, good), "k2")
        assertEquals(BookingStatus.CONFIRMED, paid.booking.status)
        val upi = book(address, start = ist(23, 10))
        assertEquals(
            BookingStatus.CONFIRMED,
            backend.api.pay(PayRequest(me.customerId, upi.id, PaymentMethod.UPI, DemoPayments.UPI), "k3").booking.status,
        )
    }

    @Test
    fun anUnpaidHoldLapsesAndFreesTheTime() = runTest {
        val me = signIn()
        val address = home(me)
        val laundry = listOf(CartItem("laundry", 60))
        val holds = bookUntilFull(address, laundry, tuesday10)
        assertTrue(holds.isNotEmpty())

        clock.advance(11.minutes)
        assertTrue(backend.api.bookings(me.customerId).none { it.status == BookingStatus.PENDING_PAYMENT })
        assertEquals(BookingStatus.PENDING_PAYMENT, book(address, laundry).status)
    }

    @Test
    fun nobodyIsBookedTwiceForTheSameTime() = runTest {
        val me = signIn()
        val address = home(me)
        val babysitting = listOf(CartItem("babysitting-help", 60))
        val booked = bookUntilFull(address, babysitting, tuesday10)
        assertTrue(booked.isNotEmpty())
        assertEquals(booked.size, booked.map { it.professionalId }.distinct().size)

        // Booked 10 to 11:30, so busy at 11 as well: nobody gets them for an 11 o'clock visit.
        val long = book(address, listOf(CartItem("sweeping-mopping", 90)), start = ist(23, 10))
        val atEleven = bookUntilFull(address, listOf(CartItem("sweeping-mopping", 30)), ist(23, 11))
        assertTrue(atEleven.isNotEmpty() && atEleven.none { it.professionalId == long.professionalId })
    }

    @Test
    fun repeatingARequestWithItsKeyDoesItOnce() = runTest {
        val me = signIn()
        val address = home(me)
        val once = book(address, key = "same")
        val again = book(address, key = "same")
        assertEquals(once.id, again.id)
        assertEquals(1, backend.api.bookings(me.customerId).size)

        val card = backend.relationships.buyGiftCard(500, PaymentMethod.UPI, "gift")
        assertEquals(card, backend.relationships.buyGiftCard(500, PaymentMethod.UPI, "gift"))
        assertEquals(1, backend.relationships.giftCards().cards.size)

        backend.relationships.redeemGiftCard(card.code)
        assertEquals(50_000, backend.api.wallet(me.customerId).cashPaise)
        assertFailsWith<ApiError.Invalid> { backend.relationships.redeemGiftCard(card.code) }
    }

    @Test
    fun cancellingADayAheadRefundsInFullToMoney() = runTest {
        val me = signIn()
        val paid = pay(book(home(me)))
        val cancelled = backend.api.cancel(me.customerId, paid.id, "cancel", RefundTo.BALANCE)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertEquals(paid.pricePaise, cancelled.refundPaise)
        assertEquals(paid.pricePaise, backend.api.wallet(me.customerId).cashPaise)
        assertEquals(paid.pricePaise, backend.support.mine().refunds.single().amountPaise)
        // Repeating the cancel changes nothing.
        assertEquals(cancelled.id, backend.api.cancel(me.customerId, paid.id, "cancel", RefundTo.BALANCE).id)
        assertEquals(paid.pricePaise, backend.api.wallet(me.customerId).cashPaise)
    }

    @Test
    fun couponsAndThePassComeOffTheBill() = runTest {
        val me = signIn()
        val address = home(me)
        val plain = backend.store.quote(CartRequest("bengaluru", cleaning, CartMode.SCHEDULED, tuesday10.toString()))
        val welcome = backend.store.quote(CartRequest("bengaluru", cleaning, CartMode.SCHEDULED, tuesday10.toString(), coupon = "WELCOME50"))
        assertEquals("WELCOME50", welcome.promo?.coupon)
        assertTrue(welcome.total.paise < plain.total.paise)
        pay(book(address, coupon = "WELCOME50"))
        // First visit only.
        assertFailsWith<ApiError.Invalid> { book(address, start = ist(23, 10), coupon = "WELCOME50") }

        val pass = backend.store.buyPass(PaymentMethod.UPI, "pass")
        assertEquals(3, pass.current?.visitsLeft)
        val short = listOf(CartItem("sweeping-mopping", 60))
        val withPass = pay(book(address, short, start = ist(24, 10), usePass = true))
        assertEquals(Shop.PASS_LABEL, withPass.discountLabel)
        assertEquals(2, backend.store.pass().current?.visitsLeft)
    }

    @Test
    fun theDeveloperMenusFailuresHappenHereToo() = runTest {
        val me = signIn()
        val address = home(me)
        simulation.setOffline(true)
        assertFailsWith<ApiError.Offline> { backend.store.catalogue("bengaluru") }
        simulation.setOffline(false)

        simulation.setFailure(Failure.SERVER_ERROR, FailureMode.ONCE)
        assertFailsWith<ApiError.Server> { backend.store.home("bengaluru", null) }

        // Another customer takes the first professional just before: someone else gets the visit.
        simulation.setFailure(Failure.SLOT_CONFLICT, FailureMode.ONCE)
        val held = book(address)
        assertEquals(BookingStatus.PENDING_PAYMENT, held.status)
        assertEquals(2, backend.server.bookingCount())

        simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        assertFailsWith<ApiError.PaymentDeclined> { backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.UPI), "declined") }
        assertEquals(BookingStatus.CONFIRMED, backend.api.pay(PayRequest(me.customerId, held.id, PaymentMethod.UPI), "again").booking.status)
    }

    @Test
    fun aVisitGoesByTheClockAndCanBeRatedAndReported() = runTest {
        val me = signIn()
        val paid = pay(book(home(me), start = ist(21, 13)))
        assertEquals(TrackingStep.ASSIGNED, backend.changes.tracking(paid.id).step)

        clock.at = ist(21, 13) - 10.minutes
        val onTheWay = backend.changes.tracking(paid.id)
        assertEquals(TrackingStep.ON_THE_WAY, onTheWay.step)
        assertTrue(onTheWay.live && onTheWay.etaMinutes != null && onTheWay.location != null)
        assertEquals(paid.startCode, backend.changes.liveVisit()?.startCode)

        clock.at = ist(21, 13) + 20.minutes
        assertEquals(TrackingStep.IN_PROGRESS, backend.changes.tracking(paid.id).step)
        val report = backend.support.report(paid.id, ReportDraft(SupportKind.NOT_FINISHED, description = "Left the kitchen half done"), "report")
        assertEquals(CaseStatus.RESOLVED, report.status)
        assertEquals(CaseOutcome.REFUND, report.resolution?.outcome)
        assertEquals(report.id, backend.support.report(paid.id, ReportDraft(SupportKind.NOT_FINISHED, description = "Left the kitchen half done"), "report").id)

        clock.at = ist(21, 16)
        assertEquals(TrackingStep.DONE, backend.changes.tracking(paid.id).step)
        assertNull(backend.changes.liveVisit())
        assertEquals(listOf(paid.id), backend.relationships.pendingRatings().map { it.bookingId })
        backend.relationships.rateVisit(paid.id, paid.id, 5, listOf("Thorough"), "Lovely")
        assertTrue(backend.relationships.pendingRatings().isEmpty())
        assertFailsWith<ApiError.Invalid> { backend.relationships.rateVisit(paid.id, paid.id, 4, emptyList(), "") }

        backend.relationships.setFavourite(paid.professionalId, true)
        assertEquals(paid.tasks.map { it.serviceId }, backend.relationships.favourites().single().lastItems.map { it.serviceId })
    }

    @Test
    fun aChangedBookingIsAnnouncedAsTheServersLiveEventsAre() = runTest {
        val me = signIn()
        val paid = pay(book(home(me)))
        val heard = mutableListOf<String>()
        val listening = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { backend.changedBookings.collect { heard += it } }
        backend.api.cancel(me.customerId, paid.id, "cancel", RefundTo.ORIGINAL)
        assertEquals(listOf(paid.id), heard)
        listening.cancel()
    }

    @Test
    fun movingAVisitIsTheServersAndSaysSo() = runTest {
        val me = signIn()
        val paid = pay(book(home(me)))
        val changes = backend.changes.changes(paid.id)
        assertFalse(changes.reschedule!!.allowed)
        assertEquals(VisitClock.MOVE_NEEDS_SERVER, changes.reschedule!!.reason)
        assertEquals(VisitClock.MOVE_NEEDS_SERVER, assertFailsWith<ApiError.Invalid> { backend.changes.rescheduleTimes(paid.id, paid.id) }.message)
    }

    @Test
    fun anAccountWithAnUpcomingVisitCantBeDeletedUntilItIsSortedOut() = runTest {
        val me = signIn()
        val paid = pay(book(home(me)))
        val blocked = backend.relationships.deletionCheck()
        assertFalse(blocked.allowed)
        assertFailsWith<ApiError.Invalid> { backend.relationships.deleteAccount() }

        backend.api.cancel(me.customerId, paid.id, "cancel", RefundTo.ORIGINAL)
        assertTrue(backend.relationships.deletionCheck().allowed)
        backend.relationships.deleteAccount()
        assertTrue(backend.api.bookings(me.customerId).isEmpty())
        assertTrue(backend.api.addresses(me.customerId).isEmpty())
    }

    @Test
    fun whatItKeepsSurvivesTheAppBeingClosed() = runTest {
        val me = signIn()
        val paid = pay(book(home(me)))
        backend.store.buyPass(PaymentMethod.UPI, "pass")
        val reopened = BuiltInBackend(clock, simulation, SimulatedNetwork(simulation, Random(1)), RandomIdGenerator(Random(4)), store, { session }, 0)
        assertEquals(listOf(paid.id), reopened.api.bookings(me.customerId).map { it.id })
        assertNotNull(reopened.store.pass().current)
    }

    /** Holds [items] at [start] until nobody is left: the last try must be "taken", nothing else. */
    private suspend fun bookUntilFull(address: Address, items: List<CartItem>, start: Instant): List<Booking> {
        val booked = mutableListOf<Booking>()
        while (true) {
            booked += runCatching { book(address, items, start) }.getOrElse {
                assertTrue(it is ApiError.SlotUnavailable, "ends with the time taken, not $it")
                return booked
            }
        }
    }

    private fun Instant.toLocalDateTime() = toLocalDateTime(Ist.zone)

    private companion object {
        /** [day] December 2026, [hour]:00 IST. */
        fun ist(day: Int, hour: Int): Instant = LocalDateTime(2026, 12, day, hour, 0).inZone(Ist.zone)
    }
}
