package com.maidondemand.app

import com.maidondemand.app.feature.tracking.LiveVisitViewModel
import com.maidondemand.app.feature.tracking.VisitTrackingViewModel
import com.maidondemand.app.feature.tracking.currentIndex
import com.maidondemand.app.feature.tracking.followable
import com.maidondemand.app.feature.tracking.oneDecimal
import com.maidondemand.app.feature.tracking.showsMap
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.BookingChangesApi
import com.maidondemand.core.changes.ChangeTimes
import com.maidondemand.core.changes.LiveVisit
import com.maidondemand.core.changes.RecoveryChoice
import com.maidondemand.core.changes.RescheduleQuote
import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.changes.VisitTracking
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.simulation.SimulatedTracking
import com.maidondemand.core.store.LatLng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Home's live bar and the booking page's tracker, following visits on [SimulatedTracking]. */
class TrackingViewModelsTest : ViewModelTest() {

    private val home = LatLng(12.9719, 77.6412)

    /** The server's tracking answers from [sim]; [down] makes every call fail, as offline or the demo mode does. */
    private class TrackingApi(val sim: SimulatedTracking) : BookingChangesApi {
        var down = false
        var liveCalls = 0
        var trackingCalls = 0

        override suspend fun liveVisit(): LiveVisit? {
            liveCalls++
            if (down) throw ApiError.Offline()
            return sim.liveVisit()
        }

        override suspend fun tracking(bookingId: String, visitId: String?): VisitTracking {
            trackingCalls++
            if (down) throw ApiError.Offline()
            return sim.tracking(bookingId, visitId)
        }

        override suspend fun changes(bookingId: String): BookingChanges = unused()
        override suspend fun rescheduleTimes(bookingId: String, visitId: String): ChangeTimes = unused()
        override suspend fun rescheduleQuote(bookingId: String, visitId: String, start: String): RescheduleQuote = unused()
        override suspend fun reschedule(bookingId: String, visitId: String, start: String, method: PaymentMethod?, key: String): Booking = unused()
        override suspend fun requestExtension(bookingId: String, visitId: String, minutes: Int, method: PaymentMethod, key: String): BookingChanges = unused()
        override suspend fun recoveryTimes(bookingId: String): ChangeTimes = unused()
        override suspend fun chooseRecovery(bookingId: String, choice: RecoveryChoice, start: String?): BookingChanges = unused()

        private fun unused(): Nothing = error("Tracking screens don't call this")
    }

    private class Setup(val clock: TestClock, val sim: SimulatedTracking, val api: TrackingApi)

    /** A visit by Asha starting an hour from now, accepted and paid. */
    private fun TestScope.booked(): Setup {
        val clock = TestClock(MONDAY_9AM, testScheduler)
        val sim = SimulatedTracking(clock)
        val start = clock.now() + 1.hours
        sim.accept("bk-1", "occ-1", "Asha", start, start + 1.hours, startCode = "4821", home = home)
        return Setup(clock, sim, TrackingApi(sim))
    }

    // Home's live bar

    @Test
    fun theBarAppearsAndMovesOnWithTheStepsThenGoes() = runTest {
        val s = booked()
        val live = MutableSharedFlow<LiveChange>()
        val vm = LiveVisitViewModel(s.api, live)
        runCurrent()
        assertEquals(TrackingStep.ASSIGNED, vm.visit.value?.step)
        assertEquals("Asha", vm.visit.value?.professionalName)

        // Each step is a booking event: the bar reads the visit again.
        s.sim.onTheWay("bk-1", "occ-1")
        live.emit(LiveChange.Booking("bk-1"))
        runCurrent()
        assertEquals(TrackingStep.ON_THE_WAY, vm.visit.value?.step)
        assertEquals("4821", vm.visit.value?.startCode)

        s.sim.arrived("bk-1", "occ-1")
        live.emit(LiveChange.Booking("bk-1"))
        runCurrent()
        assertEquals(TrackingStep.ARRIVED, vm.visit.value?.step)

        s.sim.started("bk-1", "occ-1")
        live.emit(LiveChange.Everything)
        runCurrent()
        assertEquals(TrackingStep.IN_PROGRESS, vm.visit.value?.step)

        s.sim.done("bk-1", "occ-1")
        live.emit(LiveChange.Booking("bk-1"))
        runCurrent()
        assertNull(vm.visit.value, "a finished visit leaves the bar")
    }

