package com.maidondemand.builtin

import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.Professional
import com.maidondemand.core.time.AppClock
import kotlin.time.Instant
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime

/**
 * Every professional's diary: when they are busy and when they are free. Busy means a live booking (paid, or held and
 * not lapsed) or an hour taken by imaginary other customers ([otherCustomersLoad] percent of hours, the same ones on
 * every run and platform), so the calendar looks lived-in. Free also means working then.
 *
 * Not locked itself: [BuiltInServer] calls it with its lock held.
 */
internal class Diary(
    private val records: ServerRecords,
    private val clock: AppClock,
    private val otherCustomersLoad: Int,
) {
    /** A one-hour visit from [start] would clash with something the professional already has. */
    fun isTaken(professionalId: String, start: Instant): Boolean = isBusy(professionalId, start, start + Booking.VISIT_LENGTH)

    /** [pro] works from [start] to [end] and has nothing else from [freeFrom] (to travel there) to [end]. */
    fun isFree(pro: Professional, freeFrom: Instant, start: Instant, end: Instant): Boolean =
        worksDuring(pro, start, end) && !isBusy(pro.id, freeFrom, end)

    /** The professional has a live booking, or another customer's visit, somewhere in [from, until). */
    private fun isBusy(professionalId: String, from: Instant, until: Instant): Boolean {
        val now = clock.now()
        return records.state.bookings.any { it.professionalId == professionalId && it.holdsSlot(now) && it.startAt < until && from < it.endAt } ||
            (from.toEpochMilliseconds() / HOUR..(until.toEpochMilliseconds() - 1) / HOUR).any { takenByOthers(professionalId, it) }
    }

    /** On a working day, inside their hours and the service hours (7 am to 9 pm), start to end on the same day. */
    private fun worksDuring(pro: Professional, start: Instant, end: Instant): Boolean {
        val from = start.toLocalDateTime(clock.zone)
        val until = end.toLocalDateTime(clock.zone)
        if (from.date.dayOfWeek in pro.daysOff) return false
        val open = LocalTime(maxOf(SlotRules.FIRST_START_HOUR, pro.workStartHour), 0)
        val close = minOf(SlotRules.LAST_END_HOUR, pro.workEndHour)
        val endsInTime = until.date == from.date && (until.hour < close || (until.hour == close && until.minute == 0 && until.second == 0))
        return from.time >= open && endsInTime
    }

    /** Deterministic "other customers" load: the same hours are always busy, on every run and platform. */
    private fun takenByOthers(professionalId: String, hourIndex: Long): Boolean {
        val hash = (professionalId.hashCode().toLong() * 31 + hourIndex * 2_654_435_761L).mod(100L)
        return hash < otherCustomersLoad
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
