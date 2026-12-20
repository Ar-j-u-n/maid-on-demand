package com.maidondemand.app

import androidx.lifecycle.SavedStateHandle
import com.maidondemand.app.feature.help.BookingHelpViewModel
import com.maidondemand.app.feature.help.HelpViewModel
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.SupportKind
import com.maidondemand.core.ui.Load
import com.maidondemand.core.util.RandomIdGenerator
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Help and reporting a problem: what the customer sees, and that a report is never filed twice. */
class SupportFlowsTest : ViewModelTest() {

    private val tooShort = "too short"
    private val badClaim = "bad claim"

    private fun booking(api: FakeSupportApi, saved: SavedStateHandle = SavedStateHandle()) =
        BookingHelpViewModel("bk-1", api, RandomIdGenerator(Random(3)), saved)

    @Test
    fun `Help shows the questions even when the customer's own part fails`() = runTest {
        val api = FakeSupportApi().apply { mineFails = ApiError.Server(503) }
        val vm = HelpViewModel(api)
        advanceUntilIdle()
        assertEquals("Booking", vm.state.value.topics.valueOrNull?.single()?.title)
        assertIs<Load.Failed>(vm.state.value.mine)

        api.mineFails = null
        vm.load()
        advanceUntilIdle()
        assertEquals("Home cleaning", vm.state.value.mine.valueOrNull?.recent?.single()?.title)
    }

    @Test
    fun `an instant report is refunded at once - sent once on a double tap - and closes that kind of report`() = runTest {
        val api = FakeSupportApi()
        val vm = booking(api)
        advanceUntilIdle()
        assertTrue(vm.state.value.canReport)
        vm.choose()
        assertTrue(vm.state.value.choosing)
        val visit = vm.state.value.support.valueOrNull!!.visits.single()
        vm.start(visit, SupportKind.NO_SHOW)
        assertEquals(false, vm.state.value.choosing)
        vm.refundTo(RefundTo.BALANCE)

        vm.send(tooShort, badClaim)
        vm.send(tooShort, badClaim)
        advanceUntilIdle()

        assertEquals(1, api.cases.size)
        assertEquals(1, api.keys.size)
        assertEquals(RefundTo.BALANCE, api.lastRefundTo())
        val sent = assertNotNull(vm.state.value.sent)
        assertEquals(CaseStatus.RESOLVED, sent.status)
        assertNull(vm.state.value.draft)
        // Reloaded: the case is on the booking, and only damage can still be reported about the visit.
        assertEquals(1, vm.state.value.support.valueOrNull?.cases?.size)
        assertEquals(listOf(SupportKind.DAMAGE), vm.state.value.support.valueOrNull?.visits?.single()?.options)
    }

    @Test
    fun `a description and a damage claim are checked before anything is sent`() = runTest {
        val api = FakeSupportApi()
        val vm = booking(api)
        advanceUntilIdle()
        val visit = vm.state.value.support.valueOrNull!!.visits.single()

        vm.start(visit, SupportKind.QUALITY)
        vm.describe("bad")
        vm.send(tooShort, badClaim)
        assertEquals(tooShort, vm.state.value.fieldErrors["description"])
        vm.describe("The kitchen was not cleaned at all")
        assertTrue(vm.state.value.fieldErrors.isEmpty())

        vm.close()
        vm.start(visit, SupportKind.DAMAGE)
        vm.describe("A glass vase was broken")
        vm.claim("7000") // over the ₹6,000 cover
        vm.send(tooShort, badClaim)
        assertEquals(badClaim, vm.state.value.fieldErrors["claimAmount"])
        vm.claim("₹ 2,5a00") // digits only
        assertEquals("2500", vm.state.value.claim)
        advanceUntilIdle()
        assertTrue(api.sent.isEmpty())

        vm.send(tooShort, badClaim)
        advanceUntilIdle()
        assertEquals(2500, api.sent.single().claimRupees)
        assertEquals(CaseStatus.OPEN, vm.state.value.sent?.status)
    }

    @Test
    fun `a lost answer is sent again with the same key - even after process death - and a refusal gets a new key`() = runTest {
        val api = FakeSupportApi().apply { loseNextAnswer = true }
        val saved = SavedStateHandle()
        val vm = booking(api, saved)
        advanceUntilIdle()
        val visit = vm.state.value.support.valueOrNull!!.visits.single()
        vm.start(visit, SupportKind.QUALITY)
        vm.describe("The bathroom was left dirty")
        vm.send(tooShort, badClaim)
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)
        assertNotNull(vm.state.value.draft)

        // The app is killed and comes back: the same report goes with the same key, and the server returns the same case.
        val again = booking(api, saved.afterProcessDeath())
        advanceUntilIdle()
        again.start(visit, SupportKind.QUALITY)
        again.describe("The bathroom was left dirty")
        again.send(tooShort, badClaim)
        advanceUntilIdle()
        assertEquals(1, api.cases.size)
        assertEquals(api.keys[0], api.keys[1])
        assertEquals("case-1", again.state.value.sent?.id)

        // A refusal is final: the description error shows under the field, and the next attempt has a new key.
        val third = booking(api, saved)
        advanceUntilIdle()
        third.start(visit, SupportKind.DAMAGE)
        third.describe("The mirror was cracked")
        third.claim("900")
        api.failNext = ApiError.Invalid("description", "Say what was damaged.")
        third.send(tooShort, badClaim)
        advanceUntilIdle()
        assertEquals("Say what was damaged.", third.state.value.fieldErrors["description"])
        assertNull(third.state.value.error)
        third.send(tooShort, badClaim)
        advanceUntilIdle()
        assertEquals(4, api.keys.size)
        assertTrue(api.keys[2] != api.keys[3])
        assertEquals(2, api.cases.size)
    }

    @Test
    fun `a key kept for one report is not reused for a different one`() = runTest {
        val api = FakeSupportApi().apply { failNext = ApiError.Timeout() }
        val saved = SavedStateHandle()
        val vm = booking(api, saved)
        advanceUntilIdle()
        val visit = vm.state.value.support.valueOrNull!!.visits.single()
        vm.start(visit, SupportKind.NOT_FINISHED)
        vm.describe("The balcony was not swept")
        vm.send(tooShort, badClaim)
        advanceUntilIdle()

        vm.close()
        vm.start(visit, SupportKind.DIFFERENT_WORK)
        vm.describe("Cooking was done instead of cleaning")
        vm.send(tooShort, badClaim)
        advanceUntilIdle()
        assertEquals(2, api.keys.size)
        assertTrue(api.keys[0] != api.keys[1])
        assertEquals(SupportKind.DIFFERENT_WORK, api.cases.single().kind)
    }
}
