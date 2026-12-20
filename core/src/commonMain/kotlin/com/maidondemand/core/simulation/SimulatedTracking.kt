package com.maidondemand.core.simulation

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.JourneyKey
import com.maidondemand.core.changes.JourneyStep
import com.maidondemand.core.changes.LivePoint
import com.maidondemand.core.changes.LiveVisit
import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.changes.VisitTracking
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Visit tracking without a server, by the server's rules (maid-booking's VisitTracking), for app tests and fakes.
 * A test sets visits up and moves them along ([accept], [onTheWay], [sendLocation], [arrived], [started], [done],
 * [cancel]); [tracking] and [liveVisit] answer as `GET .../tracking` and `GET /me/live-visit` would:
 * ```
 * val sim = SimulatedTracking(clock)
 * sim.accept("bk-1", "occ-1", "Asha", start, end, startCode = "4821", home = LatLng(12.9719, 77.6412))
 * sim.onTheWay("bk-1", "occ-1")
 * sim.sendLocation("bk-1", "occ-1", 12.9352, 77.6245)   // now live: about 15 min away
 * ```
 * A point is taken only while on the way (else [ApiError.Invalid] `not_on_the_way`), is forgotten on any later step,
 * and stops being shown after [freshFor]. The sentences mirror the server's words, for tests only: the real ones
 * always come from the server.
 */
