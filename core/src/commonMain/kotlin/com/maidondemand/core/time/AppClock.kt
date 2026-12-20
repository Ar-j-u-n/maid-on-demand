package com.maidondemand.core.time

import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/**
 * The app's only source of "now" and of the time zone. Every slot calculation and every date shown
 * goes through this, so the device's own time zone never leaks in, and tests can pin the time.
 */
interface AppClock {
    fun now(): Instant
    val zone: TimeZone
}

object Ist {
    /** India has one zone and no daylight saving: always UTC+05:30. */
    val zone: TimeZone = TimeZoneContext.System.get("Asia/Kolkata")
}

class SystemIstClock(private val clock: Clock = Clock.System) : AppClock {
    override fun now(): Instant = clock.now()
    override val zone: TimeZone = Ist.zone
}

fun AppClock.today(): LocalDate = now().toLocalDateTime(zone).date

/**
 * Wall-clock time in [zone] to an instant. India has no daylight saving, so a gap or overlap can only
 * mean a bug (or a non-IST zone in a test): fail loudly rather than guess.
 */
fun LocalDateTime.inZone(zone: TimeZone): kotlin.time.Instant = toInstant(zone, TransitionHandler.REJECT_TRANSITIONS)
