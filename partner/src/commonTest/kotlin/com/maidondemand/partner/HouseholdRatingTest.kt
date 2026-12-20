package com.maidondemand.partner

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.partner.HouseholdRatingApi
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/** The professional rating a household after a visit: once, with stars, and only admins see it. */
@OptIn(ExperimentalCoroutinesApi::class)
class HouseholdRatingTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private class FakeApi : HouseholdRatingApi {
        val rated = mutableListOf("occ-old")
        val sent = mutableListOf<Triple<String, Int, String>>()

        override suspend fun householdRated(maidId: String): List<String> = rated.toList()

        override suspend fun rateHousehold(bookingId: String, visitId: String, stars: Int, note: String) {
            if (visitId in rated) throw ApiError.Invalid("rating", "You've already rated this household for that visit.")
            rated += visitId
            sent += Triple(visitId, stars, note)
        }
    }

    @Test
    fun aRatingNeedsStarsIsSentOnceAndThenShowsAsRated() = runTest(dispatcher) {
        val api = FakeApi()
        val vm = HouseholdRatingViewModel(api, "pro-asha", "bk-1")
        advanceUntilIdle()
        assertEquals(setOf("occ-old"), vm.state.value.rated)

        vm.open()
        vm.send("occ-1") // no stars yet
        advanceUntilIdle()
        assertTrue(api.sent.isEmpty())

        vm.setStars(4)
        vm.setNote("Friendly family")
        vm.send("occ-1")
        vm.send("occ-1") // a double tap is ignored
        advanceUntilIdle()
        assertEquals(listOf(Triple("occ-1", 4, "Friendly family")), api.sent)
        assertTrue("occ-1" in vm.state.value.rated)
        assertFalse(vm.state.value.open)
    }

    @Test
    fun aRefusalIsShownInTheSheet() = runTest(dispatcher) {
        val api = FakeApi()
        val vm = HouseholdRatingViewModel(api, "pro-asha", "bk-1")
        advanceUntilIdle()
        vm.open()
        vm.setStars(2)
        vm.send("occ-old")
        advanceUntilIdle()
        assertEquals("You've already rated this household for that visit.", vm.state.value.error)
        assertTrue(vm.state.value.open)
    }
}
