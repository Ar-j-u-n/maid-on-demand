package com.maidondemand.admin

import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.admin.AdminMe
import com.maidondemand.core.admin.AdminRole
import com.maidondemand.core.admin.AreaAccess
import com.maidondemand.core.admin.PartnerPapers
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.partner.IdPhotoInfo
import com.maidondemand.core.partner.PartnerReference
import com.maidondemand.core.ui.Load
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek

/** The Admins page, what each role sees, a professional's papers and an admin's schedule change. */
@OptIn(ExperimentalCoroutinesApi::class)
class AdminTeamAndReviewTest {
    private val api = FakeAdminApi()

    private fun role(role: AdminRole, vararg areas: Pair<AdminArea, AreaAccess>) =
        AdminMe("acc-x", "9000000083", null, role, role.name.lowercase(), areas.toMap())

    @Test
    fun eachRoleSeesOnlyTheSectionsItCanRead() {
        val support = role(
            AdminRole.SUPPORT,
            AdminArea.GENERAL to AreaAccess.READ,
            AdminArea.PROFESSIONALS to AreaAccess.READ,
            AdminArea.CUSTOMERS to AreaAccess.READ,
            AdminArea.BOOKINGS to AreaAccess.READ,
            AdminArea.BOOKING_NOTES to AreaAccess.CHANGE,
        )
        assertEquals(
            listOf(Section.Dashboard, Section.Partners, Section.Customers, Section.Bookings, Section.Activity),
            support.sections(),
        )
        assertTrue(support.canChange(AdminArea.BOOKING_NOTES))
        assertFalse(support.canChange(AdminArea.BOOKINGS))

        val owner = role(AdminRole.OWNER, *AdminArea.entries.map { it to AreaAccess.CHANGE }.toTypedArray())
        assertEquals(Section.entries, owner.sections())
        assertEquals(AdminArea.ADMINS, Section.Admins.area)
        assertEquals(AdminArea.GENERAL, Section.Activity.area)
    }

    @Test
    fun anAdminIsAddedOnlyWithANumberANameAndARole() = runTest {
        val model = AdminsModel(api, this)
        model.refresh(); advanceUntilIdle()

        model.open(AdminsSheet.Add)
        model.edit { it.copy(mobile = "12345", name = "Priya") }
        model.confirm()
        assertEquals("Enter a 10-digit mobile number.", model.sheet.value.error)
        model.edit { it.copy(mobile = "+91 90000 00084") }
        model.confirm()
        assertEquals("Pick a role.", model.sheet.value.error)
        assertTrue(api.calls.none { it.startsWith("addAdmin") })

        model.edit { it.copy(role = AdminRole.SUPPORT) }
        model.confirm(); advanceUntilIdle()

        assertEquals("addAdmin(+91 90000 00084,Priya,SUPPORT)", api.calls.last())
        assertEquals("Priya can sign in now, with the Support role.", model.notice.value)
        assertEquals(3, model.data.value.valueOrNull?.members?.size)
        assertFalse(model.sheet.value.open)
    }

    @Test
    fun theLastOwnerKeepsTheirRoleAndNobodyRemovesThemselves() = runTest {
        val model = AdminsModel(api, this)
        model.refresh(); advanceUntilIdle()
        val owner = api.team.first { it.you }
        val finance = api.team.first { !it.you }

        model.open(AdminsSheet.Remove(owner))
        assertEquals("You can't remove yourself. Ask another owner.", model.sheet.value.error)
        model.confirm(); advanceUntilIdle()
        assertTrue(api.calls.none { it.startsWith("removeAdmin") })
        model.close()

        model.open(AdminsSheet.ChangeRole(owner))
        model.confirm()
        assertEquals("They already have the Owner role.", model.sheet.value.error)
        model.edit { it.copy(role = AdminRole.SUPPORT) }
        model.confirm(); advanceUntilIdle()
        assertEquals("Add another owner before changing the last owner's role.", model.sheet.value.error)
        assertTrue(model.sheet.value.open)
        model.close()

        model.open(AdminsSheet.Remove(finance))
        assertNull(model.sheet.value.error)
        model.confirm(); advanceUntilIdle()
        assertEquals("removeAdmin(acc-fin)", api.calls.last())
        assertEquals(listOf("acc-owner"), model.data.value.valueOrNull?.members?.map { it.accountId })
    }

