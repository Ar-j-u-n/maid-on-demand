package com.maidondemand.core.support

import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.RefundTo
import kotlin.time.Instant

/**
 * What a customer can report about a visit. The first three are refunded in full at once (while the customer has
 * instant refunds left); a complaint and a damage claim are looked at by the support team.
 */
enum class SupportKind {
    NO_SHOW, DIFFERENT_WORK, NOT_FINISHED, QUALITY, DAMAGE;

    val instant: Boolean get() = this == NO_SHOW || this == DIFFERENT_WORK || this == NOT_FINISHED

    /** The customer has to say what happened (10 characters or more). */
    val needsDescription: Boolean get() = this != NO_SHOW
}

enum class CaseStatus { OPEN, RESOLVED, REJECTED }

/** How a report was settled. NONE: turned down. */
enum class CaseOutcome { REFUND, CREDITS, REPEAT_VISIT, DAMAGE_COVER, NONE }

/** How a report was settled. [refundTo] only for a REFUND; [automatic]: an instant refund, settled on the spot. */
data class CaseResolution(
    val outcome: CaseOutcome,
    val amountPaise: Long,
    val refundTo: RefundTo?,
    val note: String?,
    val resolvedAt: Instant,
    val automatic: Boolean,
)

/** A report about one visit of a booking. [resolution] is null while it is OPEN. */
data class SupportCase(
    val id: String,
    val bookingId: String,
    val occurrenceId: String,
    val title: String,
    val visitStart: Instant?,
    val kind: SupportKind,
    val status: CaseStatus,
    val description: String,
    val claimPaise: Long?,
    val refundTo: RefundTo,
    val openedAt: Instant,
    val resolution: CaseResolution?,
)

/** A paid visit and what can be reported about it now (never empty). */
data class ReportableVisit(
    val bookingId: String,
    val occurrenceId: String,
    val title: String,
    val start: Instant,
    val options: List<SupportKind>,
)

enum class RefundReason { CANCELLED, SUPPORT, CREDITS }

/**
 * Money that came back. [to] BALANCE is in Money at once; ORIGINAL goes back to [method] and arrives by [expectedBy]
 * ([arrived] once that has passed). [kind] is the report's, when it came from one.
 */
data class RefundLine(
    val bookingId: String,
    val title: String,
    val amountPaise: Long,
    val to: RefundTo,
    val method: PaymentMethod?,
    val at: Instant,
    val expectedBy: Instant,
    val arrived: Boolean,
    val reason: RefundReason,
    val kind: SupportKind?,
)

/** The numbers Help quotes: how long after a visit a problem can be reported, the damage cover, when refunds arrive. */
data class SupportPolicy(val reportHours: Int, val damageCoverPaise: Long, val refundDays: Int)

/** The customer's side of Help. [instantRefunds]: an instant kind would be refunded at once now. */
data class MySupport(
    val cases: List<SupportCase>,
    val refunds: List<RefundLine>,
    val recent: List<ReportableVisit>,
    val policy: SupportPolicy,
    val instantRefunds: Boolean,
)

/** One booking's reports and its visits that can be reported now. */
data class BookingSupport(
    val cases: List<SupportCase>,
    val visits: List<ReportableVisit>,
    val instantRefunds: Boolean,
    val policy: SupportPolicy,
)

data class HelpQuestion(val question: String, val answer: String)

data class HelpTopic(val id: String, val title: String, val questions: List<HelpQuestion>)

/**
 * A report as the customer fills it in. [claimRupees] for DAMAGE only; [occurrenceId] null: the latest visit that
 * has begun.
 */
data class ReportDraft(
    val kind: SupportKind,
    val occurrenceId: String? = null,
    val description: String = "",
    val claimRupees: Int? = null,
    val refundTo: RefundTo = RefundTo.ORIGINAL,
)