class SimulatedTracking(
    private val clock: AppClock,
    private val freshFor: Duration = 3.minutes,
    private val cityKmh: Double = 18.0,
    private val soon: Duration = 2.hours,
    private val refreshSeconds: Int = 10,
) {

    private class Visit(
        val bookingId: String,
        val visitId: String,
        val professionalName: String?,
        val start: Instant,
        val end: Instant,
        val startCode: String,
        val home: LatLng?,
    ) {
        var step = TrackingStep.ASSIGNED
        var onTheWayAt: Instant? = null
        var arrivedAt: Instant? = null
        var startedAt: Instant? = null
        var doneAt: Instant? = null
        var point: LivePoint? = null
        var reached = 0
    }

    private val visits = linkedMapOf<String, Visit>()

    /** An accepted, paid visit with [professionalName], at a home with [home] as its map point (or none). */
    fun accept(bookingId: String, visitId: String, professionalName: String?, start: Instant, end: Instant,
               startCode: String = "4821", home: LatLng? = null) {
        visits[visitId] = Visit(bookingId, visitId, professionalName, start, end, startCode, home)
    }

    fun onTheWay(bookingId: String, visitId: String) = move(bookingId, visitId) {
        if (step == TrackingStep.ASSIGNED) {
            step = TrackingStep.ON_THE_WAY; onTheWayAt = clock.now(); reached = 1
        }
    }

    fun arrived(bookingId: String, visitId: String) = move(bookingId, visitId) {
        if (step == TrackingStep.ASSIGNED || step == TrackingStep.ON_THE_WAY) {
            val now = clock.now()
            if (onTheWayAt == null) onTheWayAt = now
            step = TrackingStep.ARRIVED; arrivedAt = now; reached = 2
        }
    }

    fun started(bookingId: String, visitId: String) = move(bookingId, visitId) {
        step = TrackingStep.IN_PROGRESS; startedAt = clock.now(); reached = 3
    }

    fun done(bookingId: String, visitId: String) = move(bookingId, visitId) {
        step = TrackingStep.DONE; doneAt = clock.now(); reached = 4
    }

    fun cancel(bookingId: String, visitId: String) = move(bookingId, visitId) { step = TrackingStep.CANCELLED }

    /** As `POST .../location`: only between "On my way" and "I've arrived". */
    fun sendLocation(bookingId: String, visitId: String, lat: Double, lng: Double, accuracyMeters: Double? = null) {
        val visit = find(bookingId, visitId)
        if (visit.step != TrackingStep.ON_THE_WAY) {
            throw ApiError.Invalid("not_on_the_way", "Your location is shared only between On my way and I've arrived.")
        }
        visit.point = LivePoint(LatLng(lat, lng), accuracyMeters, clock.now())
    }

    fun tracking(bookingId: String, visitId: String? = null): VisitTracking {
        val visit = if (visitId != null) find(bookingId, visitId) else current(bookingId)
        val point = visit.point?.takeIf { visit.step == TrackingStep.ON_THE_WAY && fresh(it) }
        val km = if (point != null && visit.home != null) distanceKm(point.position, visit.home) else null
        val eta = km?.let { max(1, ceil(it / cityKmh * 60).toInt()) }
        val (title, subtitle) = words(visit, eta)
        return VisitTracking(
            bookingId = visit.bookingId, visitId = visit.visitId, step = visit.step, title = title, subtitle = subtitle,
            steps = journey(visit), home = visit.home, professionalName = visit.professionalName, location = point,
            live = point != null, distanceKm = km?.let { round(it * 10) / 10 }, etaMinutes = eta,
            refreshSeconds = refreshSeconds,
        )
    }

    fun liveVisit(): LiveVisit? {
        val now = clock.now()
        val live = visits.values.filter {
            when (it.step) {
                TrackingStep.IN_PROGRESS -> true
                TrackingStep.ON_THE_WAY, TrackingStep.ARRIVED -> now < it.end
                TrackingStep.ASSIGNED -> now < it.end && it.start <= now + soon
                else -> false
            }
        }
        val first = live.minWithOrNull(compareBy<Visit>({ -it.step.ordinal }, { it.start })) ?: return null
        val t = tracking(first.bookingId, first.visitId)
        val code = first.step == TrackingStep.ON_THE_WAY || first.step == TrackingStep.ARRIVED
        return LiveVisit(t.bookingId, t.visitId, t.step, t.title, t.subtitle, first.professionalName,
            if (code) first.startCode else null, first.start, live.size - 1, refreshSeconds)
    }

    private fun move(bookingId: String, visitId: String, change: Visit.() -> Unit) {
        val visit = find(bookingId, visitId)
        visit.change()
        if (visit.step != TrackingStep.ON_THE_WAY) visit.point = null
    }

    private fun find(bookingId: String, visitId: String): Visit =
        visits[visitId]?.takeIf { it.bookingId == bookingId } ?: throw ApiError.NotFound("Booking")

    private fun current(bookingId: String): Visit {
        val theirs = visits.values.filter { it.bookingId == bookingId }.ifEmpty { throw ApiError.NotFound("Booking") }
        val now = clock.now()
        return theirs.firstOrNull { it.step in setOf(TrackingStep.IN_PROGRESS, TrackingStep.ARRIVED, TrackingStep.ON_THE_WAY) }
            ?: theirs.filter { it.step == TrackingStep.ASSIGNED && now < it.end }.minByOrNull { it.start }
            ?: theirs.last()
    }

    private fun fresh(point: LivePoint): Boolean = point.recordedAt?.let { clock.now() - it <= freshFor } ?: false

    private fun journey(visit: Visit): List<JourneyStep> {
        val labels = listOf("Accepted", "On the way", "Arrived", "Started", "Done")
        val at = listOf(null, visit.onTheWayAt, visit.arrivedAt, visit.startedAt, visit.doneAt)
        return JourneyKey.entries.mapIndexed { i, key ->
            JourneyStep(key, labels[i], i <= visit.reached, i == visit.reached && visit.step != TrackingStep.CANCELLED,
                if (i <= visit.reached) at[i] else null)
        }
    }

    private fun words(visit: Visit, eta: Int?): Pair<String, String> {
        val name = visit.professionalName ?: "Your professional"
        return when (visit.step) {
            TrackingStep.WAITING -> "Waiting for confirmation" to "We'll show who's coming once it's confirmed"
            TrackingStep.ASSIGNED -> "$name is coming at ${time(visit.start)}" to "We'll show you when they set off"
            TrackingStep.ON_THE_WAY -> "$name is on the way" to
                (eta?.let { "About $it min away" } ?: "On the way since ${time(visit.onTheWayAt)}")
            TrackingStep.ARRIVED -> "$name is at your door" to "Share code ${visit.startCode} to start"
            TrackingStep.IN_PROGRESS -> "Your visit is on" to "Ends around ${time(visit.end)}"
            TrackingStep.DONE -> "Your visit is done" to "Finished at ${time(visit.doneAt)}"
            TrackingStep.CANCELLED -> "This visit was cancelled" to "There's nothing to follow"
        }
    }

    private fun time(at: Instant?): String = at?.let { IstFormat.time(it, clock.zone).lowercase() } ?: ""

    companion object {
        /** Straight-line (haversine) distance, as the server measures it. */
        fun distanceKm(a: LatLng, b: LatLng): Double {
            val rad = kotlin.math.PI / 180
            val dLat = (b.lat - a.lat) * rad
            val dLng = (b.lng - a.lng) * rad
            val h = sin(dLat / 2) * sin(dLat / 2) + cos(a.lat * rad) * cos(b.lat * rad) * sin(dLng / 2) * sin(dLng / 2)
            return 2 * 6371.0088 * asin(min(1.0, sqrt(h)))
        }
    }
}
