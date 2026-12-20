package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.PayRequest
import com.maidondemand.testing.FakeServer
import com.maidondemand.core.format.money
import com.maidondemand.core.format.signedMoney
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.WalletEntry
import com.maidondemand.core.model.WalletEntryType
import com.maidondemand.core.model.WalletTerms
import com.maidondemand.testing.WalletBook
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/** Money: the balance arithmetic and the built-in backend's top-ups, payments, refunds and referrals. */
class WalletTest {

    private fun entry(type: WalletEntryType, bonus: Boolean, paise: Long, at: Instant, expires: Instant? = null) =
        WalletEntry("$type-$paise-$at", type, bonus, paise, "", at, expires)

    /** Asha, Tuesday 10:00 (₹449, no surcharge), held for [customer]. */
    private suspend fun FakeServer.hold(customer: String = CUSTOMER, key: String = "k-$customer"): Booking =
        createBooking(
            CreateBookingRequest(customer, "pro-asha", ServiceType.CLEANING, TUESDAY_10AM, ASHA_DETAILS),
            key,
        )

    // ---------- The arithmetic ----------

    @Test
    fun `bonus is spent soonest-expiring first and what is left expires`() {
        val day0 = MONDAY_9AM
        val entries = listOf(
            entry(WalletEntryType.TOP_UP, bonus = false, 50_000, day0),
            entry(WalletEntryType.TOP_UP_BONUS, bonus = true, 2_500, day0, day0 + 15.days),
            entry(WalletEntryType.WELCOME_REWARD, bonus = true, 5_000, day0, day0 + 5.days),
            entry(WalletEntryType.PAYMENT, bonus = true, -6_000, day0 + 1.days), // all 50 of the welcome lot, 10 of the other
        )
        val soon = WalletBook.balance(entries, day0 + 2.days, WalletTerms.STANDARD)
        assertEquals(50_000, soon.cashPaise)
        assertEquals(1_500, soon.bonusPaise)
        assertEquals(1_500, soon.nextExpiry?.paise)
        assertEquals(day0 + 15.days, soon.nextExpiry?.at)

        val later = WalletBook.balance(entries, day0 + 16.days, WalletTerms.STANDARD)
        assertEquals(0, later.bonusPaise)
        assertEquals(1_500, later.expiredPaise)
        assertNull(later.nextExpiry)
        assertEquals(WalletEntryType.PAYMENT, later.entries.first().type) // newest first
    }

    @Test
    fun `a spend in the same instant as its credit still takes from it`() {
        val entries = listOf(
            entry(WalletEntryType.PAYMENT, bonus = true, -2_500, MONDAY_9AM),
            entry(WalletEntryType.TOP_UP_BONUS, bonus = true, 2_500, MONDAY_9AM, MONDAY_9AM + 15.days),
        )
        val wallet = WalletBook.balance(entries, MONDAY_9AM + 1.hours, WalletTerms.STANDARD)
        assertEquals(0, wallet.bonusPaise)
        assertEquals(0, wallet.expiredPaise)
    }

    @Test
    fun `a price is paid bonus first then cash - or not at all`() {
        val wallet = WalletBook.balance(
            listOf(
                entry(WalletEntryType.TOP_UP, bonus = false, 25_000, MONDAY_9AM),
                entry(WalletEntryType.TOP_UP_BONUS, bonus = true, 1_250, MONDAY_9AM, MONDAY_9AM + 15.days),
            ),
            MONDAY_9AM,
            WalletTerms.STANDARD,
        )
        assertEquals(1_250L to 43_650L, wallet.copy(cashPaise = 50_000).split(449))
        assertNull(wallet.split(449)) // ₹262.50 can't pay ₹449
        assertFalse(wallet.covers(449))
        assertTrue(wallet.covers(262))
    }

    @Test
    fun `money shows paise only when there are some`() {
        assertEquals("₹500", money(50_000))
        assertEquals("₹12.50", money(1_250))
        assertEquals("₹1,262.05", money(126_205))
        assertEquals("+₹25", signedMoney(2_500))
        assertEquals("−₹449", signedMoney(-44_900))
        assertEquals("Add between ₹100 and ₹10,000.", WalletTerms.STANDARD.topUpProblem(50))
        assertEquals(1_250, WalletTerms.STANDARD.bonusPaiseFor(250))
        assertEquals(0, WalletTerms.STANDARD.bonusPaiseFor(200))
    }

