package com.maidondemand.core.time

import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

/** Formats instants and dates for display, always in the zone it is given (IST in the app). */
object IstFormat {
    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun dayShort(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "Mon"
        DayOfWeek.TUESDAY -> "Tue"
        DayOfWeek.WEDNESDAY -> "Wed"
        DayOfWeek.THURSDAY -> "Thu"
        DayOfWeek.FRIDAY -> "Fri"
        DayOfWeek.SATURDAY -> "Sat"
        DayOfWeek.SUNDAY -> "Sun"
    }

    /** "7:00 AM", "12:00 PM", "8:30 PM". */
    fun time(instant: Instant, zone: TimeZone): String {
        val t = instant.toLocalDateTime(zone)
        return clock(t.hour, t.minute)
    }

    fun clock(hour: Int, minute: Int): String {
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        val suffix = if (hour < 12) "AM" else "PM"
        return "$h12:${minute.toString().padStart(2, '0')} $suffix"
    }

    /** "Mon, 22 Dec". */
    fun date(date: LocalDate): String = "${dayShort(date.dayOfWeek)}, ${date.day} ${months[date.month.number - 1]}"

    /** "Mon, 22 Dec 2026". */
    fun dateWithYear(date: LocalDate): String = "${date(date)} ${date.year}"

    /** "Today", "Tomorrow" or "Mon, 22 Dec". */
    fun relativeDate(date: LocalDate, today: LocalDate): String = when (today.daysUntil(date)) {
        0 -> "Today"
        1 -> "Tomorrow"
        else -> date(date)
    }

    /** "Mon, 22 Dec, 10:00 AM – 11:00 AM IST". */
    fun visit(start: Instant, end: Instant, zone: TimeZone, today: LocalDate? = null): String {
        val day = start.toLocalDateTime(zone).date
        val dayText = if (today != null) relativeDate(day, today) else date(day)
        return "$dayText, ${time(start, zone)} – ${time(end, zone)} IST"
    }
}
