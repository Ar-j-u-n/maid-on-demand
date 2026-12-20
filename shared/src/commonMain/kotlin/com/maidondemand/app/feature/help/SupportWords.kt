package com.maidondemand.app.feature.help

import com.maidondemand.core.format.money
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.store.Copy
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.RefundLine
import com.maidondemand.core.support.SupportCase
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.Tone
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** How Help and a booking word reports and refunds: the server sends codes, the words are the customer copy's. */
internal object SupportWords {

    /** "Tue, 3 Mar at 10:00 am" in the customer's zone. */
    fun at(t: Copy, instant: Instant, zone: TimeZone): String =
        t("support.visitAt", "day" to day(instant, zone), "time" to IstFormat.time(instant, zone))

    fun day(instant: Instant, zone: TimeZone): String = IstFormat.date(instant.toLocalDateTime(zone).date)

    /** A report's row title: what was reported, about which visit. */
    fun caseTitle(t: Copy, case: SupportCase): String =
        t("support.case.title", "kind" to t["support.kind.${case.kind.name}"], "service" to case.title)

    /** Where a report stands, as a sentence or two: open, settled (how, and how much), or turned down (why). */
    fun caseStatus(t: Copy, case: SupportCase): String {
        val r = case.resolution
        if (case.status == CaseStatus.OPEN || r == null) return t["support.status.OPEN"]
        val amount = money(r.amountPaise)
        val settled = when (r.outcome) {
            CaseOutcome.REFUND -> if (r.refundTo == RefundTo.BALANCE) {
                t("support.status.REFUND.BALANCE", "amount" to amount)
            } else {
                t("support.status.REFUND.ORIGINAL", "amount" to amount)
            }
            CaseOutcome.CREDITS -> t("support.status.CREDITS", "amount" to amount)
            CaseOutcome.REPEAT_VISIT -> t("support.status.REPEAT_VISIT", "amount" to amount)
            CaseOutcome.DAMAGE_COVER -> t("support.status.DAMAGE_COVER", "amount" to amount)
            CaseOutcome.NONE -> t["support.status.REJECTED"]
        }
        val note = r.note?.trim()?.takeIf { it.isNotEmpty() && !r.automatic }
        return if (note == null) settled else t("support.status.withNote", "status" to settled, "note" to note)
    }

    fun caseTone(case: SupportCase): Tone = when (case.status) {
        CaseStatus.OPEN -> Tone.Warning
        CaseStatus.RESOLVED -> Tone.Positive
        CaseStatus.REJECTED -> Tone.Neutral
    }

    fun refundTitle(t: Copy, line: RefundLine): String =
        t("refund.title", "amount" to money(line.amountPaise), "service" to line.title)

    /** Why the money came back and where it is: in Money, on its way back (by when), or back. */
    fun refundStatus(t: Copy, line: RefundLine, zone: TimeZone): String {
        val reason = t["refund.reason.${line.reason.name}"]
        val method = line.method?.label ?: t["refund.method.unknown"]
        val where = when {
            line.to == RefundTo.BALANCE -> t["refund.status.BALANCE"]
            line.arrived -> t("refund.status.arrived", "method" to method)
            else -> t("refund.status.onItsWay", "method" to method, "day" to day(line.expectedBy, zone))
        }
        return t("refund.status.line", "reason" to reason, "where" to where)
    }

    fun refundTone(line: RefundLine): Tone =
        if (line.to == RefundTo.BALANCE || line.arrived) Tone.Positive else Tone.Info
}
