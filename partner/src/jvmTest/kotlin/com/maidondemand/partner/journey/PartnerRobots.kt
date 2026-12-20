package com.maidondemand.partner.journey

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE

// One small robot per screen of the partner app. Its words are the app's own (it has no server-driven copy), so the
// robots find things by what the professional reads.

/** Sign-in: the mobile number, then the code. */
@OptIn(ExperimentalTestApi::class)
class PartnerSignInRobot(private val ui: ComposeUiTest) {
    fun signIn(mobile: String) {
        // A whole number sends the code by itself ("Send code" is there for a number fixed afterwards), and the code
        // checks itself once its last digit is in.
        ui.awaitNode(hasSetTextAction() and hasText("Your mobile number")).performTextInput(mobile)
        ui.awaitNode(hasSetTextAction() and hasContentDescription("Sign-in code")).performTextInput(DEMO_SIGN_IN_CODE)
    }
}

/** Jobs: the inbox of new requests. */
@OptIn(ExperimentalTestApi::class)
class JobsRobot(private val ui: ComposeUiTest) {
    fun openNewRequest() {
        ui.awaitNode(hasClickAction() and hasText("New request")).performClick()
    }
}

/** One visit: the one big button for the next step, and the start code sheet. */
@OptIn(ExperimentalTestApi::class)
class VisitRobot(private val ui: ComposeUiTest) {
    /** Taps the bar's button for the next step ("Accept", "I'm on my way", "I've arrived", "Enter start code"). */
    fun next(step: String) {
        ui.awaitNode(hasClickAction() and hasText(step) and isEnabled()).performClick()
    }

    /** Opens the camera from the photos card's add tile; the test camera takes one at once and it is sent. */
    fun takePhoto() {
        ui.awaitNode(hasClickAction() and hasContentDescription("Take photo")).performClick()
    }

    /** A photo in the photos card, by what a screen reader says about it ("Before photo 1"). */
    fun awaitPhoto(description: String): SemanticsNodeInteraction = ui.awaitNode(hasContentDescription(description))

    /** The bar's button for [step] is there but waits ("Enter start code" before the before photos). */
    fun waiting(step: String): SemanticsNodeInteraction = ui.awaitNode(hasText(step) and isNotEnabled())

    /** Types [code] into the start code sheet: it is sent as soon as the fourth digit is in. */
    fun enterStartCode(code: String) {
        ui.awaitNode(hasSetTextAction() and hasContentDescription("Start code")).performTextReplacement(code)
    }

    fun awaitText(text: String): SemanticsNodeInteraction = ui.awaitNode(hasText(text))
}