    // ---------- The built-in backend ----------

    @Test
    fun `a top-up adds cash and the bonus once per key and a decline adds nothing`() = runTest {
        val backend = TestBackend(TestClock())
        val server = backend.server

        val wallet = server.topUp(CUSTOMER, 500, PaymentMethod.UPI, "t1")
        assertEquals(50_000, wallet.cashPaise)
        assertEquals(2_500, wallet.bonusPaise)
        assertEquals(MONDAY_9AM + 15.days, wallet.nextExpiry?.at)
        assertEquals(wallet, server.topUp(CUSTOMER, 500, PaymentMethod.UPI, "t1")) // a retry adds nothing
        assertFailsWith<ApiError.IdempotencyMismatch> { server.topUp(CUSTOMER, 1000, PaymentMethod.UPI, "t1") }

        backend.simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        assertFailsWith<ApiError.PaymentDeclined> { server.topUp(CUSTOMER, 250, PaymentMethod.CARD, "t2") }
        assertEquals(52_500, server.wallet(CUSTOMER).totalPaise)
        // The declined key is free again: trying once more works.
        assertEquals(52_500 + 25_000 + 1_250, server.topUp(CUSTOMER, 250, PaymentMethod.CARD, "t2").totalPaise)

        assertEquals("amount", assertFailsWith<ApiError.Invalid> { server.topUp(CUSTOMER, 50, PaymentMethod.UPI, "t3") }.field)
        assertEquals("method", assertFailsWith<ApiError.Invalid> { server.topUp(CUSTOMER, 500, PaymentMethod.BALANCE, "t4") }.field)
        assertEquals(0, server.wallet("cust-other").totalPaise) // one customer's money is theirs alone
    }

