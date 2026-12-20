package com.maidondemand.core.model

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import com.maidondemand.core.store.BookedTask
import com.maidondemand.core.store.BookingDisplay
import kotlinx.serialization.Serializable

@Serializable
enum class BookingStatus {
    /** Slot held for this customer while they pay. Expires at [Booking.holdExpiresAt]. */
    PENDING_PAYMENT,
    CONFIRMED,
    CANCELLED,

    /** The hold ran out before a payment succeeded; the slot is free again. */
    EXPIRED,
}

@Serializable
enum class PaymentMethod(val label: String) {
    UPI("UPI"),
    CARD("Card"),

    /** The customer's in-app balance, "Money". */
    BALANCE("Money"),
}

@Serializable
enum class PaymentStatus {
    /** The payment provider has not answered yet (common with UPI). Resolves later. */
    PENDING,
    SUCCEEDED,
    DECLINED,
}

/** The professional's answer to a paid booking. The built-in backend accepts on their behalf. */
@Serializable
enum class PartnerDecision { PENDING, ACCEPTED, DECLINED }

/** Where the visit itself is, as the professional reports it from the partner app. */
@Serializable
enum class VisitStatus { SCHEDULED, IN_PROGRESS, COMPLETED }

@Serializable
data class CustomerDetails(val name: String, val mobile: String, val address: String)

@Serializable
data class Payment(
    val id: String,
    val method: PaymentMethod,
    /** Exactly what was charged, in paise: a cart total can be ₹54.60. */
    val amountPaise: Long,
    val status: PaymentStatus,
    @Serializable(with = InstantMillisSerializer::class) val createdAt: Instant,
    val declineReason: String? = null,
)

@Serializable
data class Booking(
    val id: String,
    val customerId: String,
    val professionalId: String,
    val professionalName: String,
    /** The professional's neighbourhood and city (see [Cities]). */
    val area: String,
    val cityId: String = Cities.DEFAULT.id,
    val service: ServiceType,
    @Serializable(with = InstantMillisSerializer::class) val startAt: Instant,
    /** The total charged, in paise, as the server billed it (never rounded: the receipt must match the charge). */
    val pricePaise: Long,
    val customer: CustomerDetails,
    val status: BookingStatus,
    @Serializable(with = InstantMillisSerializer::class) val createdAt: Instant,
    @Serializable(with = InstantMillisSerializer::class) val holdExpiresAt: Instant,
    /** The latest payment attempt, if any reached the server. */
    val payment: Payment? = null,
    /** What was refunded, in paise; null unless cancelled. */
    val refundPaise: Long? = null,
    /** Four digits the customer reads to the professional so they can start the visit. */
    val startCode: String? = null,
    /** Null when the backend has no partner step (built-in): treated as accepted. */
    val partnerDecision: PartnerDecision? = null,
    /** Null when nobody reports the visit (built-in): the clock decides. */
    val visitStatus: VisitStatus? = null,
    /** Parts of [pricePaise], in paise: the busy-time surcharge, and the tip and boost (all to the professional). */
    val surchargePaise: Long = 0,
    val tipPaise: Long = 0,
    val boostPaise: Long = 0,
    /** The rule version it was sold under; 0 if unknown. */
    val ruleVersion: Int = 0,
    /** Where [refundPaise] went: the card or UPI it was paid with, or Money. Null when nothing was refunded. */
    val refundedTo: RefundTo? = null,
    /** What the professional does, for bookings made from the cart. */
    val tasks: List<BookedTask> = emptyList(),
    /** The server's words for lists and headers. Null on the built-in backend. */
    val display: BookingDisplay? = null,
    /** Whether it can be cancelled now, by the server's own cancel rule. Null: the server didn't say, so don't offer it. */
    val cancel: CancelState? = null,
    /** The visit's length when the server says it (cart bookings vary); else [VISIT_LENGTH]. */
    val minutes: Int? = null,
    /**
     * Every visit of a weekly booking, in order; empty for a single visit. The booking's own [startAt], status of
     * the visit and length are then the next visit's, and [pricePaise] is for all of them.
     */
    val visits: List<BookingVisit> = emptyList(),
    /** What a coupon or the Pass took off [pricePaise], in paise, and what it was ("Coupon WELCOME50", "Pass"). */
    val discountPaise: Long = 0,
    val discountLabel: String? = null,
    /** The professional's before and after photos of the visit shown; none on the built-in backend. */
    val photos: VisitPhotos = VisitPhotos.NONE,
) {
    val endAt: Instant get() = startAt + (minutes?.minutes ?: VISIT_LENGTH)

    /** Started by the clock, or early by the professional (from 15 minutes before, or sooner once at the door). */
    fun hasStarted(now: Instant): Boolean =
        now >= startAt || visitStatus == VisitStatus.IN_PROGRESS || visitStatus == VisitStatus.COMPLETED

    fun hasEnded(now: Instant): Boolean = now >= endAt || visitStatus == VisitStatus.COMPLETED

    /** Paid but the professional hasn't said yes yet. */
    val awaitingPartner: Boolean get() = status == BookingStatus.CONFIRMED && partnerDecision == PartnerDecision.PENDING

    /** Shown under "Upcoming": still live and not finished yet. */
    fun isUpcoming(now: Instant): Boolean =
        (status == BookingStatus.CONFIRMED || status == BookingStatus.PENDING_PAYMENT) && !hasEnded(now)

    /** Whether this booking still blocks its slot for other customers. */
    fun holdsSlot(now: Instant): Boolean = when (status) {
        BookingStatus.CONFIRMED -> true
        BookingStatus.PENDING_PAYMENT -> now < holdExpiresAt || payment?.status == PaymentStatus.PENDING
        BookingStatus.CANCELLED, BookingStatus.EXPIRED -> false
    }

    companion object {
        val VISIT_LENGTH = 60.minutes
    }
}

/** One visit of a weekly booking. [status] is the visit's own: paid, held, cancelled or lapsed. */
@Serializable
data class BookingVisit(
    val id: String,
    @Serializable(with = InstantMillisSerializer::class) val startAt: Instant,
    val minutes: Int,
    val pricePaise: Long,
    val status: BookingStatus,
    val discountLabel: String? = null,
)


/** The server's answer to "can this be cancelled now?"; [reason] says why not. */
@kotlinx.serialization.Serializable
data class CancelState(val allowed: Boolean, val reason: com.maidondemand.core.api.CancelDenial? = null)
