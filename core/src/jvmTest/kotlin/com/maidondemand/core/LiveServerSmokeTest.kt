package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.QuoteLine
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.time.Ist
import com.maidondemand.core.time.SystemIstClock
import com.maidondemand.core.time.today
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import org.junit.Assume.assumeTrue

/**
 * The whole customer journey against a running maid-booking server, with its demo data:
 *
 *     cd ../maid-booking && ./mvnw spring-boot:run
 *     MAID_BOOKING_URL=http://localhost:8080 ./gradlew :core:jvmTest --tests '*LiveServerSmokeTest*'
 *
 * Skipped (passes without doing anything) when MAID_BOOKING_URL isn't set, so the normal build never
 * needs a server. Leaves the server as it found it, apart from one "someone-else" booking per run.
 */
class LiveServerSmokeTest {

    private val url: String? = System.getenv("MAID_BOOKING_URL")?.takeIf { it.isNotBlank() }
    private val simulation = SimulationController(initial = SimulationSettings(latency = Latency.NONE))

    @Test
    fun bookPayAndCancelAgainstTheRealServer() = runBlocking {
        // Reported as skipped (not passed) when no server is given, so a green run never hides that it didn't run.
        assumeTrue("set MAID_BOOKING_URL to run it", url != null)
        val base = url!!
        var token: String? = null
        val api = HttpMaidApi({ base }, simulation, token = { token })
        val tomorrow = SystemIstClock().today().plus(1, DateTimeUnit.DAY)
        // The server's development code. A second run within 30 seconds is refused (resend limit).
        val customer = api.login("98765 43210").also { token = it.token }

        val found = api.search(SearchQuery("bengaluru", ServiceType.CLEANING, tomorrow, area = "Indiranagar"))
        assertTrue(found.any { it.professional.id == "pro-asha" }, "demo data missing: is demo-data.seed on?")

        val day = api.professional("pro-asha", ServiceType.CLEANING, tomorrow)
        assertEquals(449, day.price)
        val (mine, theirs, fromMoney) = day.openSlots.shuffled().take(3).also { assertEquals(3, it.size, "Asha has too few free slots left tomorrow") }
        fun request(start: kotlin.time.Instant, tip: Int = 0) =
            CreateBookingRequest(customer.customerId, "pro-asha", ServiceType.CLEANING, start, ASHA_DETAILS, tip)

        // The server's bill: the visit, any busy-time surcharge, and a tip, GST inside.
        val quote = api.quote(QuoteRequest("pro-asha", ServiceType.CLEANING, mine.start, tip = 30))
        assertEquals(449 + mine.surcharge + 30, quote.total)
        assertEquals(30, quote.lines.single { it.kind == QuoteLine.Kind.TIP }.amount)
        assertTrue(quote.ruleVersion >= 1 && quote.gstIncluded > 0 && quote.cancellationPolicy.isNotBlank())

        // Hold, and a retry of the same attempt gets the same booking back.
        val key = "smoke-${System.nanoTime()}"
        val held = api.createBooking(request(mine.start, tip = 30), key)
        assertEquals(BookingStatus.PENDING_PAYMENT, held.status)
        assertEquals("Asha Nair", held.professionalName)
        assertEquals(quote.total * 100L, held.pricePaise) // charged what was quoted
        assertEquals(3_000L, held.tipPaise)
        assertEquals(quote.ruleVersion, held.ruleVersion)
        assertEquals(held.id, api.createBooking(request(mine.start, tip = 30), key).id)

        // A declined payment, then a new attempt that goes through.
        simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        assertFailsWith<ApiError.PaymentDeclined> { api.pay(PayRequest(customer.customerId, held.id, PaymentMethod.UPI), "$key-pay-1") }
        val paid = api.pay(PayRequest(customer.customerId, held.id, PaymentMethod.CARD), "$key-pay-2")
        assertEquals(BookingStatus.CONFIRMED, paid.booking.status)
        assertEquals(PaymentMethod.CARD, paid.payment.method)
        assertTrue(api.bookings(customer.customerId).any { it.id == held.id })

        // Cancel twice with one key: one cancellation, one refund, the same answer, as previewed.
        val preview = api.refundPreview(customer.customerId, held.id)
        assertTrue(preview >= 3_000L, "the tip is always refunded")
        val cancelled = api.cancel(customer.customerId, held.id, "$key-cancel")
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        val refund = assertNotNull(cancelled.refundPaise)
        assertEquals(preview, refund)
        assertEquals(refund, api.cancel(customer.customerId, held.id, "$key-cancel").refundPaise)
        assertTrue(mine.start in api.professional("pro-asha", ServiceType.CLEANING, tomorrow).openSlots.map { it.start })

        // Money: a top-up (once per key), a visit paid from it, and the refund straight back into it.
        val before = api.wallet(customer.customerId)
        assertEquals(listOf(250, 500, 1000), before.terms.topUpOptions)
        val topped = api.topUp(customer.customerId, 500, PaymentMethod.UPI, "$key-top")
        assertEquals(before.totalPaise + 52_500, topped.totalPaise)
        assertEquals(topped.totalPaise, api.topUp(customer.customerId, 500, PaymentMethod.UPI, "$key-top").totalPaise)
        val byMoney = api.createBooking(request(fromMoney.start), "$key-money")
        val paidByMoney = api.pay(PayRequest(customer.customerId, byMoney.id, PaymentMethod.BALANCE), "$key-money-pay")
        assertEquals(PaymentMethod.BALANCE, paidByMoney.payment.method)
        val afterPay = api.wallet(customer.customerId)
        assertEquals(topped.totalPaise - byMoney.pricePaise, afterPay.totalPaise)
        val backToMoney = api.cancel(customer.customerId, byMoney.id, "$key-money-cancel", RefundTo.ORIGINAL)
        assertEquals(RefundTo.BALANCE, backToMoney.refundedTo) // a Money payment always goes back to Money
        val refunded = api.wallet(customer.customerId).totalPaise - afterPay.totalPaise
        assertEquals(backToMoney.refundPaise, refunded) // to the paisa: what the booking says is what arrived
        assertEquals(100, api.referral(customer.customerId).referrerReward)

        // Someone else takes the slot mid-checkout.
        simulation.setFailure(Failure.SLOT_CONFLICT, FailureMode.ONCE)
        assertFailsWith<ApiError.SlotUnavailable> { api.createBooking(request(theirs.start), "$key-conflict") }
        assertTrue(theirs.start !in api.professional("pro-asha", ServiceType.CLEANING, tomorrow).openSlots.map { it.start })

        println("LiveServerSmokeTest passed against $base (refund ₹$refund, Money refund ${refunded} paise, zone ${Ist.zone})")
    }
}
