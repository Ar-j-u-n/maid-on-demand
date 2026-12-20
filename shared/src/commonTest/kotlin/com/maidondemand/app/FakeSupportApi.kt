package com.maidondemand.app

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.support.BookingSupport
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseResolution
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.HelpQuestion
import com.maidondemand.core.support.HelpTopic
import com.maidondemand.core.support.MySupport
import com.maidondemand.core.support.ReportDraft
import com.maidondemand.core.support.ReportableVisit
import com.maidondemand.core.support.SupportApi
import com.maidondemand.core.support.SupportCase
import com.maidondemand.core.support.SupportKind
import com.maidondemand.core.support.SupportPolicy
import kotlin.time.Instant

/**
 * The support server for view-model tests: one booking with one visit that can be reported. Like the server, a key it
 * has seen gives the same case back. [failNext] makes the next report fail with that error; [loseNextAnswer] files the
 * next report and then fails as if the answer never came.
 */
class FakeSupportApi(private val now: Instant = MONDAY_9AM) : SupportApi {
    val policy = SupportPolicy(reportHours = 24, damageCoverPaise = 600_000, refundDays = 7)
    val visit = ReportableVisit("bk-1", "oc-1", "Home cleaning", now, SupportKind.entries)
    val cases = mutableListOf<SupportCase>()
    val keys = mutableListOf<String>()
    val sent = mutableListOf<ReportDraft>()
    var instantRefunds = true
    var failNext: ApiError? = null
    var loseNextAnswer = false
    var mineFails: ApiError? = null
    private val byKey = mutableMapOf<String, SupportCase>()

    override suspend fun help(): List<HelpTopic> =
        listOf(HelpTopic("booking", "Booking", listOf(HelpQuestion("How do I cancel?", "From the booking."))))

    override suspend fun mine(): MySupport {
        mineFails?.let { throw it }
        return MySupport(cases.toList(), emptyList(), listOf(visit), policy, instantRefunds)
    }

    override suspend fun forBooking(bookingId: String): BookingSupport {
        if (bookingId != visit.bookingId) throw ApiError.NotFound("Booking")
        val reported = cases.map { it.occurrenceId to (it.kind == SupportKind.DAMAGE) }.toSet()
        val options = visit.options.filter { (visit.occurrenceId to (it == SupportKind.DAMAGE)) !in reported }
        val visits = if (options.isEmpty()) emptyList() else listOf(visit.copy(options = options))
        return BookingSupport(cases.toList(), visits, instantRefunds, policy)
    }

    override suspend fun report(bookingId: String, draft: ReportDraft, idempotencyKey: String): SupportCase {
        keys += idempotencyKey
        byKey[idempotencyKey]?.let { return it }
        failNext?.let { failNext = null; throw it }
        sent += draft
        val instant = draft.kind.instant && instantRefunds
        val case = SupportCase(
            id = "case-${cases.size + 1}",
            bookingId = bookingId,
            occurrenceId = draft.occurrenceId ?: visit.occurrenceId,
            title = visit.title,
            visitStart = visit.start,
            kind = draft.kind,
            status = if (instant) CaseStatus.RESOLVED else CaseStatus.OPEN,
            description = draft.description,
            claimPaise = draft.claimRupees?.let { it * 100L },
            refundTo = draft.refundTo,
            openedAt = now,
            resolution = if (instant) CaseResolution(CaseOutcome.REFUND, 49_900, draft.refundTo, null, now, true) else null,
        )
        cases += case
        byKey[idempotencyKey] = case
        if (loseNextAnswer) {
            loseNextAnswer = false
            throw ApiError.Timeout()
        }
        return case
    }

    /** The refund-to a report asked for, so tests read it without reaching into a draft. */
    fun lastRefundTo(): RefundTo? = sent.lastOrNull()?.refundTo
}