    @Test
    fun theIdPhotoIsFetchedOnlyWhenAnAdminAsksToSeeIt() = runTest {
        api.papers["pro-new"] = PartnerPapers(
            IdPhotoInfo("image/png", 2048, FakeAdminApi.NOW),
            listOf(PartnerReference("Kavya Rao", "9000000071")),
            "meena@okaxis",
        )
        api.photo = byteArrayOf(1, 2, 3)
        val model = PapersModel(api, this, "pro-new")
        model.refresh(); advanceUntilIdle()

        assertEquals("meena@okaxis", model.data.value.valueOrNull?.upiId)
        assertNull(model.photo.value)
        assertTrue(api.calls.none { it.startsWith("idPhoto") })

        model.showPhoto(); advanceUntilIdle()
        assertContentEquals(byteArrayOf(1, 2, 3), (model.photo.value as Load.Ready).value)
        model.showPhoto(); advanceUntilIdle() // already shown: not fetched (or logged) again
        assertEquals(1, api.calls.count { it == "idPhoto(pro-new)" })

        model.hidePhoto()
        assertNull(model.photo.value)
    }

    @Test
    fun aScheduleChangeNeedsAReasonAndValidPricesThenIsSaved() = runTest {
        var saved = 0
        val model = ScheduleModel(api, this, "pro-asha", onSaved = { saved++ })
        val asha = Professional(
            id = "pro-asha", name = "Asha Nair", cityId = "bengaluru", area = "Indiranagar", rating = 4.8, reviewCount = 10,
            experienceYears = 5, languages = emptyList(), bio = "", prices = mapOf(ServiceType.CLEANING to 449),
            workStartHour = 7, workEndHour = 21, daysOff = setOf(DayOfWeek.SUNDAY), openToBoosts = false,
        )
        model.open(asha)
        assertEquals("449", model.form.value.prices[ServiceType.CLEANING])
        assertEquals(6, model.form.value.days.size)

        model.edit { it.withFrom(9).toggleDay(DayOfWeek.SUNDAY).toggleService(ServiceType.COOKING).copy(openToBoosts = true) }
        model.confirm()
        assertEquals("Say why: it goes in the activity log, and the professional sees the change.", model.sheet.value.error)

        model.edit { it.copy(reason = "They asked by phone", prices = it.prices + (ServiceType.COOKING to "50")) }
        model.confirm(); advanceUntilIdle()
        assertEquals("Prices must be between ₹100 and ₹5,000 a visit.", model.sheet.value.error)
        model.edit { it.copy(prices = it.prices + (ServiceType.COOKING to "")) }
        model.confirm(); advanceUntilIdle()
        assertEquals("Enter the cooking price as a whole number.", model.sheet.value.error)
        assertNull(api.scheduleSaved)

        model.edit { it.copy(prices = it.prices + (ServiceType.COOKING to "425")) }
        model.confirm(); advanceUntilIdle()

        val (schedule, reason) = api.scheduleSaved!!
        assertEquals("They asked by phone", reason)
        assertEquals(9, schedule.fromHour)
        assertEquals(7, schedule.days.size)
        assertEquals(mapOf(ServiceType.CLEANING to 449, ServiceType.COOKING to 425), schedule.prices)
        assertTrue(schedule.openToBoosts)
        assertEquals(1, saved)
        assertFalse(model.sheet.value.open)
        assertTrue(model.notice.value!!.startsWith("Saved."))
    }
}
