package com.maidondemand.app

import androidx.lifecycle.SavedStateHandle
import com.maidondemand.app.feature.pass.PassViewModel
import com.maidondemand.app.feature.bookings.BookingDetailViewModel
import com.maidondemand.app.feature.cart.CartViewModel
import com.maidondemand.app.feature.place.PlaceViewModel
import com.maidondemand.core.location.PlaceFinder
import com.maidondemand.core.store.LatLng
import com.maidondemand.app.feature.money.AmountProblem
import com.maidondemand.app.feature.money.CodeApplied
import com.maidondemand.app.feature.money.MoneyViewModel
import com.maidondemand.app.feature.money.TopUpDone
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Money: adding to it, a friend's code, paying with it at checkout, and refunds into it. */
class MoneyFlowsTest : ViewModelTest() {

    private fun money(app: TestApp, saved: SavedStateHandle = SavedStateHandle()) =
        MoneyViewModel(app.graph.wallets, app.graph.ids, saved)

    @Test
    fun `adding money takes the middle chip by default - adds once on a double tap - and shows the bonus`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val vm = money(app)
        advanceUntilIdle()
        assertEquals(0, vm.state.value.wallet.valueOrNull?.totalPaise)
        assertEquals(500, vm.state.value.amount)
        assertEquals(2_500, vm.state.value.bonusPaise)

