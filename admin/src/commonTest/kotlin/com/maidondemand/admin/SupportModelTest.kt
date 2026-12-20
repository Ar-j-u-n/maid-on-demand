package com.maidondemand.admin

import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Settling customers' reports from the portal. */
@OptIn(ExperimentalCoroutinesApi::class)
class SupportModelTest {
    private val api = FakeAdminApi()

    @Test
    fun aComplaintIsRefundedInPartToMoneyAndLeavesTheOpenList() = runTest {
        val model = SupportModel(api, this)
        model.refresh(); advanceUntilIdle()
        assertEquals(2, model.data.value.valueOrNull?.size)

        model.open("case-1")
        assertEquals(CaseOutcome.REFUND, model.form.value.outcome) // the usual answer first
        model.edit { it.copy(amount = "₹200", refundTo = RefundTo.BALANCE, note = " Sorry about the kitchen ") }
        model.confirm(); advanceUntilIdle()

        assertEquals("support(case-1,REFUND,200,BALANCE,Sorry about the kitchen)", api.calls.last())
        assertFalse(model.sheet.value.open)
        assertEquals(listOf("case-2"), model.data.value.valueOrNull?.map { it.case.id })
        assertEquals("Report from Demo Customer settled. ₹200 refunded to Money.", model.notice.value)
    }

    @Test
    fun amountsAreCheckedAgainstWhatCanBeRefundedAndTheCoverLeft() = runTest {
        val model = SupportModel(api, this)
        model.refresh(); advanceUntilIdle()

        model.open("case-1")
        model.edit { it.copy(amount = "500") } // ₹499 was paid
        model.confirm(); advanceUntilIdle()
        assertEquals("At most ₹499 can be refunded.", model.sheet.value.error)
        model.edit { it.copy(outcome = CaseOutcome.CREDITS, amount = "") }
        assertEquals(null, model.sheet.value.error)
        model.confirm(); advanceUntilIdle()
        assertEquals("Enter the credits as a whole number.", model.sheet.value.error)
        model.close()

        model.open("case-2")
        assertEquals(CaseOutcome.DAMAGE_COVER, model.form.value.outcome)
        assertEquals(listOf(CaseOutcome.DAMAGE_COVER, CaseOutcome.CREDITS, CaseOutcome.NONE), DecisionForm.options(model.opened()!!))
        model.edit { it.copy(amount = "7000") }
        model.confirm(); advanceUntilIdle()
        assertEquals("At most ₹6,000 of cover is left.", model.sheet.value.error)
        model.edit { it.copy(outcome = CaseOutcome.REFUND) } // a refund doesn't settle damage
        model.confirm(); advanceUntilIdle()
        assertEquals("That can't settle this report: choose another way.", model.sheet.value.error)
        assertTrue(api.calls.none { it.startsWith("support(") })

        model.edit { it.copy(outcome = CaseOutcome.DAMAGE_COVER, amount = "") } // the claim, within the cover
        model.confirm(); advanceUntilIdle()
        assertEquals("support(case-2,DAMAGE_COVER,null,null,)", api.calls.last())
        assertEquals("Report from Demo Customer settled. ₹2,000 of damage cover paid into their Money.", model.notice.value)
    }

    @Test
    fun turningDownNeedsANoteAndARefusalKeepsTheSheetOpen() = runTest {
        val model = SupportModel(api, this, status = null)
        model.refresh(); advanceUntilIdle()
        model.open("case-1")
        model.edit { it.copy(outcome = CaseOutcome.NONE, note = "No") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Tell the customer why, in a sentence: they see this note.", model.sheet.value.error)

        model.edit { it.copy(note = "The photos show the kitchen was cleaned.") }
        api.refuseNext = "This report is already settled."
        model.confirm(); advanceUntilIdle()
        assertEquals("This report is already settled.", model.sheet.value.error)
        assertTrue(model.sheet.value.open)

        model.confirm(); advanceUntilIdle()
        assertFalse(model.sheet.value.open)
        val rejected = assertNotNull(model.data.value.valueOrNull?.first { it.case.id == "case-1" })
        assertEquals(CaseStatus.REJECTED, rejected.case.status) // still listed: the filter is "all"
    }

    @Test
    fun theStatusFilterAsksTheServerAgain() = runTest {
        val model = SupportModel(api, this)
        model.refresh(); advanceUntilIdle()
        model.setStatus(CaseStatus.RESOLVED); advanceUntilIdle()
        assertEquals(emptyList(), model.data.value.valueOrNull)
        assertEquals(CaseStatus.RESOLVED, model.status.value)
    }

    @Test
    fun theActivityLogNamesReportsAndDecisions() {
        val line = { action: String, detail: Map<String, String> ->
            com.maidondemand.core.admin.AuditLine(FakeAdminApi.NOW, "acc-admin", "ADMIN", action, "booking", "bk-1", detail)
        }
        assertEquals("Problem reported: Damage claim", Labels.action(line("SUPPORT_REPORTED", mapOf("kind" to "DAMAGE"))))
        assertEquals("Report settled: refund, ₹52.50", Labels.action(line("SUPPORT_SETTLED", mapOf("outcome" to "REFUND", "amount" to "52.50"))))
        assertEquals("Report settled: turned down", Labels.action(line("SUPPORT_SETTLED", mapOf("outcome" to "NONE", "amount" to "0"))))
    }
}