    @Test
    fun aProfileChangeDoesNotReloadTheBar() = runTest {
        val s = booked()
        val live = MutableSharedFlow<LiveChange>()
        LiveVisitViewModel(s.api, live)
        runCurrent()
        val calls = s.api.liveCalls
        live.emit(LiveChange.Profile("me"))
        runCurrent()
        assertEquals(calls, s.api.liveCalls)
    }

    @Test
    fun aFailureHidesTheBarQuietly() = runTest {
        val s = booked()
        s.api.down = true
        val vm = LiveVisitViewModel(s.api)
        runCurrent()
        assertNull(vm.visit.value)

        s.api.down = false
        vm.load()
        runCurrent()
        assertNotNull(vm.visit.value)

        // Shown, then the call fails (offline, an older server): the bar goes rather than going stale.
        s.api.down = true
        vm.load()
        runCurrent()
        assertNull(vm.visit.value)
    }

    @Test
    fun nothingLiveMeansNoBar() = runTest {
        val clock = TestClock(MONDAY_9AM, testScheduler)
        val vm = LiveVisitViewModel(TrackingApi(SimulatedTracking(clock)))
        runCurrent()
        assertNull(vm.visit.value)
    }

    @Test
    fun theBarPollsOnlyWhileHomeIsShownAndTheyAreOnTheWay() = runTest {
        val s = booked()
        val vm = LiveVisitViewModel(s.api)
        runCurrent()
        val first = s.api.liveCalls

        // Coming later, on screen: nothing moves, so no polling.
        vm.setVisible(true)
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(first, s.api.liveCalls)

        // On the way but Home hidden: still no polling.
        vm.setVisible(false)
        s.sim.onTheWay("bk-1", "occ-1")
        vm.load()
        runCurrent()
        val afterLoad = s.api.liveCalls
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(afterLoad, s.api.liveCalls)

        // On the way and shown: once every refreshSeconds (10).
        vm.setVisible(true)
        advanceTimeBy(10.seconds)
        runCurrent()
        assertEquals(afterLoad + 1, s.api.liveCalls)
        advanceTimeBy(10.seconds)
        runCurrent()
        assertEquals(afterLoad + 2, s.api.liveCalls)

        // Arrived: the next answer stops the polling.
        s.sim.arrived("bk-1", "occ-1")
        advanceTimeBy(10.seconds)
        runCurrent()
        assertEquals(TrackingStep.ARRIVED, vm.visit.value?.step)
        val arrived = s.api.liveCalls
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(arrived, s.api.liveCalls)
        vm.setVisible(false)
    }

    // The booking page's tracker

    @Test
    fun theTrackerShowsStepsAndWhereTheyAre() = runTest {
        val s = booked()
        s.sim.onTheWay("bk-1", "occ-1")
        s.sim.sendLocation("bk-1", "occ-1", 12.9352, 77.6245, 12.0)
        val vm = VisitTrackingViewModel("bk-1", s.api)
        runCurrent()

        val tracking = assertNotNull(vm.tracking.value)
        assertTrue(tracking.followable)
        assertTrue(tracking.showsMap)
        assertEquals(1, tracking.currentIndex, "on the way is the second step")
        assertEquals(5, tracking.steps.size)
        assertEquals(home, tracking.home)
        assertEquals(LatLng(12.9352, 77.6245), tracking.location?.position)
        assertEquals("About 15 min away", tracking.subtitle)
        assertEquals("4.5", oneDecimal(assertNotNull(tracking.distanceKm)))
        assertNotNull(tracking.steps[1].at, "the step's time is shown")
    }