        vm.addMoney()
        vm.addMoney()
        advanceUntilIdle()
        assertEquals(52_500, vm.state.value.wallet.valueOrNull?.totalPaise)
        assertEquals(TopUpDone(500, 2_500, 15), vm.state.value.added)
        assertEquals(52_500, app.graph.wallets.wallet().totalPaise)
    }

    @Test
    fun `pulling Money down shows the spinner until both the balance and the invite reward are back`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val vm = money(app)
        advanceUntilIdle()

        vm.pull()
        assertTrue(vm.state.value.refreshing)
        advanceUntilIdle()
        assertFalse(vm.state.value.refreshing)
        assertEquals(0, vm.state.value.wallet.valueOrNull?.totalPaise)
        assertNotNull(vm.state.value.referral?.valueOrNull)
    }

    @Test
    fun `a typed amount is checked before anything is sent`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val vm = money(app)
        advanceUntilIdle()
        vm.onCustomAmountChange("50")
        assertEquals(AmountProblem.OUT_OF_RANGE, vm.state.value.amountProblem)
        assertFalse(vm.state.value.canAdd)
        vm.addMoney()
        advanceUntilIdle()
        assertEquals(0, app.graph.wallets.wallet().totalPaise)

        vm.onCustomAmountChange("1,2a00") // digits only
        assertEquals(1200, vm.state.value.amount)
        vm.addMoney()
        advanceUntilIdle()
        assertEquals(126_000, app.graph.wallets.wallet().totalPaise)
        assertEquals("", vm.state.value.customAmount)
    }

    @Test
    fun `a decline adds nothing and a lost answer is retried with the same key - never added twice`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val vm = money(app)
        advanceUntilIdle()

        app.graph.simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        vm.addMoney()
        advanceUntilIdle()
        assertNotNull(vm.state.value.topUpError)
        assertFalse(vm.state.value.topUpUncertain)
        assertEquals(0, app.graph.wallets.wallet().totalPaise)

        app.graph.simulation.setFailure(Failure.TIMEOUT, FailureMode.ONCE) // the server adds it, the answer is lost
        vm.addMoney()
        advanceUntilIdle()
        assertEquals(52_500, vm.state.value.wallet.valueOrNull?.totalPaise)
        assertEquals(52_500, app.graph.wallets.wallet().totalPaise)
    }

    @Test
    fun `a top-up cut off by process death is resent with its key on return`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        app.graph.wallets.topUp(500, PaymentMethod.UPI, "key-1") // it reached the server before the app died
        val saved = SavedStateHandle(mapOf("top_up_pending" to "key-1#500|UPI"))

        val vm = money(app, saved.afterProcessDeath())
        advanceUntilIdle()
        assertEquals(52_500, vm.state.value.wallet.valueOrNull?.totalPaise)
        assertEquals(52_500, app.graph.wallets.wallet().totalPaise)
        assertNotNull(vm.state.value.added)
    }

    @Test
    fun `a new customer uses a friend's code once`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        app.graph.book() // a paid visit unlocks the code
        val code = assertNotNull(app.graph.wallets.referral().code)
        app.graph.session.logout()
        app.graph.session.signInForTest("9123456780")

        val vm = money(app)
        advanceUntilIdle()
        assertTrue(vm.state.value.referral?.valueOrNull?.canUseCode == true)
        vm.onCodeChange(code.lowercase())
        vm.applyCode()
        advanceUntilIdle()
        assertEquals(5_000, vm.state.value.wallet.valueOrNull?.bonusPaise)
        assertEquals(CodeApplied(50), vm.state.value.codeApplied)
        assertFalse(vm.state.value.referral?.valueOrNull?.canUseCode ?: true)

        vm.onCodeChange(code)
        vm.applyCode()
        advanceUntilIdle()
        assertNotNull(vm.state.value.codeError)
        assertEquals(5_000, app.graph.wallets.wallet().bonusPaise)
    }

    @Test
    fun `the cart pays from Money`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        app.graph.wallets.topUp(500, PaymentMethod.UPI, "t1") // ₹525
        val places = PlaceViewModel(app.graph.places, app.graph.place, PlaceFinder.Unavailable, app.graph.storeApi) { LatLng(12.97, 77.59) }
        places.openMap()
        places.pinMoved(12.93, 80.13)
        advanceUntilIdle()
        places.confirmPin()
        places.editDraft("house") { it.copy(house = "Flat 3") }
        places.save()
        app.graph.storefront.refreshCatalogue("chennai")
        val vm = CartViewModel(
            app.graph.cart, app.graph.storefront, app.graph.storeApi, app.graph.place, app.graph.bookings, app.graph.ids, app.graph.connectivity,
        )
        vm.add(assertNotNull(app.graph.storefront.service("chennai", "utensils")))
        vm.selectMethod(PaymentMethod.BALANCE)
        advanceUntilIdle()
        vm.pay()
        advanceUntilIdle()
        val id = assertNotNull(vm.state.value.checkout.confirmedBookingId)
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        assertEquals(PaymentMethod.BALANCE, app.graph.bookings.booking(id).payment?.method)
        assertEquals(7_600, app.graph.wallets.wallet().totalPaise) // ₹25 bonus, then ₹424 of cash
    }

    @Test
    fun `cancelling can send a UPI refund to Money and a Money payment always goes back there`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val byUpi = app.graph.book()
        val vm = BookingDetailViewModel(byUpi.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        advanceUntilIdle()
        vm.cancel(RefundTo.BALANCE)
        advanceUntilIdle()
        val cancelled = assertNotNull(vm.state.value.booking.valueOrNull)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertEquals(RefundTo.BALANCE, cancelled.refundedTo)
        assertEquals(44_900, app.graph.wallets.wallet().cashPaise)

        val byCard = app.graph.book()
        val kept = BookingDetailViewModel(byCard.id, app.graph.bookings, app.graph.ids, app.clock, SavedStateHandle())
        advanceUntilIdle()
        kept.cancel()
        advanceUntilIdle()
        assertEquals(RefundTo.ORIGINAL, kept.state.value.booking.valueOrNull?.refundedTo)
        assertEquals(44_900, app.graph.wallets.wallet().cashPaise)
        assertNull(app.graph.wallets.wallet().nextExpiry)
    }

    @Test
    fun `buying the Pass twice in a row charges once - and shows the visits left`() = runTest {
        val app = testApp()
        app.graph.session.signInForTest(MOBILE)
        val vm = PassViewModel(app.graph.storeApi, app.graph.ids, SavedStateHandle())
        advanceUntilIdle()
        assertTrue(vm.state.value.canBuy)

        vm.chooseMethod(PaymentMethod.BALANCE)
        vm.buy()
        vm.buy() // a double tap is ignored
        advanceUntilIdle()

        assertEquals(listOf(PaymentMethod.BALANCE), app.store.passPurchases.map { it.first })
        assertEquals(3, vm.state.value.pass.valueOrNull?.current?.visitsLeft)
        assertTrue(vm.state.value.bought)
        assertFalse(vm.state.value.canBuy)
    }
}
