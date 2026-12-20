package com.maidondemand.core.admin

import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.model.Wallet
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/** Where a professional stands with the platform. Only [APPROVED] professionals are shown to customers. */
enum class PartnerStatus(val label: String) {
    APPLIED("Waiting for review"),
    APPROVED("Active"),
    REJECTED("Rejected"),
    SUSPENDED("Suspended"),
    DELETED("Deleted"),
}

enum class AccountState(val label: String) {
    ACTIVE("Active"),
    SUSPENDED("Suspended"),
    DELETED("Deleted"),
}

/** The admin who signed in. */
data class AdminSignIn(val token: String, val accountId: String, val mobile: String, val name: String?)

/** The operations overview for [day] (IST). Amounts are paise. */
data class AdminDashboard(
    val day: LocalDate,
    val partnersWaiting: Int,
    val partnersApproved: Int,
    val partnersSuspended: Int,
    val customers: Int,
    val visitsUpcoming: Int,
    val visitsInProgress: Int,
    val visitsCompleted: Int,
    val visitsCancelled: Int,
    val visitsUnpaid: Int,
    /** Paid bookings still waiting for their professional to accept. */
    val awaitingAcceptance: Int,
    val collectedPaise: Long,
    val refundedPaise: Long,
    /** What customers hold in Money: the platform owes it to them. */
    val walletLiabilityPaise: Long,
    val applications: List<PartnerRow>,
    /** Where people asked us to open, most asked first. */
    val waitlist: List<WaitlistCount> = emptyList(),
)

/** People waiting for us in one place: a city of ours ([cityId] set) or a place outside the list. */
data class WaitlistCount(val cityId: String?, val city: String, val count: Int)

/** A professional in a list. [accountId] is null until they first sign in to the partner app. */
data class PartnerRow(
    val maidId: String,
    val accountId: String?,
    val name: String,
    val mobile: String?,
    val area: String,
    val services: List<ServiceType>,
    val rating: Double,
    val reviewCount: Int,
    val status: PartnerStatus,
    val upcomingJobs: Int,
    /** One of Cities. */
    val cityId: String = Cities.DEFAULT.id,
) {
    /** "HSR Layout, Bengaluru". */
    val place: String get() = listOf(area, Cities.byId(cityId)?.name.orEmpty()).filter { it.isNotBlank() }.distinct().joinToString(", ")
}

data class PartnerDetail(
    val row: PartnerRow,
    /** Null for a profile the apps can't show (a deleted one, or an area the apps don't serve). */
    val profile: Professional?,
    val bio: String,
    val languages: List<String>,
    val experienceYears: Int,
    val jobs: List<BookingRow>,
)

/** An admin's edit of a professional. Null keeps the current value. */
data class PartnerEdit(
    val name: String? = null,
    val area: String? = null,
    /** One of Cities. */
    val cityId: String? = null,
    val bio: String? = null,
    val languages: List<String>? = null,
    val experienceYears: Int? = null,
)

data class CustomerRow(
    val accountId: String,
    val name: String?,
    val mobile: String?,
    val state: AccountState,
    val joinedAt: Instant,
    val bookings: Int,
    val upcomingVisits: Int,
    val balancePaise: Long,
)

data class CustomerDetail(val row: CustomerRow, val email: String?, val wallet: Wallet, val bookings: List<BookingRow>)

/**
 * One phone (or browser) signed in to an account: an open session, with what the app last said about itself. Fields
 * are null when an older app didn't say. [id] is enough to sign it out, never to use it.
 *
 * @property app `customer`, `partner` or `admin`
 * @property platform `android`, `ios` or `web`
 * @property device maker and model (samsung SM-S911B)
 * @property installId the app's random install id (a UUID): the same install, across sign-ins
 * @property lastSeenAt its last recorded use (the server writes it at most every few minutes)
 */
data class SignedInDevice(
    val id: String,
    val app: String?,
    val version: String?,
    val build: Int?,
    val platform: String?,
    val osVersion: String?,
    val device: String?,
    val locale: String?,
    val timeZone: String?,
    val installId: String?,
    val signedInAt: Instant,
    val lastSeenAt: Instant?,
)

/**
 * A booking in a list, at its next visit still to come (or its last one). [reference] is the short code the
 * customer sees (#EBBF98F0): show that, never [id].
 */
data class BookingRow(
    val id: String,
    val reference: String?,
    val service: ServiceType,
    val status: BookingStatus,
    val start: Instant,
    val maidId: String,
    val maidName: String?,
    val customerId: String,
    val customerName: String?,
    val area: String?,
    val totalRupees: Int,
    val decision: PartnerDecision,
    val visit: VisitStatus,
)

data class BookingDetail(
    val booking: Booking,
    val customerName: String?,
    val customerMobile: String?,
    val history: List<AuditLine>,
)

/** One audit-log entry: who did what to which record, newest first in lists. */
data class AuditLine(
    val at: Instant,
    val actorId: String?,
    val actorRole: String?,
    val action: String,
    val targetType: String?,
    val targetId: String?,
    val detail: Map<String, String>,
    /** For a booking, the short code the customer sees (#EBBF98F0). */
    val reference: String? = null,
)
