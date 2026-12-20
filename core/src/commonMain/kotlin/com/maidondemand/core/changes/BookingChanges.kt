package com.maidondemand.core.changes

import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.store.SlotDay
import kotlin.time.Instant

/**
 * What a booking allows after it was made, as the server decides it now: where the professional is, moving a
 * visit, more time for one under way, and the customer's choice after a visit we couldn't serve. Every sentence
 * comes from the server; the apps only show it. A professional gets [progress] and [extension] only.
 */
data class BookingChanges(
    val progress: List<VisitProgress> = emptyList(),
    val reschedule: RescheduleState? = null,
    val extension: ExtensionState? = null,
    val recovery: RecoveryState? = null,
) {
    /** The progress of one visit, if the professional has said anything about it. */
    fun progressOf(visitId: String): VisitProgress? = progress.firstOrNull { it.visitId == visitId }

    companion object {
        val NONE = BookingChanges()
    }
}

enum class ProgressStep { NONE, ON_THE_WAY, ARRIVED }

/** "Your professional is on the way", then "has arrived". The start code still starts the visit. */
data class VisitProgress(
    val visitId: String,
    val step: ProgressStep,
    val label: String,
    val onTheWayAt: Instant? = null,
    val arrivedAt: Instant? = null,
)

/** Whether the next visit can be moved now, and if not, why ([reason], the server's sentence). */
data class RescheduleState(
    val visitId: String,
    val allowed: Boolean,
    val reason: String? = null,
    val deadline: Instant? = null,
    val moved: Int = 0,
)

/** What moving the visit to [start] would cost. [differencePaise] is negative when it costs less. */
data class RescheduleQuote(
    val start: String,
    val whenLabel: String,
    val pricePaise: Long,
    val differencePaise: Long,
    val differenceLabel: String,
    /** True when it costs more: the customer picks how to pay the difference. */
    val payNeeded: Boolean,
    val sameProfessional: Boolean,
    val note: String? = null,
)

/** The times on offer for a new visit time, in the cart's shape. */
data class ChangeTimes(val days: List<SlotDay>, val note: String? = null)

enum class ExtensionStatus { PENDING, ACCEPTED, DECLINED, LAPSED }

data class ExtensionOption(val minutes: Int, val amountPaise: Long, val label: String)

data class ExtensionRequest(
    val id: String,
    val minutes: Int,
    val amountPaise: Long,
    val status: ExtensionStatus,
    val requestedAt: Instant?,
    val label: String,
)

/** More time for the visit under way: what the customer can ask for, and the newest request. */
data class ExtensionState(
    val visitId: String,
    val allowed: Boolean,
    val reason: String? = null,
    val options: List<ExtensionOption> = emptyList(),
    val latest: ExtensionRequest? = null,
) {
    /** A request the professional hasn't answered yet. */
    val pending: ExtensionRequest? get() = latest?.takeIf { it.status == ExtensionStatus.PENDING }
}

enum class RecoveryChoice { NEW_TIME, REFUND, CREDITS }

data class RecoveryOption(val choice: RecoveryChoice, val title: String, val detail: String)

/** A visit we couldn't serve: the money is held until the customer chooses ([open]). */
data class RecoveryState(
    val id: String,
    val title: String,
    val message: String,
    val amountPaise: Long,
    val chooseBy: Instant?,
    val choices: List<RecoveryOption>,
    val chosen: RecoveryChoice? = null,
    val newBookingId: String? = null,
) {
    val open: Boolean get() = chosen == null
}

/**
 * The customer's side. Every method throws [com.maidondemand.core.api.ApiError]: a refusal the customer should
 * read is [com.maidondemand.core.api.ApiError.Invalid] with the server's sentence. Writes that move money take a
 * key from the caller and are safe to repeat with it.
 */
interface BookingChangesApi {
    suspend fun changes(bookingId: String): BookingChanges

    suspend fun rescheduleTimes(bookingId: String, visitId: String): ChangeTimes

    suspend fun rescheduleQuote(bookingId: String, visitId: String, start: String): RescheduleQuote

    /** Moves the visit. [method] pays a higher price (simulated); null when it costs the same or less. */
    suspend fun reschedule(bookingId: String, visitId: String, start: String, method: PaymentMethod?, key: String): Booking

    /** Asks for [minutes] more and pays for them now (simulated); refunded if the professional says no. */
    suspend fun requestExtension(bookingId: String, visitId: String, minutes: Int, method: PaymentMethod, key: String): BookingChanges

    suspend fun recoveryTimes(bookingId: String): ChangeTimes

    /** The customer's choice; [start] only for [RecoveryChoice.NEW_TIME]. The same choice again is harmless. */
    suspend fun chooseRecovery(bookingId: String, choice: RecoveryChoice, start: String? = null): BookingChanges

    /** The signed-in customer's visit in motion now or soon, for Home; null when there's none. */
    suspend fun liveVisit(): LiveVisit?

    /**
     * How a visit is going, with the professional's point while they're on the way. [visitId] null: the visit that
     * matters now (under way, at the door, on the way; else the next; else the last).
     */
    suspend fun tracking(bookingId: String, visitId: String? = null): VisitTracking
}

/**
 * The professional's side: saying how far they've got and where they are, and answering a request for more time.
 * All idempotent.
 */
interface VisitChangesApi {
    suspend fun changes(bookingId: String): BookingChanges

    /** "I'm on my way", with where the phone is when it knows ([at]). */
    suspend fun onTheWay(bookingId: String, visitId: String, at: LocationReading? = null): BookingChanges

    /**
     * "I've arrived", with where the phone is ([at]). The server can refuse a reading the phone says is simulated
     * (field `mock_location`), one far from the address (`too_far_to_arrive`) or none at all (`location_needed`),
     * each in its own words.
     */
    suspend fun arrived(bookingId: String, visitId: String, at: LocationReading? = null): BookingChanges

    /**
     * Where the professional is now, between "On my way" and "I've arrived" only; the server keeps the latest point
     * and shows it to the visit's customer. Outside that window: [com.maidondemand.core.api.ApiError.Invalid] with
     * field `not_on_the_way` (stop sending). Send about every 10 s while on the way. [mocked]: the phone says the
     * fix is simulated (the server may refuse it, field `mock_location`).
     */
    suspend fun sendLocation(
        bookingId: String,
        visitId: String,
        lat: Double,
        lng: Double,
        accuracyMeters: Double? = null,
        mocked: Boolean = false,
    )

    suspend fun acceptExtension(bookingId: String, extensionId: String): BookingChanges

    suspend fun declineExtension(bookingId: String, extensionId: String): BookingChanges
}