    @Test
    fun `paying from Money takes bonus first and a short balance declines and keeps the hold`() = runTest {
        val server = TestBackend(TestClock()).server
        server.topUp(CUSTOMER, 250, PaymentMethod.UPI, "t1") // ₹262.50
        val hold = server.hold()

        val short = assertFailsWith<ApiError.PaymentDeclined> {
            server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.BALANCE), "p1")
        }
        assertEquals("Not enough balance: ₹262.50 available for ₹449.", short.reason)
        assertEquals(BookingStatus.PENDING_PAYMENT, server.booking(CUSTOMER, hold.id).status)
        assertEquals(26_250, server.wallet(CUSTOMER).totalPaise)

        server.topUp(CUSTOMER, 500, PaymentMethod.UPI, "t2") // ₹787.50: 750 cash + 37.50 bonus
        val paid = server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.BALANCE), "p2")
        assertEquals(PaymentStatus.SUCCEEDED, paid.payment.status)
        assertEquals(PaymentMethod.BALANCE, paid.payment.method)
        assertEquals(BookingStatus.CONFIRMED, paid.booking.status)
        assertEquals(paid, server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.BALANCE), "p2")) // retry: no second charge
        val after = server.wallet(CUSTOMER)
        assertEquals(0, after.bonusPaise)
        assertEquals(75_000 - (44_900 - 3_750), after.cashPaise)
    }

    @Test
    fun `cancelling a Money payment puts it back and a UPI refund can go to Money`() = runTest {
        val backend = TestBackend(TestClock())
        val server = backend.server
        server.topUp(CUSTOMER, 1000, PaymentMethod.UPI, "t1") // 1000 cash + 50 bonus
        val fromMoney = server.hold()
        server.pay(PayRequest(CUSTOMER, fromMoney.id, PaymentMethod.BALANCE), "p1") // 50 bonus + 399 cash

        val cancelled = server.cancel(CUSTOMER, fromMoney.id, "c1") // 25 hours' notice: all of it
        assertEquals(44_900L, cancelled.refundPaise)
        assertEquals(RefundTo.BALANCE, cancelled.refundedTo) // whatever was asked
        val back = server.wallet(CUSTOMER)
        assertEquals(100_000, back.cashPaise) // cash first, up to what cash paid
        assertEquals(5_000, back.bonusPaise) // the rest as bonus, with a fresh expiry

        val byUpi = server.hold(key = "k2")
        server.pay(PayRequest(CUSTOMER, byUpi.id, PaymentMethod.UPI), "p2")
        val toMoney = server.cancel(CUSTOMER, byUpi.id, "c2", RefundTo.BALANCE)
        assertEquals(RefundTo.BALANCE, toMoney.refundedTo)
        assertEquals(144_900, server.wallet(CUSTOMER).cashPaise)

        val third = server.hold(key = "k3")
        server.pay(PayRequest(CUSTOMER, third.id, PaymentMethod.CARD), "p3")
        assertEquals(RefundTo.ORIGINAL, server.cancel(CUSTOMER, third.id, "c3").refundedTo)
        assertEquals(144_900, server.wallet(CUSTOMER).cashPaise)
        assertNull(server.cancel(CUSTOMER, server.hold(key = "k4").id, "c4").refundedTo) // unpaid: nothing refunded
    }

    @Test
    fun `a friend's code gives a welcome bonus and the friend's reward follows the first visit`() = runTest {
        val clock = TestClock()
        val server = TestBackend(clock).server
        val asker = CUSTOMER
        val friend = "cust-9123456780"

        assertFalse(server.referral(asker).unlocked)
        assertNull(server.referral(asker).code)
        server.pay(PayRequest(asker, server.hold(asker).id, PaymentMethod.UPI), "p1")
        val status = server.referral(asker)
        assertTrue(status.unlocked)
        val code = assertNotNull(status.code)
        assertEquals(6, code.length)
        assertEquals(code, server.referral(asker).code) // made once
        assertEquals("You can't use your own referral code.", assertFailsWith<ApiError.Invalid> { server.useReferralCode(asker, code) }.message)
        assertFalse(server.referral(asker).canUseCode) // already a paying customer

        assertEquals("code", assertFailsWith<ApiError.Invalid> { server.useReferralCode(friend, "NOPE99") }.field)
        assertEquals(5_000, server.useReferralCode(friend, code.lowercase()).bonusPaise)
        assertFailsWith<ApiError.Invalid> { server.useReferralCode(friend, code) }
        assertEquals(code, server.referral(friend).joinedWith)
        assertEquals(1, server.referral(asker).friendsJoined)
        assertEquals(0, server.referral(asker).friendsRewarded)

        // The friend books Wednesday 10:00, pays, and the visit ends.
        val visit = server.createBooking(
            CreateBookingRequest(friend, "pro-asha", ServiceType.CLEANING, TUESDAY_10AM + 1.days, ASHA_DETAILS),
            "k-friend",
        )
        assertFailsWith<ApiError.PaymentDeclined> { // ₹50 of bonus can't pay ₹449
            server.pay(PayRequest(friend, visit.id, PaymentMethod.BALANCE), "p-friend")
        }
        server.pay(PayRequest(friend, visit.id, PaymentMethod.UPI), "p-friend-upi")
        assertEquals(0, server.wallet(asker).bonusPaise)
        clock.advance(2.days + 2.hours)
        assertEquals(10_000, server.wallet(asker).bonusPaise)
        assertEquals(1, server.referral(asker).friendsRewarded)
        assertEquals(10_000, server.referral(asker).earnedPaise)
        assertEquals(10_000, server.wallet(asker).bonusPaise) // rewarded once
    }

    @Test
    fun `the repository keeps the balance of whoever is signed in`() = runTest {
        val backend = TestBackend(TestClock())
        backend.loggedIn()
        assertNull(backend.wallets.cached())
        backend.wallets.topUp(500, PaymentMethod.UPI, "t1")
        assertEquals(52_500, backend.wallets.cached()?.totalPaise)
        backend.session.logout()
        backend.loggedIn("9123456780")
        assertNull(backend.wallets.cached())
        assertEquals(0, backend.wallets.wallet().totalPaise)
    }
}
