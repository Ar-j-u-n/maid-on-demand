package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.Session
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.JourneyKey
import com.maidondemand.core.changes.JourneyStep
import com.maidondemand.core.changes.LivePoint
import com.maidondemand.core.changes.LiveVisit
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.RescheduleState
import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.changes.VisitProgress
import com.maidondemand.core.changes.VisitTracking
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.simulation.SimulatedTracking
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.time.AppClock
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.round
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime

/**
 * How a built-in visit goes, by the clock alone: nobody taps "On my way" here. A paid visit is accepted at once; the
 * professional sets off [ON_THE_WAY_BEFORE] its start, moving in a straight line towards the home's pin; is at the
 * door [ARRIVED_BEFORE] it; and the visit runs from its start to its end. The words are the server's (VisitTracking).
 *
 * What only the maid-booking server does, this answers plainly: moving a visit and asking for more time are refused
 * with a sentence saying so, and a visit is never left unserved, so there is never a choice to make.
 */
internal class VisitClock(
    private val server: BuiltInServer,
    private val shop: Shop,
    private val clock: AppClock,
    private val session: () -> Session?,
    private val content: suspend () -> ServerContent = { ServerContent.load() },
) {
    private fun me(): Session = session() ?: throw ApiError.Unauthorized()

    suspend fun changes(bookingId: String): BookingChanges {
        val booking = server.booking(me().customerId, bookingId)
        val w = content().words
        val now = clock.now()
        val step = stepOf(booking, now)
        val progress = when (step) {
            TrackingStep.ON_THE_WAY -> ProgressStep.ON_THE_WAY
            TrackingStep.ARRIVED -> ProgressStep.ARRIVED
            else -> ProgressStep.NONE
        }
        val upcoming = booking.status == BookingStatus.CONFIRMED && now < booking.startAt
        return BookingChanges(
            progress = if (progress == ProgressStep.NONE) emptyList() else listOf(
                VisitProgress(booking.id, progress, words(booking, step, now, w).first, booking.onTheWayAt(), booking.arrivedAt().takeIf { now >= it }),
            ),
            reschedule = if (upcoming) RescheduleState(booking.id, allowed = false, reason = MOVE_NEEDS_SERVER) else null,
        )
    }

    suspend fun tracking(bookingId: String): VisitTracking {
        val booking = server.booking(me().customerId, bookingId)
        val w = content().words
        val now = clock.now()
        val step = stepOf(booking, now)
        val home = shop.homeOf(booking.id)
        val point = if (step == TrackingStep.ON_THE_WAY && home != null) pointOnTheWay(booking, home, now) else null
        val km = point?.let { SimulatedTracking.distanceKm(it, home!!) }
        val eta = km?.let { max(1, ceil(it / CITY_KMH * 60).toInt()) }
        val (title, subtitle) = words(booking, step, now, w, eta)
        return VisitTracking(
            bookingId = booking.id, visitId = booking.id, step = step, title = title, subtitle = subtitle,
            steps = journey(booking, step, now, w), home = home,
            professionalName = firstName(booking).takeIf { step != TrackingStep.WAITING },
            location = point?.let { LivePoint(it, 20.0, now) }, live = point != null,
            distanceKm = km?.let { round(it * 10) / 10 }, etaMinutes = eta, refreshSeconds = REFRESH_SECONDS,
        )
    }

    /** The visit for Home's bar: under way, at the door, on the way, or starting within two hours. */
    suspend fun liveVisit(): LiveVisit? {
        val me = session() ?: return null
        val w = content().words
        val now = clock.now()
        val live = server.allBookings(me.customerId).map { it to stepOf(it, now) }.filter { (b, step) ->
            when (step) {
                TrackingStep.IN_PROGRESS, TrackingStep.ON_THE_WAY, TrackingStep.ARRIVED -> true
                TrackingStep.ASSIGNED -> b.startAt <= now + SOON
                else -> false
            }
        }
        val (booking, step) = live.minWithOrNull(compareBy<Pair<Booking, TrackingStep>>({ -it.second.ordinal }, { it.first.startAt })) ?: return null
        val (title, subtitle) = words(booking, step, now, w)
        val code = step == TrackingStep.ON_THE_WAY || step == TrackingStep.ARRIVED
        return LiveVisit(
            booking.id, booking.id, step, title, subtitle, firstName(booking), if (code) booking.startCode else null,
            booking.startAt, live.size - 1, REFRESH_SECONDS,
        )
    }

    private fun stepOf(booking: Booking, now: Instant): TrackingStep = when {
        booking.status == BookingStatus.PENDING_PAYMENT -> TrackingStep.WAITING
        booking.status != BookingStatus.CONFIRMED -> TrackingStep.CANCELLED
        now >= booking.endAt -> TrackingStep.DONE
        now >= booking.startAt -> TrackingStep.IN_PROGRESS
        now >= booking.arrivedAt() -> TrackingStep.ARRIVED
        now >= booking.onTheWayAt() -> TrackingStep.ON_THE_WAY
        else -> TrackingStep.ASSIGNED
    }

    /** From about [START_KM] north-east of the home to its door, at an even pace over the time on the way. */
    private fun pointOnTheWay(booking: Booking, home: LatLng, now: Instant): LatLng {
        val total = (booking.arrivedAt() - booking.onTheWayAt()).inWholeSeconds.toDouble()
        val gone = (now - booking.onTheWayAt()).inWholeSeconds.toDouble().coerceIn(0.0, total)
        val left = 1 - gone / total
        val offset = START_KM / 111.0 / kotlin.math.sqrt(2.0) * left
        return LatLng(home.lat + offset, home.lng + offset)
    }

    private fun words(booking: Booking, step: TrackingStep, now: Instant, w: Words, eta: Int? = null): Pair<String, String> {
        val name = firstName(booking) ?: w.say("tracking.yourProfessional")
        val zone = clock.zone
        fun time(at: Instant) = Labels.time(at.toLocalDateTime(zone).time)
        return when (step) {
            TrackingStep.WAITING -> w.say("tracking.waiting.title") to w.say("tracking.waiting.subtitle")
            TrackingStep.ASSIGNED -> {
                val day = booking.startAt.toLocalDateTime(zone).date
                val today = now.toLocalDateTime(zone).date
                w.say("tracking.assigned.title", "name" to name, "time" to time(booking.startAt)) to
                    if (day == today) w.say("tracking.assigned.subtitle") else w.say("tracking.assigned.onDay", "day" to Labels.day(day, today))
            }
            TrackingStep.ON_THE_WAY -> w.say("tracking.onTheWay.title", "name" to name) to
                (eta?.let { w.say("tracking.onTheWay.eta", "minutes" to it) } ?: w.say("tracking.onTheWay.since", "time" to time(booking.onTheWayAt())))
            TrackingStep.ARRIVED -> w.say("tracking.arrived.title", "name" to name) to
                w.say("tracking.arrived.subtitle", "code" to booking.startCode.orEmpty())
            TrackingStep.IN_PROGRESS -> w.say("tracking.inProgress.title") to w.say("tracking.inProgress.subtitle", "time" to time(booking.endAt))
            TrackingStep.DONE -> w.say("tracking.done.title") to w.say("tracking.done.subtitle", "time" to time(booking.endAt))
            TrackingStep.CANCELLED -> w.say("tracking.cancelled.title") to w.say("tracking.cancelled.subtitle")
        }
    }

    private fun journey(booking: Booking, step: TrackingStep, now: Instant, w: Words): List<JourneyStep> {
        val reached = when (step) {
            TrackingStep.WAITING, TrackingStep.CANCELLED -> -1
            TrackingStep.ASSIGNED -> 0
            TrackingStep.ON_THE_WAY -> 1
            TrackingStep.ARRIVED -> 2
            TrackingStep.IN_PROGRESS -> 3
            TrackingStep.DONE -> 4
        }
        val labels = listOf("accepted", "onTheWay", "arrived", "started", "done").map { w.say("tracking.step.$it") }
        val at = listOf(null, booking.onTheWayAt(), booking.arrivedAt(), booking.startAt, booking.endAt)
        return JourneyKey.entries.mapIndexed { i, key ->
            JourneyStep(key, labels[i], i <= reached, i == reached, if (i <= reached) at[i]?.takeIf { it <= now } else null)
        }
    }

    private fun firstName(booking: Booking): String? = booking.professionalName.substringBefore(' ').takeIf { it.isNotBlank() }

    private fun Booking.onTheWayAt(): Instant = startAt - ON_THE_WAY_BEFORE

    private fun Booking.arrivedAt(): Instant = startAt - ARRIVED_BEFORE

    companion object {
        val ON_THE_WAY_BEFORE = 20.minutes
        val ARRIVED_BEFORE = 2.minutes
        val SOON = 2.hours
        const val START_KM = 3.0
        const val CITY_KMH = 18.0
        const val REFRESH_SECONDS = 10
        const val MOVE_NEEDS_SERVER = "Moving a visit needs the maid-booking server. Here, cancel it and book a new time."
        const val MORE_TIME_NEEDS_SERVER = "More time for a visit needs the maid-booking server."
        const val NOTHING_TO_CHOOSE = "There's nothing to choose for this booking."
    }
}
