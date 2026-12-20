package com.maidondemand.builtin

import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlinx.datetime.DateTimeUnit

/**
 * How the server writes numbers for the app to show as they are (maid-booking's `Labels`): money as `₹47` or
 * `₹54.62` with Indian digit grouping, ratings as `4.9 (74.4k)`, lengths as `30 mins`, times as `9:30 am`, days as
 * `Today`, `Tomorrow` or `Wed, 23 Dec`.
 */
internal object Labels {

    /** Whole rupees without decimals, otherwise to the paisa. */
    fun rupees(paise: Long): String {
        val sign = if (paise < 0) "-" else ""
        val value = abs(paise)
        val whole = value / 100
        val rest = value % 100
        return sign + "₹" + group(whole.toString()) + if (rest == 0L) "" else "." + rest.toString().padStart(2, '0')
    }

    fun rupees(rupees: Int): String = rupees(rupees * 100L)

    /** `4.8 (2.1k)`; without ratings, just the number. */
    fun rating(rating: Double, count: Int): String {
        val value = oneDecimal(rating)
        return if (count <= 0) value else "$value (${count(count.toLong())})"
    }

    /** 950, 2.1k, 74.4k, 1.2M. */
    fun count(count: Long): String = when {
        count < 1000 -> count.toString()
        count < 1_000_000 -> trimmed(count / 1000.0) + "k"
        else -> trimmed(count / 1_000_000.0) + "M"
    }

    /** `#C2C8593B`: what a customer reads out to support. */
    fun reference(id: String): String = "#" + id.filter(Char::isLetterOrDigit).uppercase().take(8)

    /** `30 mins`, `1 min`. */
    fun minutes(minutes: Int): String = "$minutes " + if (minutes == 1) "min" else "mins"

    /** `9:30 am`, `12:00 pm`. */
    fun time(time: LocalTime): String {
        val hour = if (time.hour % 12 == 0) 12 else time.hour % 12
        return "$hour:" + time.minute.toString().padStart(2, '0') + if (time.hour < 12) " am" else " pm"
    }

    /** `7 am`, or `7:30 am` when not on the hour. */
    fun hour(time: LocalTime): String {
        if (time.minute != 0) return time(time)
        val hour = if (time.hour % 12 == 0) 12 else time.hour % 12
        return "$hour" + if (time.hour < 12) " am" else " pm"
    }

    /** `Today`, `Tomorrow`, else `Wed, 23 Dec`. */
    fun day(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.plus(1, DateTimeUnit.DAY) -> "Tomorrow"
        else -> "${dayName(date.dayOfWeek)}, ${date.day} ${monthName(date.month)}"
    }

    /** `1 visit`, `3 visits`. */
    fun plural(count: Long, one: String, many: String): String = "$count " + if (count == 1L) one else many

    fun plural(count: Int, one: String, many: String): String = plural(count.toLong(), one, many)

    /** `Monday`. */
    fun weekday(day: DayOfWeek): String = day.name.lowercase().replaceFirstChar(Char::uppercase)

    private fun dayName(day: DayOfWeek): String = weekday(day).take(3)

    private fun monthName(month: Month): String = month.name.lowercase().replaceFirstChar(Char::uppercase).take(3)

    /** Groups as 1,25,000: the last three digits, then twos. */
    private fun group(digits: String): String {
        if (digits.length <= 3) return digits
        val head = digits.dropLast(3)
        val pairs = head.reversed().chunked(2).joinToString(",").reversed()
        return pairs + "," + digits.takeLast(3)
    }

    private fun oneDecimal(value: Double): String {
        val tenths = (value * 10).roundToLong()
        return "${tenths / 10}.${abs(tenths % 10)}"
    }

    /** One decimal place, without a trailing `.0`: 2.1, 74.4, 3. */
    private fun trimmed(value: Double): String = oneDecimal(value).removeSuffix(".0")
}
