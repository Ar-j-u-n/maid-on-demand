package com.maidondemand.admin

import com.maidondemand.core.admin.SignedInDevice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** The Devices card on a customer's or professional's page: what it lists, and signing one phone out. */
@OptIn(ExperimentalCoroutinesApi::class)
class DevicesModelTest {
    private val api = FakeAdminApi()

    @Test
    fun signingOutOnePhoneLeavesTheOthersAndSaysSo() = runTest {
        val model = DevicesModel(api, this, "acc-1")
        model.refresh(); advanceUntilIdle()
        val pixel = model.data.value.valueOrNull!!.first { it.id == "dev-pixel" }

        model.askToSignOut(pixel)
        assertTrue(model.sheet.value.open)
        model.confirm(); advanceUntilIdle()

        assertEquals("signOutDevice(acc-1,dev-pixel)", api.calls.last())
        assertEquals(listOf("dev-iphone"), model.data.value.valueOrNull?.map { it.id })
        assertEquals("Signed out on Google Pixel 8. They need to sign in again on it.", model.notice.value)
        assertFalse(model.sheet.value.open)
    }

    @Test
    fun aRefusalStaysInTheSheet() = runTest {
        val model = DevicesModel(api, this, "acc-1")
        model.refresh(); advanceUntilIdle()
        model.askToSignOut(model.data.value.valueOrNull!!.first())
        api.refuseNext = "Already signed out"

        model.confirm(); advanceUntilIdle()

        assertTrue(model.sheet.value.open)
        assertEquals("Already signed out", model.sheet.value.error)
        assertEquals(2, model.data.value.valueOrNull?.size)
    }

    @Test
    fun aPhoneIsNamedByItsModelAndDescribedWithWhatTheAppSaid() {
        val pixel = SignedInDevice("d", "partner", "1.2", 7, "android", "15", "samsung SM-S911B", "en-IN",
            "Asia/Kolkata", "1f0e5d4c-3b2a-4918-8776-655443322110", FakeAdminApi.NOW, FakeAdminApi.NOW)

        assertEquals("samsung SM-S911B", Labels.deviceName(pixel))
        assertEquals(
            "Partner app 1.2 (7), Android 15, en-IN, Asia/Kolkata. Last seen ${Labels.dateTime(FakeAdminApi.NOW)} IST, install 1f0e5d4c",
            Labels.deviceDetail(pixel),
        )
    }

    @Test
    fun anOlderAppThatSaidNothingStillGetsAName() {
        val old = SignedInDevice("d", null, null, null, null, null, null, null, null, null, FakeAdminApi.NOW, null)

        assertEquals("Phone with an older app", Labels.deviceName(old))
        assertEquals("Last seen ${Labels.dateTime(FakeAdminApi.NOW)} IST", Labels.deviceDetail(old))
        assertEquals("iOS phone", Labels.deviceName(old.copy(platform = "ios")))
    }
}
