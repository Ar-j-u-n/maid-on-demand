package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.release.AppKind
import com.maidondemand.core.release.AppPlatform
import com.maidondemand.core.release.AppRelease
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.RecordingUpdater
import com.maidondemand.core.release.ReleaseApi
import com.maidondemand.core.release.UpdateChecker
import com.maidondemand.core.release.UpdateChecker.ByHand
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.core.storage.InMemoryKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.test.runTest

/** Soft and hard updates: when to ask, what to show, and what "Later" remembers. */
class UpdateCheckerTest {

    private val installed = InstalledApp(AppKind.CUSTOMER, AppPlatform.ANDROID, "1.0", 5)

    /** Answers with [answer] (null: throws, as an unreachable server does), counting the calls. */
    private class Backend(var answer: AppRelease?) : ReleaseApi {
        var calls = 0
        val asked = mutableListOf<InstalledApp>()
        override suspend fun release(installed: InstalledApp): AppRelease {
            calls++
            asked += installed
            return answer ?: throw ApiError.Offline()
        }
    }

    private fun release(latest: Int, minimum: Int, update: UpdateKind) = AppRelease(
        latestVersion = "1.$latest", latestBuild = latest, minimumBuild = minimum, update = update,
        storeUrl = "https://play.google.com/store/apps/details?id=com.maidondemand.app",
    )

    private val clock = TestClock()
    private val store = InMemoryKeyValueStore()
    private val updater = RecordingUpdater(installed)
    private var pretend: UpdateKind? = null

    private fun checker(backend: ReleaseApi) =
        UpdateChecker(backend, updater, store, clock, simulated = { pretend }, every = 4.hours)

    @Test
    fun theBackendIsAskedAboutThisBuildAndItsAnswerSaysWhatToShow() = runTest {
        val backend = Backend(release(5, 1, UpdateKind.NONE))
        val updates = checker(backend)
        updates.checkIfDue()
        assertEquals(listOf(installed), backend.asked)
        assertEquals(UpdateKind.NONE, updates.state.value.prompt)
        assertFalse(updates.state.value.blocking)

        backend.answer = release(6, 1, UpdateKind.SOFT)
        updates.checkNow()
        assertEquals(UpdateKind.SOFT, updates.state.value.prompt)
        assertFalse(updates.state.value.blocking, "a soft update leaves the app usable")

        backend.answer = release(9, 6, UpdateKind.HARD)
        updates.checkNow()
        assertEquals(UpdateKind.HARD, updates.state.value.prompt)
        assertTrue(updates.state.value.blocking, "a hard update puts the app out of reach")
        updates.update()
        assertEquals(listOf(9), updater.started.map { it.latestBuild })
    }

    @Test
    fun laterHidesThatReleaseUntilANewerOneIsOut() = runTest {
        val backend = Backend(release(6, 1, UpdateKind.SOFT))
        val updates = checker(backend)
        updates.checkIfDue()
        updates.later()
        assertEquals(UpdateKind.NONE, updates.state.value.prompt)

        // The same release again, from a new checker (the app restarted): still put off.
        val again = checker(backend)
        again.checkIfDue()
        assertEquals(UpdateKind.NONE, again.state.value.prompt)

        backend.answer = release(7, 1, UpdateKind.SOFT)
        clock.advance(5.hours)
        again.checkIfDue()
        assertEquals(UpdateKind.SOFT, again.state.value.prompt)
    }

    @Test
    fun aHardUpdateCantBePutOff() = runTest {
        val updates = checker(Backend(release(9, 6, UpdateKind.HARD)))
        updates.checkIfDue()
        updates.later()
        assertEquals(UpdateKind.HARD, updates.state.value.prompt)
    }

    @Test
    fun checkingByHandShowsAPutOffReleaseAndSaysHowItWent() = runTest {
        val backend = Backend(release(6, 1, UpdateKind.SOFT))
        val updates = checker(backend)
        updates.checkIfDue()
        updates.later()
        updates.checkNow()
        assertEquals(UpdateKind.SOFT, updates.state.value.prompt)
        assertEquals(ByHand.IDLE, updates.state.value.byHand)

        backend.answer = release(5, 1, UpdateKind.NONE)
        updates.checkNow()
        assertEquals(ByHand.UP_TO_DATE, updates.state.value.byHand)

        backend.answer = null
        assertNull(updates.checkNow())
        assertEquals(ByHand.FAILED, updates.state.value.byHand)
    }

    @Test
    fun atStartAndBackOnScreenItAsksAtMostEveryFewHours() = runTest {
        val backend = Backend(release(5, 1, UpdateKind.NONE))
        val updates = checker(backend)
        updates.checkIfDue()
        clock.advance(1.hours)
        updates.checkIfDue()
        assertEquals(1, backend.calls)
        clock.advance(3.hours)
        updates.checkIfDue()
        assertEquals(2, backend.calls)
    }

    @Test
    fun aFailedCheckNeverHoldsTheAppUpAndChangesNothing() = runTest {
        val backend = Backend(release(6, 1, UpdateKind.SOFT))
        val updates = checker(backend)
        updates.checkIfDue()
        backend.answer = null
        clock.advance(5.hours)
        updates.checkIfDue()
        assertEquals(UpdateKind.SOFT, updates.state.value.prompt)
        assertEquals(6, updates.state.value.release?.latestBuild)

        // Never asked successfully: nothing to show, and the next start asks again.
        val fresh = checker(Backend(null))
        fresh.checkIfDue()
        assertEquals(UpdateKind.NONE, fresh.state.value.prompt)
        assertNull(fresh.state.value.release)
    }

    @Test
    fun theDeveloperMenusPretendUpdateWorksOfflineAndCanBeLeft() = runTest {
        val backend = Backend(null)
        val updates = checker(backend)
        pretend = UpdateKind.HARD
        updates.checkNow()
        val shown = updates.state.value
        assertEquals(UpdateKind.HARD, shown.prompt)
        assertTrue(shown.pretend)
        assertEquals(6, shown.release?.latestBuild)
        assertEquals(6, shown.release?.minimumBuild)
        assertEquals("1.0.1", shown.release?.latestVersion)

        updates.endPretend()
        assertEquals(UpdateKind.NONE, updates.state.value.prompt)

        pretend = UpdateKind.SOFT
        backend.answer = release(5, 1, UpdateKind.NONE)
        updates.checkNow()
        assertEquals(UpdateKind.SOFT, updates.state.value.prompt)
        assertNull(updates.state.value.release?.title)

        // A real answer is never ended by the developer menu.
        pretend = null
        backend.answer = release(9, 6, UpdateKind.HARD)
        updates.checkNow()
        assertFalse(updates.state.value.pretend)
        updates.endPretend()
        assertEquals(UpdateKind.HARD, updates.state.value.prompt)
    }
}
