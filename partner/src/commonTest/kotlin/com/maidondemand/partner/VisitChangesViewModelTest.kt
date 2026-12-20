package com.maidondemand.partner

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.ExtensionRequest
import com.maidondemand.core.changes.ExtensionState
import com.maidondemand.core.changes.ExtensionStatus
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.VisitChangesApi
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.changes.VisitProgress
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.ui.Load
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/** The professional's "On my way", "I've arrived" and their answer to a request for more time. */
class VisitChangesViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    /** Answers as the server would, one step at a time; [refusal] makes the next write fail. */
    private class FakeVisitChanges : VisitChangesApi {
        var changes = BookingChanges.NONE
        var refusal: ApiError? = null
        val calls = mutableListOf<String>()

        override suspend fun changes(bookingId: String) = changes.also { calls += "changes" }

        override suspend fun onTheWay(bookingId: String, visitId: String, at: LocationReading?) = write("on-the-way $visitId") {
            changes.copy(progress = listOf(VisitProgress(visitId, ProgressStep.ON_THE_WAY, "On the way")))
        }

        override suspend fun arrived(bookingId: String, visitId: String, at: LocationReading?) = write("arrived $visitId") {
            changes.copy(progress = listOf(VisitProgress(visitId, ProgressStep.ARRIVED, "Arrived")))
        }

        /** Taken only while on the way, as the server does; refused with `not_on_the_way` otherwise. */
        override suspend fun sendLocation(bookingId: String, visitId: String, lat: Double, lng: Double,
                                          accuracyMeters: Double?, mocked: Boolean) {
            calls += "location $visitId"
            if (changes.progressOf(visitId)?.step != ProgressStep.ON_THE_WAY) {
                throw ApiError.Invalid("not_on_the_way", "Your location is shared only between On my way and I've arrived.")
            }
        }

        override suspend fun acceptExtension(bookingId: String, extensionId: String) = write("accept $extensionId") {
            answered(ExtensionStatus.ACCEPTED)
        }

        override suspend fun declineExtension(bookingId: String, extensionId: String) = write("decline $extensionId") {
            answered(ExtensionStatus.DECLINED)
        }

        private fun answered(status: ExtensionStatus) =
            changes.copy(extension = changes.extension!!.copy(latest = changes.extension!!.latest!!.copy(status = status)))

        private fun write(call: String, next: () -> BookingChanges): BookingChanges {
            calls += call
            refusal?.let { refusal = null; throw it }
            changes = next()
            return changes
        }
    }

    private val asking = BookingChanges(
        extension = ExtensionState(
            visitId = "occ-1", allowed = false,
            latest = ExtensionRequest("ext-1", 30, 10_395, ExtensionStatus.PENDING, null, "30 min more asked for."),
        ),
    )

    @Test
    fun onMyWayThenArrivedTellTheCustomer() = runTest(dispatcher) {
        val api = FakeVisitChanges()
        val vm = VisitChangesViewModel(api, "bk-1")
        advanceUntilIdle()

        vm.onTheWay("occ-1")
        advanceUntilIdle()
        assertEquals(ProgressStep.ON_THE_WAY, vm.state.value.changes.valueOrNull!!.progressOf("occ-1")!!.step)
        assertEquals("The customer knows you're on your way.", vm.state.value.done)

        vm.arrived("occ-1")
        advanceUntilIdle()
        assertEquals(ProgressStep.ARRIVED, vm.state.value.changes.valueOrNull!!.progressOf("occ-1")!!.step)
        assertEquals(listOf("changes", "on-the-way occ-1", "arrived occ-1"), api.calls)
        assertEquals(0, vm.state.value.revision)
        vm.viewModelScopeCancel()
    }

    @Test
    fun aDoubleTapSendsOnce() = runTest(dispatcher) {
        val api = FakeVisitChanges()
        val vm = VisitChangesViewModel(api, "bk-1")
        advanceUntilIdle()

        vm.onTheWay("occ-1")
        vm.onTheWay("occ-1")
        advanceUntilIdle()

        assertEquals(1, api.calls.count { it.startsWith("on-the-way") })
        vm.viewModelScopeCancel()
    }

    @Test
    fun tooEarlyIsShownInTheServersWordsAndNothingChanges() = runTest(dispatcher) {
        val api = FakeVisitChanges().apply { refusal = ApiError.Invalid("too_early", "You can say you're on your way from 7:00 AM.") }
        val vm = VisitChangesViewModel(api, "bk-1")
        advanceUntilIdle()

        vm.onTheWay("occ-1")
        advanceUntilIdle()

        assertEquals("You can say you're on your way from 7:00 AM.", vm.state.value.error)
        assertNull(vm.state.value.changes.valueOrNull!!.progressOf("occ-1"))
        vm.viewModelScopeCancel()
    }

    @Test
    fun acceptingMoreTimeAsksTheVisitToReload() = runTest(dispatcher) {
        val api = FakeVisitChanges().apply { changes = asking }
        val vm = VisitChangesViewModel(api, "bk-1")
        advanceUntilIdle()
        assertEquals("ext-1", vm.state.value.changes.valueOrNull!!.extension!!.pending!!.id)

        vm.acceptExtension("ext-1")
        advanceUntilIdle()

        assertNull(vm.state.value.changes.valueOrNull!!.extension!!.pending)
        assertEquals(1, vm.state.value.revision)
        assertEquals("The visit is longer now, and your payout includes it.", vm.state.value.done)
        vm.viewModelScopeCancel()
    }

    @Test
    fun decliningRefundsTheCustomerAndLeavesTheVisitAsItWas() = runTest(dispatcher) {
        val api = FakeVisitChanges().apply { changes = asking }
        val vm = VisitChangesViewModel(api, "bk-1")
        advanceUntilIdle()

        vm.declineExtension("ext-1")
        advanceUntilIdle()

        assertEquals(ExtensionStatus.DECLINED, vm.state.value.changes.valueOrNull!!.extension!!.latest!!.status)
        assertEquals(0, vm.state.value.revision)
        assertEquals(listOf("changes", "decline ext-1"), api.calls)
        vm.viewModelScopeCancel()
    }

    @Test
    fun aRequestForMoreTimeShowsUpWhenTheServerSaysSo() = runTest(dispatcher) {
        val api = FakeVisitChanges()
        val live = MutableSharedFlow<LiveChange>()
        val vm = VisitChangesViewModel(api, "bk-1", live)
        advanceUntilIdle()
        assertNull(vm.state.value.changes.valueOrNull!!.extension)

        api.changes = asking
        live.emit(LiveChange.Booking("bk-2")) // someone else's: ignored
        advanceUntilIdle()
        assertNull(vm.state.value.changes.valueOrNull!!.extension)
        live.emit(LiveChange.Booking("bk-1"))
        advanceUntilIdle()

        assertEquals("ext-1", vm.state.value.changes.valueOrNull!!.extension!!.pending!!.id)
        vm.viewModelScopeCancel()
    }

    @Test
    fun aFailedFirstLoadIsShownAndAFailedReloadKeepsWhatWasThere() = runTest(dispatcher) {
        val failing = object : VisitChangesApi by FakeVisitChanges() {
            var fail = true
            override suspend fun changes(bookingId: String): BookingChanges =
                if (fail) throw ApiError.Timeout() else BookingChanges.NONE
        }
        val vm = VisitChangesViewModel(failing, "bk-1")
        advanceUntilIdle()
        assertEquals(true, vm.state.value.changes is Load.Failed)

        failing.fail = false
        vm.load()
        advanceUntilIdle()
        failing.fail = true
        vm.load()
        advanceUntilIdle()
        assertEquals(true, vm.state.value.changes is Load.Ready)
        vm.viewModelScopeCancel()
    }
}

private fun androidx.lifecycle.ViewModel.viewModelScopeCancel() {
    androidx.lifecycle.ViewModelStore().apply { put("vm", this@viewModelScopeCancel) }.clear()
}
