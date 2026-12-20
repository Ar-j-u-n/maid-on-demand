package com.maidondemand.app

import androidx.lifecycle.SavedStateHandle
import com.maidondemand.app.feature.bookings.BookingChangesViewModel
import com.maidondemand.app.feature.bookings.ChangeDone
import com.maidondemand.app.feature.bookings.ChangeSheet
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.BookingChangesApi
import com.maidondemand.core.changes.ChangeTimes
import com.maidondemand.core.changes.ExtensionOption
import com.maidondemand.core.changes.ExtensionRequest
import com.maidondemand.core.changes.ExtensionState
import com.maidondemand.core.changes.ExtensionStatus
import com.maidondemand.core.changes.LiveVisit
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.RecoveryChoice
import com.maidondemand.core.changes.RecoveryOption
import com.maidondemand.core.changes.RecoveryState
import com.maidondemand.core.changes.RescheduleQuote
import com.maidondemand.core.changes.RescheduleState
import com.maidondemand.core.changes.VisitProgress
import com.maidondemand.core.changes.VisitTracking
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.store.SlotDay
import com.maidondemand.core.store.SlotPeriod
import com.maidondemand.core.store.StoreSlot
import com.maidondemand.core.ui.Load
import com.maidondemand.core.util.IdGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Moving a visit, more time and the choice after a visit we couldn't serve, against a scripted server. */
class BookingChangesViewModelTest : ViewModelTest() {

    private val twoPm = "2027-01-05T08:30:00Z"
    private val fourPm = "2027-01-05T10:30:00Z"

    private class CountingIds : IdGenerator {
        var n = 0
        override fun idempotencyKey(): String = "key-${++n}"
        override fun bookingId(): String = "bk-${++n}"
        override fun paymentId(): String = "pay-${++n}"
    }

    /** What the server would answer; [failures] are thrown by the next writes, in order. */
    private inner class FakeChanges : BookingChangesApi {
        var changes = BookingChanges(reschedule = RescheduleState("occ-1", allowed = true))
        var quote = RescheduleQuote(twoPm, "Tue 5 Jan, 2:00 PM", 30_000, 0, "Same price", payNeeded = false, sameProfessional = true)
        val failures = ArrayDeque<ApiError>()
        val writes = mutableListOf<String>()
        var reads = 0

        override suspend fun changes(bookingId: String) = changes.also { reads++ }

        override suspend fun rescheduleTimes(bookingId: String, visitId: String) = times()

        override suspend fun rescheduleQuote(bookingId: String, visitId: String, start: String) = quote.copy(start = start)

        override suspend fun reschedule(bookingId: String, visitId: String, start: String, method: PaymentMethod?, key: String): Booking {
            write("move $visitId $start ${method ?: "-"} $key")
            return BOOKING
        }

        override suspend fun requestExtension(bookingId: String, visitId: String, minutes: Int, method: PaymentMethod, key: String): BookingChanges {
            write("more $visitId $minutes $method $key")
            changes = changes.copy(extension = changes.extension!!.copy(allowed = false,
                latest = ExtensionRequest("ext-1", minutes, 10_395, ExtensionStatus.PENDING, null, "Asked")))
            return changes
        }

        override suspend fun recoveryTimes(bookingId: String) = times()

        override suspend fun chooseRecovery(bookingId: String, choice: RecoveryChoice, start: String?): BookingChanges {
            write("choose $choice ${start ?: "-"}")
            changes = changes.copy(recovery = changes.recovery!!.copy(chosen = choice, choices = emptyList()))
            return changes
        }

        // Following a visit isn't part of these screens: nothing is live.
        override suspend fun liveVisit(): LiveVisit? = null

        override suspend fun tracking(bookingId: String, visitId: String?): VisitTracking =
            throw ApiError.NotFound("Booking")

        private fun write(call: String) {
            writes += call
            failures.removeFirstOrNull()?.let { throw it }
        }

        private fun times() = ChangeTimes(
            listOf(SlotDay("2027-01-05", "Tomorrow", listOf(SlotPeriod("afternoon", "Afternoon",
                listOf(StoreSlot(twoPm, "2:00 PM"), StoreSlot(fourPm, "4:00 PM")))))),
        )
    }

    private val recovery = RecoveryState(
        id = "rc-1", title = "We had to cancel your visit", message = "Your ₹300 is safe.", amountPaise = 30_000,
        chooseBy = null,
        choices = RecoveryChoice.entries.map { RecoveryOption(it, it.name, "") },
    )

    private val api = FakeChanges()
    private val ids = CountingIds()

