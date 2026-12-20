package com.maidondemand.core

import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.CardCheck
import com.maidondemand.core.payment.CardForm
import com.maidondemand.core.payment.CardProblem
import com.maidondemand.core.payment.DemoPayments
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.payment.TestCardOutcome
import com.maidondemand.core.payment.UpiCheck
import com.maidondemand.core.payment.UpiProblem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

/** The simulated card and UPI rules: test cards and the demo UPI id only, and only their tokens leave. */
class DemoPaymentsTest {
    private val today = LocalDate.parse("2026-12-20")
    private val good = CardForm("4242424242424242", "1229", "123", "Test Customer")

    @Test
    fun `typed card digits are kept as digits and shown in groups of four`() {
        assertEquals("4242424242424242", DemoPayments.digits("4242 4242-4242 4242 99", 16))
        assertEquals("4242 4242 4242 4242", DemoPayments.grouped("4242424242424242"))
        assertEquals("4242 42", DemoPayments.grouped("424242"))
        assertEquals("", DemoPayments.grouped(""))
        assertEquals("12/29", DemoPayments.expiryText("1229"))
        assertEquals("1", DemoPayments.expiryText("1"))
        assertEquals("12/2", DemoPayments.expiryText("122"))
    }

    @Test
    fun `the Luhn check tells a mistyped number from a real one`() {
        assertTrue(DemoPayments.luhn("4242424242424242"))
        assertTrue(DemoPayments.luhn("4000000000000002"))
        assertTrue(DemoPayments.luhn("5555555555554444"))
        assertFalse(DemoPayments.luhn("4242424242424241"))
        assertFalse(DemoPayments.luhn(""))
        assertFalse(DemoPayments.luhn("4242a24242424242"))
    }

    @Test
    fun `the test cards are accepted - and only their tokens are handed on`() {
        val ok = assertIs<CardCheck.Accepted>(DemoPayments.check(good, today))
        assertEquals(PaymentInstrument(PaymentMethod.CARD, HttpMaidApi.DEMO_CARD_TOKEN), ok.instrument)
        assertEquals(mapOf("cardToken" to "tok_visa_4242"), ok.instrument.details)
        assertEquals(TestCardOutcome.SUCCEEDS, ok.card.outcome)
        assertFalse(ok.instrument.declines)

        val declining = assertIs<CardCheck.Accepted>(DemoPayments.check(good.copy(number = "4000000000000002"), today))
        assertEquals("tok_decline", declining.instrument.token)
        assertTrue(declining.instrument.declines)
        assertEquals(TestCardOutcome.DECLINED, declining.card.outcome)
    }

    @Test
    fun `a real card number is refused as not a test card`() {
        val refused = assertIs<CardCheck.Refused>(DemoPayments.check(good.copy(number = "5555555555554444"), today))
        assertEquals(setOf(CardProblem.NOT_A_TEST_CARD), refused.problems)
    }

    @Test
    fun `an instrument can never carry a card number or an unknown id`() {
        assertFailsWith<IllegalArgumentException> { PaymentInstrument(PaymentMethod.CARD, "4242424242424242") }
        assertFailsWith<IllegalArgumentException> { PaymentInstrument(PaymentMethod.UPI, "someone@okbank") }
        assertFailsWith<IllegalArgumentException> { PaymentInstrument(PaymentMethod.BALANCE, "tok_visa_4242") }
    }

    @Test
    fun `each field says what is wrong with it`() {
        val all = assertIs<CardCheck.Refused>(DemoPayments.check(CardForm(), today)).problems
        assertEquals(
            setOf(CardProblem.NUMBER_INCOMPLETE, CardProblem.EXPIRY_INVALID, CardProblem.CVV_INVALID, CardProblem.NAME_MISSING),
            all,
        )
        val mistyped = assertIs<CardCheck.Refused>(DemoPayments.check(good.copy(number = "4242424242424241"), today))
        assertEquals(setOf(CardProblem.NUMBER_INVALID), mistyped.problems)
        assertEquals(setOf(CardProblem.CVV_INVALID), assertIs<CardCheck.Refused>(DemoPayments.check(good.copy(cvv = "12"), today)).problems)
        assertEquals(setOf(CardProblem.NAME_MISSING), assertIs<CardCheck.Refused>(DemoPayments.check(good.copy(name = "  "), today)).problems)
    }

    @Test
    fun `a card is good to the end of its expiry month`() {
        assertEquals(null, DemoPayments.expiryProblem("1226", today))
        assertEquals(CardProblem.EXPIRED, DemoPayments.expiryProblem("1126", today))
        assertEquals(CardProblem.EXPIRED, DemoPayments.expiryProblem("0125", today))
        assertEquals(CardProblem.EXPIRY_INVALID, DemoPayments.expiryProblem("1327", today))
        assertEquals(CardProblem.EXPIRY_INVALID, DemoPayments.expiryProblem("0027", today))
        assertEquals(CardProblem.EXPIRY_INVALID, DemoPayments.expiryProblem("122", today))
    }

    @Test
    fun `UPI ids are checked for shape - and only the demo id is accepted`() {
        listOf("", "abc", "name@", "@okbank", "na me@okbank", "name@ok bank", "name@1bank").forEach {
            assertEquals(UpiCheck.Refused(UpiProblem.MALFORMED), DemoPayments.checkUpiId(it), it)
        }
        assertEquals(UpiCheck.Refused(UpiProblem.NOT_THE_DEMO_ID), DemoPayments.checkUpiId("someone.else@okbank"))
        val ok = assertIs<UpiCheck.Accepted>(DemoPayments.checkUpiId("  MaidOnDemand.Demo@OKBANK "))
        assertEquals(mapOf("vpa" to HttpMaidApi.DEMO_UPI_ID), ok.instrument.details)
        assertEquals(DemoPayments.UPI, ok.instrument)
    }
}
