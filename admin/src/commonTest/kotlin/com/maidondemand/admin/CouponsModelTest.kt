package com.maidondemand.admin

import com.maidondemand.core.admin.CouponKind
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.Ist
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Setting up and changing coupons from the portal. */
@OptIn(ExperimentalCoroutinesApi::class)
class CouponsModelTest {
    private val api = FakeAdminApi()
    private val clock = object : AppClock {
        override fun now() = FakeAdminApi.NOW
        override val zone = Ist.zone
    }

    @Test
    fun aNewCouponIsSentAsTypedAndEndsWhenPicked() = runTest {
        val model = CouponsModel(api, clock, this)
        model.refresh(); advanceUntilIdle()
        model.open(null)
        model.edit { it.copy(code = "diwali100", title = " ₹100 off ", kind = CouponKind.FLAT, amount = "100", minOrder = "₹499", perCustomer = "2", end = CouponEnd.Month) }
        model.confirm(); advanceUntilIdle()

        assertEquals("coupon(DIWALI100,active=true)", api.calls.last())
        val saved = api.coupons.first()
        assertEquals("₹100 off", saved.title)
        assertEquals(100, saved.amount)
        assertNull(saved.maxDiscount) // only a percent has a most-off
        assertEquals(499, saved.minOrder)
        assertEquals(2, saved.perCustomer)
        assertEquals(FakeAdminApi.NOW + 30.days, saved.validUntil)
        assertEquals("DIWALI100 is set up. Customers can use it now.", model.notice.value)
        assertFalse(model.sheet.value.open)
        assertEquals(2, model.data.value.valueOrNull?.size)
    }

    @Test
    fun switchingOneOffKeepsItsCodeAndEndAndSaysWhatHappensToBookedVisits() = runTest {
        val model = CouponsModel(api, clock, this)
        model.refresh(); advanceUntilIdle()
        val end = FakeAdminApi.NOW + 7.days
        api.coupons[0] = api.coupons[0].copy(validUntil = end)
        model.refresh(); advanceUntilIdle()

        model.open("WELCOME50")
        assertEquals(CouponEnd.Keep, model.form.value.end)
        model.edit { it.copy(code = "CHANGED", active = false) }
        model.confirm(); advanceUntilIdle()

        assertEquals("coupon(WELCOME50,active=false)", api.calls.last())
        assertEquals(end, api.coupons.first().validUntil)
        assertEquals(1, api.coupons.first().perCustomer) // first visit only means once
        assertEquals("WELCOME50 is switched off. Visits already booked keep their discount.", model.notice.value)
    }

    @Test
    fun whatCantBeReadAnAlreadyUsedCodeAndNoChangeAreSaidBeforeAnythingIsSent() = runTest {
        val model = CouponsModel(api, clock, this)
        model.refresh(); advanceUntilIdle()
        val sent = api.calls.size

        model.open(null)
        model.edit { it.copy(code = "W5", title = "Offer", amount = "10") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Use 3 to 20 letters and digits in the code.", model.sheet.value.error)

        model.edit { it.copy(code = "WELCOME50") }
        model.confirm(); advanceUntilIdle()
        assertEquals("There's already a coupon WELCOME50: change that one instead.", model.sheet.value.error)

        model.edit { it.copy(code = "BIG", amount = "120") }
        model.confirm(); advanceUntilIdle()
        assertEquals("A coupon can take off at most 100%.", model.sheet.value.error)

        model.edit { it.copy(amount = "0") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Enter the percent off as 1 or more.", model.sheet.value.error)
        model.close()

        model.open("WELCOME50")
        model.confirm(); advanceUntilIdle()
        assertEquals("Nothing has changed yet.", model.sheet.value.error)
        assertTrue(model.sheet.value.open)
        assertEquals(sent, api.calls.size)
    }

    @Test
    fun theTableSaysWhetherACouponWorksNow() {
        val now = FakeAdminApi.NOW
        val coupon = api.coupons.first()
        assertEquals("50% off, up to ₹150", CouponText.offer(coupon))
        assertEquals("₹100 off", CouponText.offer(coupon.copy(kind = CouponKind.FLAT, amount = 100)))
        assertEquals("Live", CouponText.status(coupon, now).text)
        assertEquals("Off", CouponText.status(coupon.copy(active = false), now).text)
        assertEquals("Ended", CouponText.status(coupon.copy(validUntil = now), now).text)
        assertEquals("Starts later", CouponText.status(coupon.copy(validFrom = now + 1.days), now).text)
    }
}
