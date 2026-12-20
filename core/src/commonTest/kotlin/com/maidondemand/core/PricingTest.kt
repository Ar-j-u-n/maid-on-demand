package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.QuoteLine
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ServiceType
import com.maidondemand.testing.BusinessRules
import com.maidondemand.core.time.Ist
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

/** The built-in backend prices, surcharges, tips and refunds like the server's rule set version 1. */
class PricingTest {
    private val saturday9am = ist("2026-12-26", 9)

    private fun request(start: kotlin.time.Instant, tip: Int = 0) =
        CreateBookingRequest(CUSTOMER, "pro-asha", ServiceType.CLEANING, start, ASHA_DETAILS, tip)

    @Test
    fun `weekend morning slots carry the surcharge and weekday ones don't`() = runTest {
        val server = TestBackend(TestClock()).server
        val weekend = server.professional("pro-asha", ServiceType.CLEANING, LocalDate.parse("2026-12-26")).openSlots
        assertEquals(20, weekend.single { it.start == saturday9am }.surcharge)
        assertEquals("Weekend morning", weekend.single { it.start == saturday9am }.surchargeLabel)
        assertEquals(0, weekend.single { it.start == ist("2026-12-26", 11) }.surcharge) // the window ends at 11:00
        val weekday = server.professional("pro-asha", ServiceType.CLEANING, LocalDate.parse("2026-12-22")).openSlots
        assertEquals(0, weekday.sumOf { it.surcharge })
    }

    @Test
    fun `a quote lists the visit - surcharge and tip - with GST inside the price`() = runTest {
        val server = TestBackend(TestClock()).server
        val quote = server.quote(QuoteRequest("pro-asha", ServiceType.CLEANING, saturday9am, tip = 30))
        assertEquals(
            listOf(
                QuoteLine(QuoteLine.Kind.VISIT, "Cleaning, 60 min", 449),
                QuoteLine(QuoteLine.Kind.SURCHARGE, "Weekend morning", 20),
                QuoteLine(QuoteLine.Kind.TIP, "Tip for Asha", 30),
            ),
            quote.lines,
        )
        assertEquals(499, quote.total)
        assertEquals(22.33, quote.gstIncluded) // 5/105 of 469; the tip carries no GST
        assertEquals(1, quote.ruleVersion)
        assertEquals(saturday9am + 30.minutes, quote.arriveBy)
        assertEquals(listOf(499, 264), quote.refunds.map { it.refund }) // full, then 50% of 469 + the tip
        assertEquals(saturday9am - 24.hours, quote.refunds.first().until)
        assertEquals(listOf(20, 30, 50), quote.tipOptions)
        assertEquals(
            "Full refund up to 24 hours before the visit, 50% refund up to 2 hours before the visit, then no refund. " +
                "Tips and boosts are always refunded.",
            quote.cancellationPolicy,
        )
    }

    @Test
    fun `a quote refuses a tip over the limit and an unknown professional`() = runTest {
        val server = TestBackend(TestClock()).server
        val tooBig = assertFailsWith<ApiError.Invalid> {
            server.quote(QuoteRequest("pro-asha", ServiceType.CLEANING, saturday9am, tip = 501))
        }
        assertEquals("tip", tooBig.field)
        assertFailsWith<ApiError.NotFound> { server.quote(QuoteRequest("pro-nobody", ServiceType.CLEANING, saturday9am)) }
    }

    @Test
    fun `a booking is priced with the surcharge and tip and remembers the rules`() = runTest {
        val server = TestBackend(TestClock()).server
        val hold = server.createBooking(request(saturday9am, tip = 50), "k1")
        assertEquals(51_900L, hold.pricePaise)
        assertEquals(2_000L, hold.surchargePaise)
        assertEquals(5_000L, hold.tipPaise)
        assertEquals(1, hold.ruleVersion)
        val tooBig = assertFailsWith<ApiError.Invalid> { server.createBooking(request(saturday9am, tip = 600), "k2") }
        assertEquals("tip", tooBig.field)
    }

    @Test
    fun `refunds step down with notice and always return the tip`() = runTest {
        val clock = TestClock() // Monday 09:00; the visit is Tuesday 10:00
        val server = TestBackend(clock).server
        val hold = server.createBooking(request(TUESDAY_10AM, tip = 30), "k1")
        server.pay(PayRequest(CUSTOMER, hold.id, PaymentMethod.UPI), "p1")

        assertEquals(479, server.refundPreview(CUSTOMER, hold.id)) // 25 hours ahead: everything
        clock.advance(2.hours)
        assertEquals(254, server.refundPreview(CUSTOMER, hold.id)) // half of 449, rounded down, plus the tip
        clock.advance(21.hours + 30.minutes)
        assertEquals(30, server.refundPreview(CUSTOMER, hold.id)) // 30 minutes ahead: only the tip
        assertEquals(3_000L, server.cancel(CUSTOMER, hold.id, "c1").refundPaise)
    }

    @Test
    fun `an unpaid hold refunds nothing and a stranger's booking is not found`() = runTest {
        val server = TestBackend(TestClock()).server
        val hold = server.createBooking(request(TUESDAY_10AM, tip = 30), "k1")
        assertEquals(0, server.refundPreview(CUSTOMER, hold.id))
        assertFailsWith<ApiError.NotFound> { server.refundPreview("cust-other", hold.id) }
    }

    @Test
    fun `the largest surcharge applies - never the sum`() {
        val rules = BusinessRules.STANDARD.copy(
            surcharges = BusinessRules.STANDARD.surcharges +
                BusinessRules.STANDARD.surcharges.first().copy(label = "Festival", amount = 60),
        )
        assertEquals(60, rules.surchargeFor(saturday9am, Ist.zone)?.amount)
        assertNull(rules.surchargeFor(TUESDAY_10AM, Ist.zone))
        assertEquals(0, rules.refundPercent(1.hours))
        assertEquals(50, rules.refundPercent(2.hours))
        assertEquals(100, rules.refundPercent(24.hours))
    }
}
