package com.maidondemand.admin

import com.maidondemand.core.support.CaseStatus

import com.maidondemand.core.admin.AdminSignIn
import com.maidondemand.core.admin.PartnerStatus
import com.maidondemand.core.storage.InMemoryKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.LocalDate

class NavigationTest {
    @Test
    fun everyPageSurvivesARoundTripThroughTheAddressBar() {
        val pages = listOf(
            Page.Dashboard,
            Page.Partners(),
            Page.Partners(PartnerStatus.APPLIED),
            Page.Partner("pro-asha"),
            Page.Customers,
            Page.Customer("0b6c2f0e-1d2a-4c55-9a1e-2f3c4d5e6f70"),
            Page.Bookings(),
            Page.Bookings(LocalDate(2026, 12, 21)),
            Page.Booking("d875955b-aaaa-bbbb-cccc-000000000000"),
            Page.Support(),
            Page.Support(null),
            Page.Support(CaseStatus.REJECTED),
            Page.Catalogue,
            Page.Coupons,
            Page.GiftCards,
            Page.Rules,
            Page.RuleVersion(3),
            Page.Activity,
            Page.Admins,
        )
        for (page in pages) {
            assertEquals(page, Page.parse("#" + page.path))
        }
    }

    @Test
    fun anythingUnknownOrMalformedOpensASafePage() {
        assertEquals(Page.Dashboard, Page.parse(""))
        assertEquals(Page.Dashboard, Page.parse("#/nowhere"))
        assertEquals(Page.Partners(null), Page.parse("#/partners?status=bogus"))
        assertEquals(Page.Bookings(null), Page.parse("#/bookings?day=not-a-date"))
        // An id with characters no id has is ignored rather than sent to the server.
        assertEquals(Page.Customers, Page.parse("#/customers/<script>"))
        assertEquals(Page.Rules, Page.parse("#/rules/0"))
        assertEquals(Page.Rules, Page.parse("#/rules/v2"))
        assertEquals(Page.Support(CaseStatus.OPEN), Page.parse("#/support?status=bogus"))
    }

    @Test
    fun theNavigatorFollowsTheBackButton() {
        val location = MemoryLocation("#/dashboard")
        val navigator = Navigator(location)
        navigator.open(Page.Partner("pro-asha"))
        assertEquals("#/partners/pro-asha", location.history.last())

        navigator.open(Page.Partner("pro-asha"))
        assertEquals(2, location.history.size)

        navigator.back()
        assertEquals(Page.Dashboard, navigator.page.value)
    }

    @Test
    fun theSessionIsKeptAndCleared() {
        val store = InMemoryKeyValueStore()
        AdminSession(store).save(AdminSignIn("tok", "acc-admin", "9000000099", null))

        val reloaded = AdminSession(store)
        assertEquals("tok", reloaded.token())
        assertEquals("9000000099", reloaded.current.value?.mobile)

        reloaded.clear()
        assertNull(AdminSession(store).token())
    }
}
