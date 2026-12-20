package com.maidondemand.app.ui

import com.maidondemand.core.payment.TestCardOutcome

/**
 * Handles the UI tests (shared/src/jvmTest) find things by where the words on screen aren't a stable handle: a label
 * with an amount in it, or two buttons with the same label. Everything else is found by its words. All of them are
 * here, so a test and a screen can't drift apart.
 */
object TestTags {
    /** The cart's main button: "Pay ₹…", or the step under way. */
    const val CART_PAY = "cart.pay"

    /** The card page's pay button: "Pay ₹…", or the step under way. */
    const val CARD_PAY = "payment.card.pay"

    /** A published test card's row on the card page (each has a "Use" button), by what paying with it does. */
    fun testCard(outcome: TestCardOutcome): String = "payment.testCard.${outcome.name}"
}
