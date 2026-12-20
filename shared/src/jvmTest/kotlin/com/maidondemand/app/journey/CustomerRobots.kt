package com.maidondemand.app.journey

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.maidondemand.app.ui.TestTags
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.TestCardOutcome
import com.maidondemand.core.store.Copy

// One small robot per screen of the customer app: what a person does there, in the server's words ([Copy]), so a
// test reads as the journey and a change to a screen is fixed in one place.

/** Sign-in: the mobile number, then the code. */
@OptIn(ExperimentalTestApi::class)
class SignInRobot(private val ui: ComposeUiTest, private val t: Copy) {
    fun signIn(mobile: String) {
        // A whole number sends the code by itself ("Send code" is there for a number fixed afterwards), and the code
        // checks itself once its last digit is in.
        ui.awaitNode(hasSetTextAction() and hasText(t["login.mobile.label"])).performTextInput(mobile)
        ui.awaitNode(hasSetTextAction() and hasContentDescription(t["login.code.field"])).performTextInput(DEMO_SIGN_IN_CODE)
    }
}

/** Home: the tasks with their add buttons, and the cart bar. */
@OptIn(ExperimentalTestApi::class)
class HomeRobot(private val ui: ComposeUiTest, private val t: Copy) {
    fun add(serviceName: String) {
        ui.scrollTo(hasClickAction() and hasContentDescription(t("service.add.named", "name" to serviceName))).performClick()
    }

    fun openCart() {
        ui.awaitNode(hasClickAction() and hasText(t["cart.go"])).performClick()
    }
}

/** The cart: how to pay, and Pay. */
@OptIn(ExperimentalTestApi::class)
class CartRobot(private val ui: ComposeUiTest, private val t: Copy) {
    fun choose(method: PaymentMethod) {
        ui.scrollTo(hasClickAction() and hasText(t["cart.method.${method.name}"])).performClick()
    }

    /** Pay, once the cart is priced and can be paid for (UPI and card open their own page). */
    fun pay() {
        ui.awaitNode(hasTestTag(TestTags.CART_PAY) and isEnabled()).performClick()
    }
}

/** The simulated card page: a published test card, and Pay. */
@OptIn(ExperimentalTestApi::class)
class CardPageRobot(private val ui: ComposeUiTest, private val t: Copy) {
    fun useTestCard(outcome: TestCardOutcome) {
        ui.awaitNode(hasText(t["pay.card.title"]))
        ui.scrollTo(hasClickAction() and hasText(t["pay.card.use"]) and hasAnyAncestor(hasTestTag(TestTags.testCard(outcome)))).performClick()
    }

    fun pay() {
        ui.awaitNode(hasTestTag(TestTags.CARD_PAY) and isEnabled()).performClick()
    }

    /** The notice at the top of the page saying why the payment didn't go through. */
    fun awaitFailure(failure: CheckoutFailure): SemanticsNodeInteraction =
        ui.awaitNode(hasText(t["checkout.failure.${failure.name}.title"]))
}

/** The confirmation: "You're booked", and the booking with its start code. */
@OptIn(ExperimentalTestApi::class)
class ConfirmationRobot(private val ui: ComposeUiTest, private val t: Copy) {
    fun awaitBooked(): SemanticsNodeInteraction = ui.awaitNode(hasText(t["confirm.title"]))

    /** The start code card, which reads its digits one by one to a screen reader. */
    fun startCode(booking: Booking): SemanticsNodeInteraction {
        val label = t("booking.startCode.label", "name" to booking.professionalName.substringBefore(" "))
        val digits = checkNotNull(booking.startCode) { "The booking has no start code" }.toList().joinToString(" ")
        return ui.scrollTo(hasContentDescription("$label: $digits"))
    }
}

/**
 * Brings the node matching [matcher] wholly on screen, as a person would scroll to it before tapping: it may be further
 * down a lazy list (not composed yet), so each list on the page is asked to scroll to it until one can; then its
 * scrolling parents move it fully into view (a tap only lands on what is on screen).
 */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.scrollTo(matcher: SemanticsMatcher): SemanticsNodeInteraction {
    waitUntil("${matcher.description} can be reached", STEP_TIMEOUT_MS) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() || onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().indices.any { i ->
            runCatching { onAllNodes(hasScrollToNodeAction())[i].performScrollToNode(matcher) }.isSuccess
        }
    }
    return onNode(matcher).performScrollTo()
}
