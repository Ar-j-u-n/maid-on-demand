package com.maidondemand.core.partner

import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.store.LatLng
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek

/** A professional signed in to the partner app. */
data class PartnerSession(val professional: Professional, val mobile: String) {
    val id: String get() = professional.id
    val firstName: String get() = professional.name.substringBefore(" ")
}

/**
 * A completed sign-in: the token for later calls and the number. [session] is the professional's profile, or null
 * for a number that has only just signed up (it applies next).
 */
data class PartnerSignIn(val token: String, val mobile: String, val session: PartnerSession?)

/** Where a professional is on the way to taking jobs. Only [APPROVED] professionals see jobs. */
enum class PartnerStage { NOT_APPLIED, APPLIED, APPROVED, REJECTED, SUSPENDED }

/** How the professional describes themselves on the application. */
enum class PartnerGender(val label: String) { FEMALE("Woman"), MALE("Man"), OTHER("Other") }

/**
 * The partner app's first answer after sign-in.
 *
 * @param note why the application was turned down (or the profile suspended), as the reviewer wrote it
 * @param profile null until they apply
 */
data class PartnerHome(
    val stage: PartnerStage,
    val note: String?,
    val appliedAt: Instant?,
    val mobile: String,
    val profile: PartnerSession?,
    val gender: PartnerGender?,
)

/** What a new professional sends to join: who they are, where, and their services, prices and hours. */
data class PartnerApplication(
    val name: String,
    val gender: PartnerGender?,
    /** One of [Cities]. */
    val cityId: String?,
    /** The neighbourhood they live in, as customers know it ("HSR Layout"). */
    val area: String,
    val experienceYears: Int,
    val languages: List<String>,
    val bio: String,
    val schedule: WorkSchedule,
) {
    /** Why it can't be sent yet, or null: about the person, then where they work, then [WorkSchedule.problem]. */
    fun problem(): String? = aboutProblem() ?: areaProblem() ?: schedule.problem()

    /** What's wrong with the "About you" part (name, how they're described, experience, note), or null. */
    fun aboutProblem(): String? = when {
        name.trim().length < 2 || name.any(Char::isDigit) -> "Enter your full name."
        gender == null -> "Choose how you'd like to be described."
        experienceYears !in 0..60 -> "Years of experience is a number from 0 to 60."
        bio.length > 500 -> "Keep the note to customers under 500 characters."
        else -> null
    }

    /** What's wrong with the "Where you work" part (city and area), or null. */
    fun areaProblem(): String? = when {
        Cities.byId(cityId) == null -> "Pick the city you work in."
        area.trim().length !in 2..60 -> "Enter the area you live in, like the name of your neighbourhood."
        else -> null
    }
}

/** Where a line of the statement came from. */
enum class StatementKind { VISIT, CANCELLATION_FEE, PAYOUT }

/**
 * One line of the professional's statement. Amounts are paise; [amountPaise] is negative for a payout.
 *
 * @param paidPaise what the customer paid for the visit, less refunds (null for a payout)
 */
data class StatementLine(
    val id: String,
    val kind: StatementKind,
    val at: Instant,
    val bookingId: String?,
    val service: ServiceType?,
    val amountPaise: Long,
    val paidPaise: Long?,
    val commissionPaise: Long?,
    val tipPaise: Long?,
    val note: String?,
)

/** Everything earned and paid out, newest first, and what can be withdrawn now (amounts in paise). */
data class PayoutStatement(
    val earnedPaise: Long,
    val paidOutPaise: Long,
    val availablePaise: Long,
    val minimumPaise: Long,
    val commissionPercent: Int,
    val lines: List<StatementLine>,
    /** The UPI ID payouts go to; null until the professional adds one (withdrawing is refused until then). */
    val payTo: String? = null,
) {
    /** A withdrawal of [amountPaise] is allowed: from the minimum up to everything, or everything if less. */
    fun canWithdraw(amountPaise: Long): Boolean =
        amountPaise in 1..availablePaise && (amountPaise >= minimumPaise || amountPaise == availablePaise)
}

/** One visit assigned to the professional, as the partner app sees it. */
data class Job(
    val bookingId: String,
    val visitId: String,
    val service: ServiceType,
    val start: Instant,
    val end: Instant,
    /** What the customer pays, in paise. */
    val pricePaise: Long,
    /** What the professional is paid for it after commission, in paise (0 if refunded in full). */
    val payoutPaise: Long,
    val bookingStatus: BookingStatus,
    val cancelled: Boolean,
    val decision: PartnerDecision,
    val visit: VisitStatus,
    val startedAt: Instant?,
    val completedAt: Instant?,
    val customer: CustomerDetails,
    val createdAt: Instant,
    /** What to do on the visit, for bookings made from the customer's cart. */
    val tasks: List<com.maidondemand.core.store.BookedTask> = emptyList(),
    /** The customer's boost, in paise: already in [payoutPaise], all of it the professional's (0 if none). */
    val boostPaise: Long = 0,
    /** Where the customer's address is on the map, when they pinned it; null for an address typed without a pin. */
    val customerPoint: LatLng? = null,
    /** The before and after photos this professional took, and how many each step needs. */
    val photos: VisitPhotos = VisitPhotos.NONE,
) {
    /** "Sweeping & Mopping (30 min), Utensils (30 min)", or empty for an old one-service booking. */
    val taskLine: String get() = tasks.joinToString(", ") { "${it.name} (${it.minutes} min)" }

    /** What the visit is, in a few words: the first task (and how many more), or the service. */
    val what: String get() = when (tasks.size) {
        0 -> service.label
        1 -> tasks[0].name
        else -> "${tasks[0].name} + ${tasks.size - 1} more"
    }

    /** Waiting for the professional to accept or decline. */
    val isNew: Boolean get() = decision == PartnerDecision.PENDING && !cancelled && bookingStatus == BookingStatus.CONFIRMED

    /** Accepted and not finished: shows under Upcoming. */
    val isUpcoming: Boolean get() = decision == PartnerDecision.ACCEPTED && !cancelled && visit != VisitStatus.COMPLETED

    /**
     * Can be started now: from [START_WINDOW] before the start until the end, or any time before the end once the
     * professional has said they're at the door ([arrived]), as the server allows.
     */
    fun canStart(now: Instant, arrived: Boolean = false): Boolean =
        isUpcoming && visit == VisitStatus.SCHEDULED && (arrived || now >= start - START_WINDOW) && now < end

    companion object {
        val START_WINDOW = kotlin.time.Duration.parse("15m")
    }
}

/**
 * When and what the professional works: one daily window on the chosen days, a price per service, and whether
 * they may be asked for boosted visits outside those hours.
 */
data class WorkSchedule(
    val days: Set<DayOfWeek>,
    val fromHour: Int,
    val toHour: Int,
    val prices: Map<ServiceType, Int>,
    val openToBoosts: Boolean = false,
) {
    /** Why it can't be saved, or null if it can. */
    fun problem(): String? = when {
        days.isEmpty() -> "Pick at least one working day."
        fromHour !in 0..23 || toHour !in 1..24 -> "Pick hours within the day."
        toHour - fromHour < 1 -> "Finish at least an hour after you start."
        prices.isEmpty() -> "Offer at least one service."
        prices.values.any { it < 100 || it > 5000 } -> "Prices must be between ₹100 and ₹5,000 a visit."
        else -> null
    }

    companion object {
        fun of(p: Professional) =
            WorkSchedule(DayOfWeek.entries.toSet() - p.daysOff, p.workStartHour, p.workEndHour, p.prices, p.openToBoosts)
    }
}