    private fun vm(saved: SavedStateHandle = SavedStateHandle(), live: MutableSharedFlow<LiveChange> = MutableSharedFlow()) =
        BookingChangesViewModel("bk-1", api, ids, saved, live)

    @Test
    fun movingToAFreeTimeAtTheSamePriceSendsNoPayment() = runTest {
        val vm = vm()
        advanceUntilIdle()

        vm.openMove()
        advanceUntilIdle()
        assertEquals(ChangeSheet.MOVE, vm.state.value.sheet)
        assertEquals(2, vm.state.value.times!!.valueOrNull!!.days.single().periods.single().slots.size)

        vm.pickTime(twoPm)
        advanceUntilIdle()
        assertEquals("Same price", vm.state.value.quote!!.valueOrNull!!.differenceLabel)

        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf("move occ-1 $twoPm - key-1"), api.writes)
        assertNull(vm.state.value.sheet)
        assertEquals(ChangeDone.MOVED, vm.state.value.done)
        assertEquals(1, vm.state.value.revision)
    }

    @Test
    fun aDearerTimeIsPaidWithTheChosenMethod() = runTest {
        api.quote = api.quote.copy(differencePaise = 2_000, differenceLabel = "₹20 more", payNeeded = true)
        val vm = vm()
        advanceUntilIdle()
        vm.openMove()
        advanceUntilIdle()
        vm.pickTime(fourPm)
        advanceUntilIdle()
        vm.chooseMethod(PaymentMethod.CARD)

        vm.confirm()
        vm.confirm() // a double tap sends once
        advanceUntilIdle()

        assertEquals(listOf("move occ-1 $fourPm CARD key-1"), api.writes)
    }

    @Test
    fun noAnswerKeepsTheKeyLocksTheChoiceAndTryAgainResendsTheSameRequest() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.openMove()
        advanceUntilIdle()
        vm.pickTime(twoPm)
        advanceUntilIdle()
        api.failures += ApiError.Timeout()

        vm.confirm()
        advanceUntilIdle()
        assertTrue(vm.state.value.inDoubt)
        assertEquals(ChangeSheet.MOVE, vm.state.value.sheet)

        vm.pickTime(fourPm) // locked while in doubt
        vm.chooseMethod(PaymentMethod.CARD)
        assertEquals(twoPm, vm.state.value.picked)
        assertEquals(PaymentMethod.UPI, vm.state.value.method)

        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf("move occ-1 $twoPm - key-1", "move occ-1 $twoPm - key-1"), api.writes)
        assertFalse(vm.state.value.inDoubt)
        assertEquals(ChangeDone.MOVED, vm.state.value.done)
    }

    @Test
    fun afterProcessDeathTheSameRequestIsResentWithTheSameKey() = runTest {
        val saved = SavedStateHandle()
        val first = vm(saved)
        advanceUntilIdle()
        first.openMove()
        advanceUntilIdle()
        first.pickTime(twoPm)
        advanceUntilIdle()
        api.failures += ApiError.Server(503)
        first.confirm()
        advanceUntilIdle()

        val restored = saved.afterProcessDeath()
        val second = vm(restored)
        advanceUntilIdle()

        assertEquals(listOf("move occ-1 $twoPm - key-1", "move occ-1 $twoPm - key-1"), api.writes)
        assertEquals(ChangeDone.MOVED, second.state.value.done)
        // Done: nothing is resent on the next start.
        vm(restored.afterProcessDeath())
        advanceUntilIdle()
        assertEquals(2, api.writes.size)
    }

    @Test
    fun aRefusalDropsTheKeySoTheNextTryIsANewRequest() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.openMove()
        advanceUntilIdle()
        vm.pickTime(twoPm)
        advanceUntilIdle()
        api.failures += ApiError.Invalid("reschedule_closed", "Visits can be moved until 2 hours before they start.")

        vm.confirm()
        advanceUntilIdle()
        assertEquals("Visits can be moved until 2 hours before they start.", vm.state.value.error)
        assertFalse(vm.state.value.inDoubt)

        vm.confirm()
        advanceUntilIdle()
        assertEquals(listOf("move occ-1 $twoPm - key-1", "move occ-1 $twoPm - key-2"), api.writes)
    }

    @Test
    fun aTimeJustTakenIsUnpickedAndTheTimesReload() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.openMove()
        advanceUntilIdle()
        vm.pickTime(twoPm)
        advanceUntilIdle()
        api.failures += ApiError.SlotUnavailable()

        vm.confirm()
        advanceUntilIdle()

        assertNull(vm.state.value.picked)
        assertEquals(ChangeSheet.MOVE, vm.state.value.sheet)
        assertTrue(vm.state.value.times is Load.Ready)
    }

    @Test
    fun aVisitThatCantBeMovedOpensNothing() = runTest {
        api.changes = BookingChanges(reschedule = RescheduleState("occ-1", allowed = false, reason = "Too late"))
        val vm = vm()
        advanceUntilIdle()

        vm.openMove()

        assertNull(vm.state.value.sheet)
    }

    @Test
    fun moreTimeIsPaidForWithItsOwnKey() = runTest {
        api.changes = BookingChanges(extension = ExtensionState("occ-1", allowed = true,
            options = listOf(ExtensionOption(30, 10_395, "30 min more"), ExtensionOption(60, 20_790, "1 hour more"))))
        val vm = vm()
        advanceUntilIdle()

        vm.openMoreTime()
        assertEquals(30, vm.state.value.minutes)
        vm.pickMinutes(60)
        vm.chooseMethod(PaymentMethod.BALANCE)
        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf("more occ-1 60 BALANCE key-1"), api.writes)
        assertEquals(ChangeDone.MORE_TIME_ASKED, vm.state.value.done)
        assertEquals(ExtensionStatus.PENDING, vm.state.value.ready!!.extension!!.pending!!.status)
        assertEquals(0, vm.state.value.revision) // the visit itself changes only when the professional says yes
    }

    @Test
    fun aDeclinedPaymentForMoreTimeSaysSoAndChargesNothingTwice() = runTest {
        api.changes = BookingChanges(extension = ExtensionState("occ-1", allowed = true, options = listOf(ExtensionOption(30, 10_395, "30 min"))))
        val vm = vm()
        advanceUntilIdle()
        vm.openMoreTime()
        api.failures += ApiError.PaymentDeclined("Your bank declined the payment.")

        vm.confirm()
        advanceUntilIdle()
        assertEquals("Your bank declined the payment.", vm.state.value.error)
        vm.chooseMethod(PaymentMethod.CARD)
        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf("more occ-1 30 UPI key-1", "more occ-1 30 CARD key-2"), api.writes)
    }

    @Test
    fun moneyOrARefundIsChosenAndTheBookingReloads() = runTest {
        api.changes = BookingChanges(recovery = recovery)
        val vm = vm()
        advanceUntilIdle()

        vm.choose(RecoveryChoice.CREDITS)
        advanceUntilIdle()

        assertEquals(listOf("choose CREDITS -"), api.writes)
        assertEquals(ChangeDone.CREDITED, vm.state.value.done)
        assertFalse(vm.state.value.ready!!.recovery!!.open)
        assertEquals(1, vm.state.value.revision)
    }

    @Test
    fun aNewTimeIsPickedFromTheTimesOnOffer() = runTest {
        api.changes = BookingChanges(recovery = recovery)
        val vm = vm()
        advanceUntilIdle()

        vm.choose(RecoveryChoice.NEW_TIME)
        advanceUntilIdle()
        assertEquals(ChangeSheet.NEW_TIME, vm.state.value.sheet)
        vm.pickTime(fourPm)
        assertNull(vm.state.value.quote) // no price to check: it's paid from what was paid
        vm.confirm()
        advanceUntilIdle()

        assertEquals(listOf("choose NEW_TIME $fourPm"), api.writes)
        assertEquals(ChangeDone.REBOOKED, vm.state.value.done)
        assertNull(vm.state.value.sheet)
    }

    @Test
    fun theProfessionalOnTheWayShowsWhenTheServerSaysSo() = runTest {
        val live = MutableSharedFlow<LiveChange>()
        val vm = vm(live = live)
        advanceUntilIdle()
        assertTrue(vm.state.value.ready!!.progress.isEmpty())

        api.changes = api.changes.copy(progress = listOf(VisitProgress("occ-1", ProgressStep.ON_THE_WAY, "On the way")))
        live.emit(LiveChange.Booking("someone-elses"))
        advanceUntilIdle()
        assertNotEquals(ProgressStep.ON_THE_WAY, vm.state.value.ready!!.progressOf("occ-1")?.step)
        live.emit(LiveChange.Booking("bk-1"))
        advanceUntilIdle()

        assertEquals(ProgressStep.ON_THE_WAY, vm.state.value.ready!!.progressOf("occ-1")!!.step)
    }

    private companion object {
        val BOOKING = Booking(
            id = "bk-1", customerId = "cust-1", professionalId = "pro-asha", professionalName = "Asha Nair", area = "Indiranagar",
            service = ServiceType.CLEANING, startAt = kotlin.time.Instant.parse("2027-01-05T08:30:00Z"), pricePaise = 30_000,
            customer = DETAILS, status = BookingStatus.CONFIRMED, createdAt = MONDAY_9AM, holdExpiresAt = MONDAY_9AM,
        )
    }
}
