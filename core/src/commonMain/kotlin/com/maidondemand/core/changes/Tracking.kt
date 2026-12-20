package com.maidondemand.core.changes

import com.maidondemand.core.store.LatLng
import kotlin.time.Instant

/** Where a visit has got, for its customer (the server decides; see maid-booking's VisitTracking). */
enum class TrackingStep {
    /** Not confirmed yet: unpaid, or no professional has accepted. */
    WAITING,
    /** Accepted; the professional hasn't set off. */
    ASSIGNED,
    ON_THE_WAY,
    ARRIVED,
    IN_PROGRESS,
    DONE,
    CANCELLED,
}

/** The stops of a visit, in order, for a stepper. */
enum class JourneyKey { ACCEPTED, ON_THE_WAY, ARRIVED, STARTED, DONE }

/** One stop: [done] once reached, [current] the one the visit is at; [at] when the server knows the time. */
data class JourneyStep(
    val key: JourneyKey,
    val label: String,
    val done: Boolean,
    val current: Boolean,
    val at: Instant? = null,
)

/** The professional's latest point, as their phone reported it. */
data class LivePoint(
    val position: LatLng,
    val accuracyMeters: Double? = null,
    val recordedAt: Instant? = null,
)

/**
 * One visit's progress for its customer: the stepper, the server's [title] and [subtitle], the home's map point
 * (null when the address has none) and, only while the professional is on the way and their point is fresh,
 * [location] with [distanceKm] (straight line) and [etaMinutes]. [live] false means "show the steps, not a moving
 * pin". Ask again every [refreshSeconds] while the map is open; step changes also arrive as the booking's live event.
 */
data class VisitTracking(
    val bookingId: String,
    val visitId: String,
    val step: TrackingStep,
    val title: String,
    val subtitle: String,
    val steps: List<JourneyStep> = emptyList(),
    val home: LatLng? = null,
    /** First name; null while nobody has accepted. */
    val professionalName: String? = null,
    val location: LivePoint? = null,
    val live: Boolean = false,
    val distanceKm: Double? = null,
    val etaMinutes: Int? = null,
    val refreshSeconds: Int = 10,
)

/**
 * The visit for the bar on the customer's Home: under way, at the door, on the way, or accepted and starting soon,
 * nearest the door first. [startCode] only once the professional is on the way or at the door; [more] how many other
 * visits are live too. Null from [BookingChangesApi.liveVisit] when there's nothing to show.
 */
data class LiveVisit(
    val bookingId: String,
    val visitId: String,
    val step: TrackingStep,
    val title: String,
    val subtitle: String,
    val professionalName: String? = null,
    val startCode: String? = null,
    val start: Instant? = null,
    val more: Int = 0,
    val refreshSeconds: Int = 10,
)