    @Test
    fun theMapFollowsThemWhileShownAndStopsAtTheDoor() = runTest {
        val s = booked()
        s.sim.onTheWay("bk-1", "occ-1")
        s.sim.sendLocation("bk-1", "occ-1", 12.9352, 77.6245)
        val vm = VisitTrackingViewModel("bk-1", s.api)
        runCurrent()
        val first = s.api.trackingCalls

        // The page isn't on screen: no polling.
        advanceTimeBy(30.seconds)
        runCurrent()
        assertEquals(first, s.api.trackingCalls)

        vm.setVisible(true)
        s.sim.sendLocation("bk-1", "occ-1", 12.9500, 77.6300)
        advanceTimeBy(10.seconds)
        runCurrent()
        assertEquals(first + 1, s.api.trackingCalls)
        assertEquals(LatLng(12.9500, 77.6300), vm.tracking.value?.location?.position)

        s.sim.arrived("bk-1", "occ-1")
        advanceTimeBy(10.seconds)
        runCurrent()
        val arrived = assertNotNull(vm.tracking.value)
        assertEquals(TrackingStep.ARRIVED, arrived.step)
        assertFalse(arrived.showsMap, "at the door, the map goes")
        assertEquals(2, arrived.currentIndex)
        val calls = s.api.trackingCalls
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(calls, s.api.trackingCalls, "polling stops after they arrive")
        vm.setVisible(false)
    }

    @Test
    fun aStalePointShowsTheStepsWithoutTheMap() = runTest {
        val s = booked()
        s.sim.onTheWay("bk-1", "occ-1")
        s.sim.sendLocation("bk-1", "occ-1", 12.9352, 77.6245)
        s.clock.advance(4.hours)
        val vm = VisitTrackingViewModel("bk-1", s.api)
        runCurrent()
        val tracking = assertNotNull(vm.tracking.value)
        assertEquals(TrackingStep.ON_THE_WAY, tracking.step)
        assertTrue(tracking.followable)
        assertFalse(tracking.live)
        assertFalse(tracking.showsMap)
    }

    @Test
    fun aFailureKeepsWhatWasShownOrShowsNothing() = runTest {
        val s = booked()
        s.api.down = true
        val vm = VisitTrackingViewModel("bk-1", s.api)
        runCurrent()
        assertNull(vm.tracking.value)

        s.api.down = false
        vm.load()
        runCurrent()
        assertEquals(TrackingStep.ASSIGNED, vm.tracking.value?.step)

        s.api.down = true
        vm.load()
        runCurrent()
        assertEquals(TrackingStep.ASSIGNED, vm.tracking.value?.step)
    }

    @Test
    fun aFinishedVisitIsNotFollowedAndPointsAtItsLastStep() = runTest {
        val s = booked()
        s.sim.onTheWay("bk-1", "occ-1")
        s.sim.arrived("bk-1", "occ-1")
        s.sim.started("bk-1", "occ-1")
        val vm = VisitTrackingViewModel("bk-1", s.api)
        runCurrent()
        assertTrue(assertNotNull(vm.tracking.value).followable)
        assertEquals(3, vm.tracking.value?.currentIndex)

        s.sim.done("bk-1", "occ-1")
        vm.load()
        runCurrent()
        val done = assertNotNull(vm.tracking.value)
        assertFalse(done.followable)
        assertEquals(done.steps.lastIndex, done.currentIndex)
    }

    @Test
    fun anEventForAnotherBookingIsIgnored() = runTest {
        val s = booked()
        val live = MutableSharedFlow<LiveChange>()
        VisitTrackingViewModel("bk-1", s.api, live)
        runCurrent()
        val calls = s.api.trackingCalls
        live.emit(LiveChange.Booking("bk-2"))
        runCurrent()
        assertEquals(calls, s.api.trackingCalls)
        live.emit(LiveChange.Booking("bk-1"))
        runCurrent()
        assertEquals(calls + 1, s.api.trackingCalls)
    }
}
