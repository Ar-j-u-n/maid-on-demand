package com.maidondemand.core.payment

import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.model.PaymentMethod
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/**
 * What the app sends to pay with UPI or a card: a simulated instrument, never card details. [token] is a demo card
 * token ("tok_visa_4242") or the demo UPI id; anything else can't be made, so a card number can't reach the backend
 * by mistake. Only [DemoPayments] hands these out.
 */
@Serializable
data class PaymentInstrument(val method: PaymentMethod, val token: String) {
    init {
        require(method != PaymentMethod.BALANCE && token in DemoPayments.TOKENS) { "Only demo instruments can be sent" }
    }

    /** True for the test card that the bank always declines. */
    val declines: Boolean get() = token == DemoPayments.DECLINE_CARD_TOKEN

    /** The payment's details as both backends take them: `cardToken` for a card, `vpa` for UPI. */
    val details: Map<String, String>
        get() = if (method == PaymentMethod.CARD) mapOf("cardToken" to token) else mapOf("vpa" to token)
}

/** What a test card does when paid with. */
enum class TestCardOutcome { SUCCEEDS, DECLINED }

/** A card number published for testing, its demo token, and what paying with it does. [number] is digits only. */
data class TestCard(val number: String, val token: String, val outcome: TestCardOutcome)

/** What's wrong with a card form. One field can have one problem at a time. */
enum class CardProblem(val field: CardField) {
    NUMBER_INCOMPLETE(CardField.NUMBER),
    NUMBER_INVALID(CardField.NUMBER),
    /** A real-looking card that isn't one of [DemoPayments.TEST_CARDS]: refused and cleared, never sent. */
    NOT_A_TEST_CARD(CardField.NUMBER),
    EXPIRY_INVALID(CardField.EXPIRY),
    EXPIRED(CardField.EXPIRY),
    CVV_INVALID(CardField.CVV),
    NAME_MISSING(CardField.NAME),
}

enum class CardField { NUMBER, EXPIRY, CVV, NAME }

/** The card page's fields, as typed: [number], [expiry] ("MMYY") and [cvv] are digits only. */
data class CardForm(val number: String = "", val expiry: String = "", val cvv: String = "", val name: String = "")

sealed interface CardCheck {
    data class Accepted(val instrument: PaymentInstrument, val card: TestCard) : CardCheck
    data class Refused(val problems: Set<CardProblem>) : CardCheck
}

enum class UpiProblem { MALFORMED, NOT_THE_DEMO_ID }

sealed interface UpiCheck {
    data class Accepted(val instrument: PaymentInstrument) : UpiCheck
    data class Refused(val problem: UpiProblem) : UpiCheck
}

/**
 * The rules of the simulated card and UPI pages. No real payment is possible: a card is accepted only if it is one
 * of [TEST_CARDS], and then only its token goes on; a UPI id only if it is [HttpMaidApi.DEMO_UPI_ID]. Both backends
 * treat the tokens the same way: the decline card is declined, everything else goes through.
 */
object DemoPayments {
    const val CARD_DIGITS = 16
    const val CVV_DIGITS = 3
    const val EXPIRY_DIGITS = 4
    const val DECLINE_CARD_TOKEN = "tok_decline"
    const val MAX_NAME = 26
    const val MAX_UPI_ID = 60

    val TEST_CARDS: List<TestCard> = listOf(
        TestCard("4242424242424242", HttpMaidApi.DEMO_CARD_TOKEN, TestCardOutcome.SUCCEEDS),
        TestCard("4000000000000002", DECLINE_CARD_TOKEN, TestCardOutcome.DECLINED),
    )

    /** The card "Scan card" reads: the test card that succeeds. */
    val SCANNED_CARD: TestCard get() = TEST_CARDS.first()

    /** The name the scan reads off the drawn demo card. */
    const val SCANNED_NAME = "Test Customer"

