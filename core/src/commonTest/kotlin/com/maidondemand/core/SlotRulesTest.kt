package com.maidondemand.core

import com.maidondemand.testing.SeedData
import com.maidondemand.core.model.TimeOfDay
import com.maidondemand.testing.DateProblem
import com.maidondemand.testing.SlotProblem
import com.maidondemand.testing.SlotRules
import com.maidondemand.core.time.Ist
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.today
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

class SlotRulesTest {
    private val rules = SlotRules(Ist.zone)
    private val asha = SeedData.professionals.first { it.id == "pro-asha" } // 7-21, no days off
    private val lakshmi = SeedData.professionals.first { it.id == "pro-lakshmi" } // 7-15, Sunday off
    private val monday = LocalDate.parse("2026-12-21")

    @Test
    fun `a full day runs 7 AM to 8 PM starts in IST - i e 01-30 to 14-30 UTC`() {
        val starts = rules.candidateStarts(asha, monday)
        assertEquals(14, starts.size)
        assertEquals(Instant.parse("2026-12-21T01:30:00Z"), starts.first())
        assertEquals(Instant.parse("2026-12-21T14:30:00Z"), starts.last())
        assertEquals("7:00 AM", IstFormat.time(starts.first(), Ist.zone))
        assertEquals("8:00 PM", IstFormat.time(starts.last(), Ist.zone))
    }

    @Test
    fun `slots don't depend on the device time zone`() {
        // Same instants whatever zone the formatter would otherwise use; display always takes the IST zone.
        val starts = rules.candidateStarts(asha, monday)
        val newYork = kotlinx.datetime.TimeZoneContext.System.get("America/New_York")
        assertEquals("7:00 AM", IstFormat.time(starts.first(), Ist.zone))
        assertEquals("8:30 PM", IstFormat.time(starts.first(), newYork)) // what a naive device-zone app would show
    }

    @Test
    fun `working hours and days off narrow the day`() {
        val starts = rules.candidateStarts(lakshmi, monday)
        assertEquals("7:00 AM", IstFormat.time(starts.first(), Ist.zone))
        assertEquals("2:00 PM", IstFormat.time(starts.last(), Ist.zone)) // ends by 3 PM
        assertTrue(rules.candidateStarts(lakshmi, LocalDate.parse("2026-12-20")).isEmpty()) // Sunday
    }

    @Test
    fun `past slots and slots inside the lead time are not open`() {
        val now = ist("2026-12-21", 9, 40) // 9:40 AM: 10:00 is only 20 min away (< 30 min lead)
        val open = rules.openSlots(asha, monday, now) { false }
        assertEquals("11:00 AM", IstFormat.time(open.first().start, Ist.zone))
        val at930 = rules.openSlots(asha, monday, ist("2026-12-21", 9, 30)) { false }
        assertEquals("10:00 AM", IstFormat.time(at930.first().start, Ist.zone)) // exactly 30 min: allowed
    }

    @Test
    fun `taken slots and time-of-day filter`() {
        val taken = setOf(ist("2026-12-22", 16))
        val evening = rules.openSlots(asha, LocalDate.parse("2026-12-22"), MONDAY_9AM, TimeOfDay.EVENING) { it in taken }
        assertEquals(listOf(17, 18, 19, 20), evening.map { IstFormat.time(it.start, Ist.zone).substringBefore(":").toInt() + 12 })
        val morning = rules.openSlots(asha, LocalDate.parse("2026-12-22"), MONDAY_9AM, TimeOfDay.MORNING) { false }
        assertEquals(5, morning.size) // 7, 8, 9, 10, 11
    }

    @Test
    fun `a day that has ended has no open slots`() {
        assertTrue(rules.openSlots(asha, monday, ist("2026-12-21", 20, 45)) { false }.isEmpty())
    }

    @Test
    fun `requested start times are checked`() {
        assertNull(rules.problemWith(ist("2026-12-21", 10), MONDAY_9AM))
        assertEquals(SlotProblem.NOT_ON_THE_HOUR, rules.problemWith(ist("2026-12-21", 10, 30), MONDAY_9AM))
        assertEquals(SlotProblem.OUTSIDE_HOURS, rules.problemWith(ist("2026-12-21", 21), MONDAY_9AM))
        assertEquals(SlotProblem.OUTSIDE_HOURS, rules.problemWith(ist("2026-12-22", 6), MONDAY_9AM))
        assertEquals(SlotProblem.TOO_SOON, rules.problemWith(ist("2026-12-21", 9), MONDAY_9AM))
        assertEquals(SlotProblem.OUTSIDE_WINDOW, rules.problemWith(ist("2026-12-28", 10), MONDAY_9AM))
    }

    @Test
    fun `date window is today plus six days - in IST`() {
        // 23:30 UTC on the 20th is already 05:00 on the 21st in India.
        val clock = TestClock(start = Instant.parse("2026-12-20T23:30:00Z"))
        val today = clock.today()
        assertEquals(LocalDate.parse("2026-12-21"), today)
        assertEquals(DateProblem.PAST, rules.dateProblem(LocalDate.parse("2026-12-20"), today))
        assertNull(rules.dateProblem(LocalDate.parse("2026-12-27"), today))
        assertEquals(DateProblem.TOO_FAR, rules.dateProblem(LocalDate.parse("2026-12-28"), today))
        assertEquals(7, rules.bookableDates(today).size)
    }

    @Test
    fun `formatting`() {
        assertEquals("12:00 PM", IstFormat.clock(12, 0))
        assertEquals("12:00 AM", IstFormat.clock(0, 0))
        assertEquals("Mon, 21 Dec", IstFormat.date(monday))
        assertEquals("Tomorrow", IstFormat.relativeDate(LocalDate.parse("2026-12-22"), monday))
        val start = ist("2026-12-21", 10)
        assertEquals("Today, 10:00 AM – 11:00 AM IST", IstFormat.visit(start, start + 1.hours, Ist.zone, monday))
        assertEquals(30.minutes, rules.minimumLead)
    }
}
