package com.maidondemand.admin

import kotlinx.datetime.LocalTime

/*
 * Reading what admins type into forms: whole numbers, rupees, times and factors. Each throws [FormProblem] with a
 * sentence saying what to type instead. Ranges are the server's to check; these only read.
 */

/** What can't be read in a form, in words for the admin. */
class FormProblem(message: String) : Exception(message)

internal fun whole(text: String, what: String): Int =
    text.trim().removePrefix("₹").replace(",", "").trim().toIntOrNull()
        ?: throw FormProblem("Enter ${what} as a whole number.")

/** A whole number of at least 1, or a [FormProblem] saying so. */
internal fun atLeastOne(text: String, what: String): Int =
    whole(text, what).also { if (it < 1) throw FormProblem("Enter ${what} as 1 or more.") }

internal fun wholes(text: String, what: String): List<Int> =
    text.split(',').map { it.trim().removePrefix("₹") }.filter { it.isNotEmpty() }.map {
        it.toIntOrNull() ?: throw FormProblem("Enter $what as whole rupees separated by commas, like 20, 30, 50.")
    }

private val RUPEES = Regex("""(\d{1,6})(?:\.(\d{1,2}))?""")

/** "20", "₹20", "20.5" or "20.50" to paise. */
internal fun paise(text: String, what: String): Long {
    val match = RUPEES.matchEntire(text.trim().removePrefix("₹").replace(",", "").trim())
        ?: throw FormProblem("Enter $what in rupees, like 20 or 20.50.")
    val fraction = match.groupValues[2].padEnd(2, '0').ifEmpty { "00" }
    return match.groupValues[1].toLong() * 100 + fraction.toLong()
}

private val CLOCK = Regex("""(\d{1,2})(?::(\d{2}))?""")

/** "8", "08:00" or "17:30" to a time of day. */
internal fun clock(text: String, what: String): LocalTime {
    val match = CLOCK.matchEntire(text.trim()) ?: throw FormProblem("Enter $what as a 24-hour time, like 08:00 or 17:30.")
    val hour = match.groupValues[1].toInt()
    val minute = match.groupValues[2].ifEmpty { "0" }.toInt()
    if (hour > 23 || minute > 59) throw FormProblem("Enter $what as a 24-hour time, like 08:00 or 17:30.")
    return LocalTime(hour, minute)
}

internal fun clockText(time: LocalTime) = time.hour.toString().padStart(2, '0') + ":" + time.minute.toString().padStart(2, '0')

internal fun rupeesText(paise: Long) = if (paise % 100 == 0L) (paise / 100).toString() else "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"

private val FACTOR = Regex("""\d{1,2}(?:\.\d{1,3})?""")

/** "1", "0.9" or "1.15" to a number. */
internal fun factor(text: String, what: String): Double {
    val clean = text.trim()
    if (!FACTOR.matches(clean)) throw FormProblem("Enter $what as a number like 0.9 or 1.15.")
    return clean.toDouble()
}

/** Non-blank lines, trimmed. */
internal fun lines(lines: List<String>): List<String> = lines.map { it.trim() }.filter { it.isNotEmpty() }