    /** Every token an instrument may carry. */
    val TOKENS: Set<String> = TEST_CARDS.map { it.token }.toSet() + HttpMaidApi.DEMO_UPI_ID

    /** The instrument for "Pay with a UPI app" and for the demo UPI id. */
    val UPI: PaymentInstrument get() = PaymentInstrument(PaymentMethod.UPI, HttpMaidApi.DEMO_UPI_ID)

    /** Keeps the digits of what was typed or pasted, up to [max]. */
    fun digits(input: String, max: Int): String = input.filter { it in '0'..'9' }.take(max)

    /** "4242424242424242" to "4242 4242 4242 4242" (and a part-typed number in the same groups). */
    fun grouped(digits: String): String = digits.chunked(4).joinToString(" ")

    /** "1229" to "12/29"; one or two digits stay as typed. */
    fun expiryText(digits: String): String = if (digits.length <= 2) digits else digits.take(2) + "/" + digits.drop(2)

    /** The Luhn check every card number passes. */
    fun luhn(digits: String): Boolean {
        if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return false
        var sum = 0
        digits.reversed().forEachIndexed { i, c ->
            var d = c - '0'
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        return sum % 10 == 0
    }

    /** The test card with these digits, if it is one. */
    fun testCard(digits: String): TestCard? = TEST_CARDS.firstOrNull { it.number == digits }

    /**
     * Checks the card form on Pay. [today] is in IST. A card number that passes Luhn but isn't a test card is
     * [CardProblem.NOT_A_TEST_CARD]: the caller clears it rather than keep it.
     */
    fun check(form: CardForm, today: LocalDate): CardCheck {
        val problems = mutableSetOf<CardProblem>()
        val number = form.number
        val card = testCard(number)
        when {
            number.length < CARD_DIGITS -> problems += CardProblem.NUMBER_INCOMPLETE
            !luhn(number) -> problems += CardProblem.NUMBER_INVALID
            card == null -> problems += CardProblem.NOT_A_TEST_CARD
        }
        expiryProblem(form.expiry, today)?.let(problems::add)
        if (form.cvv.length != CVV_DIGITS || form.cvv.any { it !in '0'..'9' }) problems += CardProblem.CVV_INVALID
        if (form.name.isBlank()) problems += CardProblem.NAME_MISSING
        return if (problems.isEmpty() && card != null) {
            CardCheck.Accepted(PaymentInstrument(PaymentMethod.CARD, card.token), card)
        } else {
            CardCheck.Refused(problems)
        }
    }

    /** "MMYY": a real month, and not before this month. A card is good until the end of its expiry month. */
    fun expiryProblem(expiry: String, today: LocalDate): CardProblem? {
        if (expiry.length != EXPIRY_DIGITS || expiry.any { it !in '0'..'9' }) return CardProblem.EXPIRY_INVALID
        val month = expiry.take(2).toInt()
        val year = 2000 + expiry.drop(2).toInt()
        if (month !in 1..12) return CardProblem.EXPIRY_INVALID
        val thisMonth = today.year * 12 + (today.month.ordinal + 1)
        return if (year * 12 + month < thisMonth) CardProblem.EXPIRED else null
    }

    /** name@handle, the shape of every UPI id. */
    fun isUpiId(id: String): Boolean = UPI_ID.matches(id.trim())

    /** Checks a typed UPI id: well formed, and the demo id (any other is politely refused, never sent). */
    fun checkUpiId(id: String): UpiCheck {
        val clean = id.trim().lowercase()
        return when {
            !isUpiId(clean) -> UpiCheck.Refused(UpiProblem.MALFORMED)
            clean != HttpMaidApi.DEMO_UPI_ID -> UpiCheck.Refused(UpiProblem.NOT_THE_DEMO_ID)
            else -> UpiCheck.Accepted(UPI)
        }
    }

    private val UPI_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{1,255}@[A-Za-z][A-Za-z0-9]{1,63}$")
}
