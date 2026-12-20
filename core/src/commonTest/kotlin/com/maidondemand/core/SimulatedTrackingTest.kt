package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.JourneyKey
import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.simulation.SimulatedTracking
import com.maidondemand.core.store.LatLng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The fake that app tests follow visits with answers as the server's VisitTracking does. */
class SimulatedTrackingTest {

    private val clock = TestClock()
    private val sim = SimulatedTracking(clock)
    private val home = LatLng(12.9719, 77.6412)

    private fun booked(visitId: String = "occ-1", startIn: kotlin.time.Duration = 1.hours) {
        val start = clock.now() + startIn
        sim.accept("bk-1", visitId, "Asha", start, start + 1.hours, startCode = "4821", home = home)
    }

    @Test
    fun aPointIsTakenOnlyOnTheWayAndShownOnlyWhileFresh() {
        booked()
        assertFailsWith<ApiError.Invalid> { sim.sendLocation("bk-1", "occ-1", 12.9352, 77.6245) }
            .also { assertEquals("not_on_the_way", it.field) }
        assertEquals("Asha is coming at 10:00 am", sim.tracking("bk-1").title)

        sim.onTheWay("bk-1", "occ-1")
        sim.sendLocation("bk-1", "occ-1", 12.9352, 77.6245, 12.0)
        val following = sim.tracking("bk-1")
        assertTrue(following.live)
        assertEquals(4.5, following.distanceKm)
        assertEquals(15, following.etaMinutes)
        assertEquals("About 15 min away", following.subtitle)
        assertEquals(JourneyKey.ON_THE_WAY, following.steps.single { it.current }.key)

        clock.advance(181.seconds)
        val stale = sim.tracking("bk-1")
        assertFalse(stale.live)
        assertNull(stale.location)
        assertEquals("On the way since 9:00 am", stale.subtitle)

        sim.sendLocation("bk-1", "occ-1", 12.9352, 77.6245)
        sim.arrived("bk-1", "occ-1")
        val arrived = sim.tracking("bk-1")
        assertNull(arrived.location)
        assertEquals("Share code 4821 to start", arrived.subtitle)
        assertFailsWith<ApiError.Invalid> { sim.sendLocation("bk-1", "occ-1", 12.9, 77.6) }
    }

    @Test
    fun homeShowsTheVisitNearestTheDoorWithTheCodeOnlyOnceTheyreComing() {
        assertNull(sim.liveVisit())
        booked("occ-1", startIn = 3.hours)
        assertNull(sim.liveVisit())

        booked("occ-2", startIn = 90.minutes)
        assertEquals("occ-2", sim.liveVisit()!!.visitId)
        assertNull(sim.liveVisit()!!.startCode)

        clock.advance(70.minutes)
        sim.onTheWay("bk-1", "occ-1")
        val live = sim.liveVisit()!!
        assertEquals("occ-1", live.visitId)
        assertEquals(TrackingStep.ON_THE_WAY, live.step)
        assertEquals("4821", live.startCode)
        assertEquals(1, live.more)

        sim.cancel("bk-1", "occ-1")
        assertEquals("occ-2", sim.liveVisit()!!.visitId)
        sim.started("bk-1", "occ-2")
        assertEquals(TrackingStep.IN_PROGRESS, sim.liveVisit()!!.step)
        sim.done("bk-1", "occ-2")
        assertNull(sim.liveVisit())
    }
}
