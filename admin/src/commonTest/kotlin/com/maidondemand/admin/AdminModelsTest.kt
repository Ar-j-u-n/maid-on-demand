package com.maidondemand.admin

import com.maidondemand.core.admin.AccountState
import com.maidondemand.core.admin.PartnerStatus
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.ui.Load
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class AdminModelsTest {
    private val api = FakeAdminApi()

    @Test
    fun approvingAnApplicantListsThemAndSaysSo() = runTest {
        val model = PartnerModel(api, this, "pro-new")
        model.refresh(); advanceUntilIdle()
        model.open(PartnerSheet.Approve)
        model.confirm(); advanceUntilIdle()

        assertEquals(PartnerStatus.APPROVED, model.data.value.valueOrNull?.row?.status)
        assertEquals("Demo Applicant is approved and can take bookings now.", model.notice.value)
        assertFalse(model.sheet.value.open)
    }

    @Test
    fun rejectSuspendAndDeleteNeedAReasonBeforeAnythingIsSent() = runTest {
        val model = PartnerModel(api, this, "pro-asha")
        model.refresh(); advanceUntilIdle()
        for (kind in listOf(PartnerSheet.Reject, PartnerSheet.Suspend, PartnerSheet.Delete)) {
            model.open(kind)
            model.setReason("   ")
            model.confirm(); advanceUntilIdle()
            assertEquals("Say why: it goes in the activity log.", model.sheet.value.error)
            model.close()
        }
        assertTrue(api.calls.none { it.startsWith("status") || it.startsWith("delete") })

        model.open(PartnerSheet.Suspend)
        model.setReason("Missed three visits")
        model.confirm(); advanceUntilIdle()
        assertEquals("status(pro-asha,SUSPENDED,Missed three visits)", api.calls.last())
        assertEquals(PartnerStatus.SUSPENDED, model.data.value.valueOrNull?.row?.status)
    }

    @Test
    fun aRefusalStaysInTheOpenSheetSoTheAdminCanRetry() = runTest {
        val model = PartnerModel(api, this, "pro-asha")
        model.refresh(); advanceUntilIdle()
        model.open(PartnerSheet.Suspend)
        model.setReason("Test")
        api.refuseNext = "Cancel or reassign their upcoming jobs first"
        model.confirm(); advanceUntilIdle()

        assertTrue(model.sheet.value.open)
        assertFalse(model.sheet.value.busy)
        assertEquals("Cancel or reassign their upcoming jobs first", model.sheet.value.error)
        assertNull(model.notice.value)

        model.confirm(); advanceUntilIdle()
        assertFalse(model.sheet.value.open)
    }

    @Test
    fun editingChecksTheFormAndSendsTrimmedValues() = runTest {
        val model = PartnerModel(api, this, "pro-asha")
        model.refresh(); advanceUntilIdle()
        model.open(PartnerSheet.Edit)
        assertEquals("Asha Nair", model.form.value.name)

        model.editForm { it.copy(experience = "abc") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Years of experience is a number from 0 to 60.", model.sheet.value.error)

        model.editForm { it.copy(name = "  Asha N  ", experience = "7", languages = "Kannada, , English") }
        model.confirm(); advanceUntilIdle()
        assertTrue(api.calls.last().contains("name=Asha N,"))
        assertTrue(api.calls.last().contains("languages=[Kannada, English]"))
        assertEquals("Saved.", model.notice.value)
    }

    @Test
    fun theProfessionalsListFiltersAndWaitsForTypingToPause() = runTest {
        val model = PartnersModel(api, this, PartnerStatus.APPLIED)
        model.refresh(); advanceUntilIdle()
        assertEquals(listOf("pro-new"), model.data.value.valueOrNull?.map { it.maidId })

        model.setStatus(null); advanceUntilIdle()
        api.calls.clear()
        model.setQuery("k"); advanceTimeBy(100)
        model.setQuery("kor"); advanceTimeBy(100)
        model.setQuery("koram"); advanceUntilIdle()
        assertEquals(listOf("partners(null,koram)"), api.calls)
        assertEquals(listOf("Ravi Kumar"), model.data.value.valueOrNull?.map { it.name })
    }

    @Test
    fun addingBonusChecksTheAmountAndNoteThenShowsTheNewBalance() = runTest {
        val model = CustomerModel(api, this, "acc-1")
        model.refresh(); advanceUntilIdle()
        model.open(CustomerSheet.Adjust)

        model.editForm { it.copy(amount = "0") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Enter an amount from ₹1 to ₹10,000.", model.sheet.value.error)

        model.editForm { it.copy(amount = "100", bonus = true) }
        model.confirm(); advanceUntilIdle()
        assertEquals("Add a note: the customer sees it in their history.", model.sheet.value.error)

        model.setReason("Goodwill for a late visit")
        model.confirm(); advanceUntilIdle()
        assertEquals("adjust(100,true,Goodwill for a late visit)", api.calls.last())
        assertEquals("Added ₹100 to their bonus.", model.notice.value)
        assertEquals(10_000L, model.data.value.valueOrNull?.wallet?.bonusPaise)
    }

    @Test
    fun takingMoneyOffSendsANegativeAmount() = runTest {
        api.cashPaise = 50_000
        val model = CustomerModel(api, this, "acc-1")
        model.refresh(); advanceUntilIdle()
        model.open(CustomerSheet.Adjust)
        model.editForm { it.copy(amount = "200", debit = true) }
        model.setReason("Added twice by mistake")
        model.confirm(); advanceUntilIdle()
        assertEquals("adjust(-200,false,Added twice by mistake)", api.calls.last())
        assertEquals("Took ₹200 from their balance.", model.notice.value)
    }

    @Test
    fun suspendingThenReactivatingACustomer() = runTest {
        val model = CustomerModel(api, this, "acc-1")
        model.refresh(); advanceUntilIdle()
        model.open(CustomerSheet.Suspend)
        model.confirm(); advanceUntilIdle()
        assertEquals("Say why: it goes in the activity log.", model.sheet.value.error)

        model.setReason("Abusive to a professional")
        model.confirm(); advanceUntilIdle()
        assertEquals(AccountState.SUSPENDED, model.data.value.valueOrNull?.row?.state)

        model.open(CustomerSheet.Reactivate)
        model.confirm(); advanceUntilIdle()
        assertEquals("accountState(ACTIVE,null)", api.calls.last())
        assertEquals("Active again: they can sign in.", model.notice.value)
    }

    @Test
    fun reassignOffersOtherActiveProfessionalsForTheServiceSameAreaFirst() = runTest {
        val model = BookingModel(api, this, "bk-1")
        model.refresh(); advanceUntilIdle()
        model.open(BookingSheet.Reassign); advanceUntilIdle()

        // Not Asha (she has it), not Farida (cooking only), not the applicant; Indiranagar before Koramangala.
        assertEquals(listOf("pro-lakshmi", "pro-ravi"), (model.candidates.value as Load.Ready).value.map { it.maidId })

        model.setReason("Asha is unwell")
        model.confirm(); advanceUntilIdle()
        assertEquals("Pick who takes the booking.", model.sheet.value.error)

        model.choose("pro-lakshmi")
        model.confirm(); advanceUntilIdle()
        assertEquals("reassign(pro-lakshmi,Asha is unwell)", api.calls.last())
        assertEquals("Moved to Lakshmi Gowda, who has to accept it.", model.notice.value)
    }

    @Test
    fun cancellingSaysWhereTheRefundWent() = runTest {
        val model = BookingModel(api, this, "bk-1")
        model.refresh(); advanceUntilIdle()
        model.open(BookingSheet.Cancel)
        model.setReason("No professional free")
        model.setRefundToMoney(true)
        model.confirm(); advanceUntilIdle()
        assertEquals("cancel(No professional free,true)", api.calls.last())
        assertEquals(BookingStatus.CANCELLED, model.data.value.valueOrNull?.booking?.status)
        assertEquals("Cancelled. ₹449 is in the customer's Money now.", model.notice.value)

        val second = FakeAdminApi()
        val other = BookingModel(second, this, "bk-1")
        other.refresh(); advanceUntilIdle()
        other.open(BookingSheet.Cancel)
        other.setReason("Customer asked")
        other.confirm(); advanceUntilIdle()
        assertEquals("Cancelled. ₹449 goes back to the card or UPI they paid with.", other.notice.value)
    }

    @Test
    fun cancellingForTheCompanyNeedsAReasonAndRefundsNothingYet() = runTest {
        val model = BookingModel(api, this, "bk-1")
        model.refresh(); advanceUntilIdle()
        model.open(BookingSheet.CompanyCancel)

        model.confirm(); advanceUntilIdle()
        assertEquals("Say why: it goes in the booking's history.", model.sheet.value.error)
        assertTrue(api.calls.none { it.startsWith("companyCancel") })

        model.setReason("Heavy rain in the area")
        model.confirm(); advanceUntilIdle()

        assertEquals("companyCancel(Heavy rain in the area)", api.calls.last())
        assertEquals(BookingStatus.CANCELLED, model.data.value.valueOrNull?.booking?.status)
        assertEquals(null, model.data.value.valueOrNull?.booking?.refundPaise)
        assertEquals("Cancelled for the company. The customer chooses a new time, a refund or Money in their app.", model.notice.value)
    }

    @Test
    fun aNoteIsAddedToTheHistoryAndTheBoxEmpties() = runTest {
        val model = BookingModel(api, this, "bk-1")
        model.refresh(); advanceUntilIdle()
        model.setNote("  ")
        model.addNote(); advanceUntilIdle()
        assertTrue(api.calls.none { it.startsWith("note") })

        model.setNote("Customer asked for eco-friendly supplies")
        model.addNote(); advanceUntilIdle()
        assertEquals("", model.note.value)
        assertEquals("BOOKING_NOTE", model.data.value.valueOrNull?.history?.first()?.action)
    }
}
