package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.InstantMillisSerializer
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.support.BookingSupport
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseResolution
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.HelpQuestion
import com.maidondemand.core.support.HelpTopic
import com.maidondemand.core.support.MySupport
import com.maidondemand.core.support.RefundLine
import com.maidondemand.core.support.RefundReason
import com.maidondemand.core.support.ReportDraft
import com.maidondemand.core.support.ReportableVisit
import com.maidondemand.core.support.SupportCase
import com.maidondemand.core.support.SupportKind
import com.maidondemand.core.support.SupportPolicy
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * Help, built in: the questions from the server's help.json, and reporting a problem with a visit by the server's
 * rules (SupportService). Didn't-do-the-work and didn't-finish reports are refunded in full at once, two in 90 days;
 * a complaint or a damage claim stays open, as it would until the support team looks at it.
 *
 * A built-in visit goes by the clock (no professional taps anything): it is under way from its start and done at
 * its end, so "didn't come" is never on offer here.
 */
internal class SupportDesk(
    private val server: BuiltInServer,
    private val clock: AppClock,
    private val ids: IdGenerator,
    store: KeyValueStore,
    private val session: () -> Session?,
    private val content: suspend () -> ServerContent = { ServerContent.load() },
) {
    private val saved = Saved(store, KEY, SupportState.serializer()) { SupportState() }

    private fun me(): Session = session() ?: throw ApiError.Unauthorized()

    suspend fun help(): List<HelpTopic> = content().help.topics.map { topic ->
        HelpTopic(topic.id, topic.title, topic.questions.map { HelpQuestion(it.question, it.answer) })
    }

    suspend fun mine(): MySupport {
        val me = me()
        val now = clock.now()
        val bookings = server.allBookings(me.customerId)
        val byId = bookings.associateBy { it.id }
        val cases = saved.get().cases.filter { it.customerId == me.customerId }
        val recent = bookings.mapNotNull { reportable(it, cases, now) }.sortedByDescending { it.start }.take(RECENT_VISITS)
        return MySupport(
            cases = cases.sortedByDescending { it.openedAt }.mapNotNull { c -> byId[c.bookingId]?.let { c.view(it) } },
            refunds = refunds(bookings, cases, now),
            recent = recent,
            policy = POLICY,
            instantRefunds = instantRefundsLeft(cases, now),
        )
    }

    suspend fun forBooking(bookingId: String): BookingSupport {
        val me = me()
        val booking = server.booking(me.customerId, bookingId)
        val now = clock.now()
        val cases = saved.get().cases.filter { it.customerId == me.customerId }
        return BookingSupport(
            cases = cases.filter { it.bookingId == booking.id }.sortedByDescending { it.openedAt }.map { it.view(booking) },
            visits = listOfNotNull(reportable(booking, cases, now)),
            instantRefunds = instantRefundsLeft(cases, now),
            policy = POLICY,
        )
    }

    suspend fun report(bookingId: String, draft: ReportDraft, key: String): SupportCase {
        val w = content().words
        val me = me()
        val description = draft.description.trim()
        if (description.length > MAX_DESCRIPTION) throw ApiError.Invalid("description", w.say("support.tooLong", "count" to MAX_DESCRIPTION))
        if (draft.kind.needsDescription && description.length < MIN_DESCRIPTION) {
            throw ApiError.Invalid("description", w.say("support.tellUsWhatHappened"))
        }
        val claim = if (draft.kind == SupportKind.DAMAGE) {
            val rupees = draft.claimRupees ?: throw ApiError.Invalid("claimAmount", w.say("support.enterWhatDamageCost"))
            if (rupees <= 0 || rupees * 100L > POLICY.damageCoverPaise) {
                throw ApiError.Invalid("claimAmount", "Enter at most " + Labels.rupees(POLICY.damageCoverPaise))
            }
            rupees * 100L
        } else {
            null
        }
        val booking = server.booking(me.customerId, bookingId)
        saved.get().cases.firstOrNull { it.customerId == me.customerId && it.key == key }?.let { earlier ->
            if (earlier.bookingId != booking.id || earlier.kind != draft.kind) throw ApiError.IdempotencyMismatch()
            return earlier.view(booking)
        }
        val now = clock.now()
        val mine = saved.get().cases.filter { it.customerId == me.customerId }
        refusal(booking, draft.kind, mine, now, w)?.let { throw ApiError.Invalid("kind", it) }
        val opened = CaseRecord(
            id = "case-" + ids.idempotencyKey().take(8), bookingId = booking.id, customerId = me.customerId, kind = draft.kind,
            description = description, claimPaise = claim, refundTo = draft.refundTo, openedAt = now, key = key,
        )
        saved.update { it.copy(cases = it.cases + opened) }
        if (!draft.kind.instant || !instantRefundsLeft(mine, now)) return opened.view(booking)
        val refunded = server.refundVisit(me.customerId, booking.id, draft.refundTo) ?: return opened.view(booking)
        val settled = opened.copy(
            status = CaseStatus.RESOLVED,
            resolution = ResolutionRecord(CaseOutcome.REFUND, refunded.refundPaise ?: 0, refunded.refundedTo ?: RefundTo.ORIGINAL, now, automatic = true),
        )
        saved.update { s -> s.copy(cases = s.cases.map { if (it.id == opened.id) settled else it }) }
        return settled.view(refunded)
    }

    /** What can be reported about the booking's visit now, or null when nothing can. */
    private fun reportable(booking: Booking, cases: List<CaseRecord>, now: Instant): ReportableVisit? {
        if (booking.status != BookingStatus.CONFIRMED) return null
        val options = SupportKind.entries.filter { refusal(booking, it, cases, now, null) == null }
        if (options.isEmpty()) return null
        return ReportableVisit(booking.id, booking.id, booking.display?.title.orEmpty(), booking.startAt, options)
    }

    /** Why [kind] can't be reported about the booking's visit now, or null if it can. [w] null: only whether. */
    private fun refusal(booking: Booking, kind: SupportKind, cases: List<CaseRecord>, now: Instant, w: Words?): String? {
        fun say(key: String, vararg args: Pair<String, Any?>) = w?.say(key, *args) ?: key
        if (booking.status != BookingStatus.CONFIRMED || booking.payment?.status != PaymentStatus.SUCCEEDED) {
            return say("support.onlyPaidVisitCan")
        }
        if (now > booking.endAt + POLICY.reportHours.hours) {
            return say("support.tooLate", "hours" to Labels.plural(POLICY.reportHours, "hour", "hours"))
        }
        val reported = cases.any { it.bookingId == booking.id && (it.kind == SupportKind.DAMAGE) == (kind == SupportKind.DAMAGE) }
        if (reported) return say(if (kind == SupportKind.DAMAGE) "support.youAlreadyClaimedDamage" else "support.youReportedThisVisit")
        val started = now >= booking.startAt
        when (kind) {
            // The built-in professional always arrives on time.
            SupportKind.NO_SHOW -> return say("support.yourProfessionalStartedThis")
            SupportKind.QUALITY -> if (!booking.hasEnded(now)) return say("support.thisCanReportedOnce")
            else -> if (!started) return say("support.thisCanReportedOnce2")
        }
        if (kind == SupportKind.DAMAGE) {
            // Any discount but the Pass is a coupon.
            if (booking.discountLabel != null && booking.discountLabel != Shop.PASS_LABEL) return say("support.damageCoverDoesnApply")
        } else if (booking.refundPaise != null) {
            return say("support.thisVisitHasBeen")
        }
        return null
    }

    private suspend fun refunds(bookings: List<Booking>, cases: List<CaseRecord>, now: Instant): List<RefundLine> {
        val reported = cases.filter { it.resolution?.outcome == CaseOutcome.REFUND }.associateBy { it.bookingId }
        return bookings.filter { (it.refundPaise ?: 0) > 0 }.mapNotNull { booking ->
            val at = server.refundedAt(booking.id) ?: return@mapNotNull null
            val to = booking.refundedTo ?: RefundTo.ORIGINAL
            val expected = if (to == RefundTo.BALANCE) at else at + POLICY.refundDays.days
            val report = reported[booking.id]
            RefundLine(
                bookingId = booking.id, title = booking.display?.title.orEmpty(), amountPaise = booking.refundPaise ?: 0, to = to,
                method = booking.payment?.method, at = at, expectedBy = expected, arrived = now >= expected,
                reason = if (report == null) RefundReason.CANCELLED else RefundReason.SUPPORT, kind = report?.kind,
            )
        }.sortedByDescending { it.at }
    }

    private fun instantRefundsLeft(cases: List<CaseRecord>, now: Instant): Boolean =
        cases.count { it.resolution?.automatic == true && it.resolution.at > now - INSTANT_REFUND_WINDOW } < INSTANT_REFUNDS

    private fun CaseRecord.view(booking: Booking) = SupportCase(
        id = id, bookingId = bookingId, occurrenceId = bookingId, title = booking.display?.title.orEmpty(), visitStart = booking.startAt,
        kind = kind, status = status, description = description, claimPaise = claimPaise, refundTo = refundTo, openedAt = openedAt,
        resolution = resolution?.let { CaseResolution(it.outcome, it.amountPaise, it.refundTo, null, it.at, it.automatic) },
    )

    companion object {
        /** As the server's application.yml (support). */
        val POLICY = SupportPolicy(reportHours = 24, damageCoverPaise = 600_000, refundDays = 7)
        const val INSTANT_REFUNDS = 2
        val INSTANT_REFUND_WINDOW = 90.days
        const val MIN_DESCRIPTION = 10
        const val MAX_DESCRIPTION = 1000
        const val RECENT_VISITS = 5
        private const val KEY = "support_state_v1"
    }
}

@Serializable
internal data class SupportState(val cases: List<CaseRecord> = emptyList())

@Serializable
internal data class CaseRecord(
    val id: String,
    val bookingId: String,
    val customerId: String,
    val kind: SupportKind,
    val description: String,
    val claimPaise: Long?,
    val refundTo: RefundTo,
    @Serializable(with = InstantMillisSerializer::class) val openedAt: Instant,
    val key: String,
    val status: CaseStatus = CaseStatus.OPEN,
    val resolution: ResolutionRecord? = null,
)

@Serializable
internal data class ResolutionRecord(
    val outcome: CaseOutcome,
    val amountPaise: Long,
    val refundTo: RefundTo,
    @Serializable(with = InstantMillisSerializer::class) val at: Instant,
    val automatic: Boolean,
)
