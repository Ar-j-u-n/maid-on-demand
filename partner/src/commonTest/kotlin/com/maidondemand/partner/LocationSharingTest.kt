package com.maidondemand.partner

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.VisitChangesApi
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.changes.VisitProgress
import com.maidondemand.partner.location.Position
import com.maidondemand.partner.location.PositionFix
import com.maidondemand.partner.location.PositionSource
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/**
 * The professional's position goes to the customer only while they're on their way and the page is open; it stops at
 * "I've arrived", and a refused permission leaves the visit working without a map.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocationSharingTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    /** The server's side of the trip: "On my way", "I've arrived", and points taken only in between. */
    private class TripServer : VisitChangesApi {
        var changes = BookingChanges.NONE
        val calls = mutableListOf<String>()

        val points: Int get() = calls.count { it.startsWith("location") }

        override suspend fun changes(bookingId: String) = changes

        /** What came with each step: the reading, or null. */
        val readings = mutableListOf<LocationReading?>()

        override suspend fun onTheWay(bookingId: String, visitId: String, at: LocationReading?) =
            step(visitId, ProgressStep.ON_THE_WAY).also { readings += at }

        override suspend fun arrived(bookingId: String, visitId: String, at: LocationReading?) =
            step(visitId, ProgressStep.ARRIVED).also { readings += at }

        fun step(visitId: String, step: ProgressStep): BookingChanges {
            calls += "${step.name} $visitId"
            changes = changes.copy(progress = listOf(VisitProgress(visitId, step, step.name)))
            return changes
        }

        override suspend fun sendLocation(bookingId: String, visitId: String, lat: Double, lng: Double, accuracyMeters: Double?,
                                          mocked: Boolean) {
            calls += "location $visitId" + if (mocked) " mocked" else ""
            if (changes.progressOf(visitId)?.step != ProgressStep.ON_THE_WAY) {
                throw ApiError.Invalid("not_on_the_way", "Your location is shared only between On my way and I've arrived.")
            }
        }

        override suspend fun acceptExtension(bookingId: String, extensionId: String) = changes
        override suspend fun declineExtension(bookingId: String, extensionId: String) = changes
    }

    /** The phone: [granted] now, and whether the system prompt would grant it ([grantOnAsk]). */
    private class Phone(var granted: Boolean = false, private val grantOnAsk: Boolean = true) : PositionSource {
        var asked = 0
        var fix: PositionFix = PositionFix.Found(Position(12.97, 77.64, 8.0))

        override fun allowed() = granted
        override suspend fun ask(): Boolean {
            asked++
            if (grantOnAsk) granted = true
            return granted
        }
        override suspend fun current(): PositionFix = if (granted) fix else PositionFix.Denied
    }

    private fun TestScope.open(server: TripServer, phone: PositionSource): VisitChangesViewModel {
        val vm = VisitChangesViewModel(server, "bk-1", positions = phone)
        vm.shown("occ-1")
        runCurrent()
        return vm
    }

    /** Lets [seconds] pass, running whatever falls due. */
    private fun TestScope.wait(seconds: Int) {
        advanceTimeBy(seconds.seconds)
        runCurrent()
    }

    @Test
    fun nothingIsSentBeforeOnMyWay() = runTest(dispatcher) {
        val server = TripServer()
        val vm = open(server, Phone(granted = true))

        wait(60)

        assertEquals(0, server.points)
        assertEquals(LocationShare.NONE, vm.state.value.location)
        vm.viewModelScopeCancel()
    }

    @Test
    fun onTheWayItIsSentEvery15SecondsUntilArrived() = runTest(dispatcher) {
        val server = TripServer()
        val vm = open(server, Phone(granted = true))

        vm.onTheWay("occ-1")
        runCurrent()
        assertEquals(1, server.points) // at once, so the map shows straight away
        assertEquals(LocationShare.SHARING, vm.state.value.location)

        wait(15)
        assertEquals(2, server.points)
        wait(15)
        assertEquals(3, server.points)

        vm.arrived("occ-1")
        runCurrent()
        wait(60)
        assertEquals(3, server.points)
        assertEquals(LocationShare.NONE, vm.state.value.location)
        assertEquals("ARRIVED occ-1", server.calls.last())
        vm.viewModelScopeCancel()
    }

    @Test
    fun stepsAndPointsCarryWhetherThePhoneSaysTheLocationIsSimulated() = runTest(dispatcher) {
        val server = TripServer()
        val phone = Phone(granted = true).apply { fix = PositionFix.Found(Position(12.97, 77.64, 8.0, mocked = true)) }
        val vm = open(server, phone)

        vm.onTheWay("occ-1")
        runCurrent()
        vm.arrived("occ-1")
        runCurrent()

        val simulated = LocationReading(12.97, 77.64, 8.0, mocked = true)
        assertEquals(listOf<LocationReading?>(simulated, simulated), server.readings)
        assertTrue("location occ-1 mocked" in server.calls)
        vm.viewModelScopeCancel()
    }

    @Test
    fun arrivingAsksForLocationOnceAndGoesWithoutItWhenRefused() = runTest(dispatcher) {
        val server = TripServer()
        val phone = Phone(granted = false, grantOnAsk = false)
        val vm = open(server, phone)

        vm.arrived("occ-1")
        runCurrent()

        assertEquals(1, phone.asked)
        assertEquals(listOf<LocationReading?>(null), server.readings)
        assertEquals("ARRIVED occ-1", server.calls.last())
        vm.viewModelScopeCancel()
    }

    @Test
    fun leavingThePageStopsIt() = runTest(dispatcher) {
        val server = TripServer()
        val vm = open(server, Phone(granted = true))
        vm.onTheWay("occ-1")
        runCurrent()

        vm.shown(null)
        wait(60)

        assertEquals(1, server.points)
        vm.viewModelScopeCancel()
    }

    @Test
    fun whenTheServerSaysTheTripIsOverItStops() = runTest(dispatcher) {
        val server = TripServer()
        val vm = open(server, Phone(granted = true))
        vm.onTheWay("occ-1")
        runCurrent()

        // "I've arrived" from another phone: this one still thinks it's on the way until the server refuses a point.
        server.changes = server.changes.copy(progress = listOf(VisitProgress("occ-1", ProgressStep.ARRIVED, "Arrived")))
        wait(15)
        wait(60)

        assertEquals(2, server.points)
        assertEquals(LocationShare.NONE, vm.state.value.location)
        assertNull(vm.state.value.error) // the trip moved on; nothing went wrong
        vm.viewModelScopeCancel()
    }

    @Test
    fun onMyWaySaysWhyBeforeThePhoneAsks() = runTest(dispatcher) {
        val server = TripServer()
        val phone = Phone(granted = false)
        val vm = open(server, phone)

        vm.onTheWay("occ-1")
        runCurrent()
        assertEquals("occ-1", vm.state.value.explainLocationFor)
        assertEquals(emptyList(), server.calls) // not on the way until they answer

        vm.answerLocation("occ-1", share = true)
        runCurrent()
        assertEquals(1, phone.asked)
        assertNull(vm.state.value.explainLocationFor)
        assertEquals(listOf("ON_THE_WAY occ-1", "location occ-1"), server.calls)
        assertEquals(LocationShare.SHARING, vm.state.value.location)
        vm.viewModelScopeCancel()
    }

    @Test
    fun aRefusedPermissionKeepsTheVisitGoingWithoutAMap() = runTest(dispatcher) {
        val server = TripServer()
        val phone = Phone(granted = false, grantOnAsk = false)
        val vm = open(server, phone)

        vm.onTheWay("occ-1")
        runCurrent()
        vm.answerLocation("occ-1", share = true)
        runCurrent()
        wait(60)

        assertEquals(listOf("ON_THE_WAY occ-1"), server.calls)
        assertEquals(LocationShare.NOT_SHARED, vm.state.value.location)
        assertEquals("The customer knows you're on your way.", vm.state.value.done)

        vm.arrived("occ-1")
        runCurrent()
        assertEquals(listOf("ON_THE_WAY occ-1", "ARRIVED occ-1"), server.calls)
        assertEquals(LocationShare.NONE, vm.state.value.location)
        vm.viewModelScopeCancel()
    }

    @Test
    fun notNowSetsOffWithoutAskingThePhone() = runTest(dispatcher) {
        val server = TripServer()
        val phone = Phone(granted = false)
        val vm = open(server, phone)

        vm.onTheWay("occ-1")
        runCurrent()
        vm.answerLocation("occ-1", share = false)
        runCurrent()

        assertEquals(0, phone.asked)
        assertEquals(listOf("ON_THE_WAY occ-1"), server.calls)
        assertEquals(LocationShare.NOT_SHARED, vm.state.value.location)
        vm.viewModelScopeCancel()
    }

    @Test
    fun swipingTheQuestionAwayDoesntSetOff() = runTest(dispatcher) {
        val server = TripServer()
        val vm = open(server, Phone(granted = false))

        vm.onTheWay("occ-1")
        runCurrent()
        vm.cancelLocationQuestion()
        runCurrent()

        assertNull(vm.state.value.explainLocationFor)
        assertEquals(emptyList(), server.calls)
        vm.viewModelScopeCancel()
    }

    @Test
    fun withoutLocationOnThePhoneTheTripStillWorks() = runTest(dispatcher) {
        val server = TripServer()
        val vm = open(server, PositionSource.Unavailable)

        vm.onTheWay("occ-1")
        runCurrent()

        assertNull(vm.state.value.explainLocationFor) // nothing to ask for
        assertEquals(listOf("ON_THE_WAY occ-1"), server.calls)
        assertEquals(LocationShare.NOT_SHARED, vm.state.value.location)
        vm.viewModelScopeCancel()
    }

    @Test
    fun aMissedFixIsTriedAgainAtTheNextTick() = runTest(dispatcher) {
        val server = TripServer()
        val phone = Phone(granted = true).apply { fix = PositionFix.Failed }
        val vm = open(server, phone)
        vm.onTheWay("occ-1")
        runCurrent()
        assertEquals(0, server.points)

        phone.fix = PositionFix.Found(Position(12.98, 77.65))
        wait(15)

        assertEquals(1, server.points)
        vm.viewModelScopeCancel()
    }
}

private fun androidx.lifecycle.ViewModel.viewModelScopeCancel() {
    androidx.lifecycle.ViewModelStore().apply { put("vm", this@viewModelScopeCancel) }.clear()
}
