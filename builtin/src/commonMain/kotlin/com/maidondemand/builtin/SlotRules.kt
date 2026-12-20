package com.maidondemand.builtin

import com.maidondemand.core.model.Slot

import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.TimeOfDay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import com.maidondemand.core.time.inZone
import kotlinx.datetime.toLocalDateTime

/** A bookable 60-minute visit starting at [start]. */
/**
 * Slot rules, all in IST:
 * - visits last 60 minutes and start on the hour, from 07:00; the last one starts at 20:00 and ends at 21:00;
 * - a slot must start at least [minimumLead] from now (time for the professional to travel);
 * - bookings open for today and the next [BOOKING_WINDOW_DAYS] - 1 days.
 */
class SlotRules(
    private val zone: TimeZone,
    val minimumLead: Duration = 30.minutes,
) {
    /** Every candidate start time on [date] inside the professional's working hours, ignoring bookings. */
    fun candidateStarts(professional: Professional, date: LocalDate): List<Instant> {
        if (date.dayOfWeek in professional.daysOff) return emptyList()
        val first = maxOf(FIRST_START_HOUR, professional.workStartHour)
        val last = minOf(LAST_END_HOUR, professional.workEndHour) - 1
        return (first..last).map { hour -> LocalDateTime(date, LocalTime(hour, 0)).inZone(zone) }
    }

    /**
     * Open slots on [date]: inside working hours, far enough in the future, not taken, and (if given)
     * inside [timeOfDay]. [isTaken] answers for a start time whether someone already holds it.
     */
    fun openSlots(
        professional: Professional,
        date: LocalDate,
        now: Instant,
        timeOfDay: TimeOfDay? = null,
        isTaken: (Instant) -> Boolean,
    ): List<Slot> = candidateStarts(professional, date)
        .filter { start -> start >= now + minimumLead }
        .filter { start -> timeOfDay == null || timeOfDay.contains(start.toLocalDateTime(zone).hour) }
        .filterNot(isTaken)
        .map(::Slot)

    /** Why a requested start time can't be booked, or null if its shape and timing are fine. */
    fun problemWith(start: Instant, now: Instant): SlotProblem? {
        val local = start.toLocalDateTime(zone)
        return when {
            local.minute != 0 || local.second != 0 || local.nanosecond != 0 -> SlotProblem.NOT_ON_THE_HOUR
            local.hour < FIRST_START_HOUR || local.hour > LAST_END_HOUR - 1 -> SlotProblem.OUTSIDE_HOURS
            start < now + minimumLead -> SlotProblem.TOO_SOON
            dateProblem(local.date, now.toLocalDateTime(zone).date) != null -> SlotProblem.OUTSIDE_WINDOW
            else -> null
        }
    }

    /** Whether [date] can be searched today: not in the past and not beyond the booking window. */
    fun dateProblem(date: LocalDate, today: LocalDate): DateProblem? = when {
        date < today -> DateProblem.PAST
        date > lastBookableDate(today) -> DateProblem.TOO_FAR
        else -> null
    }

    fun bookableDates(today: LocalDate): List<LocalDate> =
        (0 until BOOKING_WINDOW_DAYS).map { today.plus(it, DateTimeUnit.DAY) }

    fun lastBookableDate(today: LocalDate): LocalDate = today.plus(BOOKING_WINDOW_DAYS - 1, DateTimeUnit.DAY)

    companion object {
        const val FIRST_START_HOUR = 7
        const val LAST_END_HOUR = 21
        const val BOOKING_WINDOW_DAYS = 7
    }
}

enum class SlotProblem(val message: String) {
    NOT_ON_THE_HOUR("Visits start on the hour."),
    OUTSIDE_HOURS("Visits run between 7 AM and 9 PM."),
    TOO_SOON("That time has passed or is too soon. Pick a later slot."),
    OUTSIDE_WINDOW("Pick a date within the next 7 days."),
}

enum class DateProblem(val message: String) {
    PAST("That date has passed. Pick today or a later date."),
    TOO_FAR("You can book up to 7 days ahead."),
}
