package com.maidondemand.partner.journey

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The professional's main journey through the partner app's real screens: a customer's paid booking on the built-in
 * backend arrives as a new request; they accept it, set off, arrive, take a before photo, and start it with the
 * customer's code. The start code waits for the photo, and a wrong code is refused. Runs on the desktop JVM in `./gradlew unitTests`, no device.
 */
@OptIn(ExperimentalTestApi::class)
class PartnerJourneyTest {

    @Test
    fun aProfessionalAcceptsAVisitGoesAndStartsItWithTheCustomersCodeOnly() = runJourney { scheduler ->
        val app = PartnerAppHarness(scheduler)
        val booking = app.book()
        val code = checkNotNull(booking.startCode)
        launch(app)

        PartnerSignInRobot(this).signIn(PARTNER_MOBILE)
        JobsRobot(this).openNewRequest()
        VisitRobot(this).run {
            next("Accept")
            next("I'm on my way")
            next("I've arrived")
            // At the door the before photos come first: the start code waits for one.
            waiting("Enter start code")
            awaitText("Take 1 before photo first").assertIsDisplayed()
            takePhoto()
            awaitPhoto("Before photo 1").assertIsDisplayed()
            next("Enter start code")

            enterStartCode(wrong(code))
            awaitText(BuiltInPartnerDesk.WRONG_START_CODE).assertIsDisplayed()
            assertFalse(app.desk.started(booking.id), "A wrong code doesn't start the visit")

            enterStartCode(code)
            awaitText("Visit started. Mark it done when you finish.").assertIsDisplayed()
            awaitText("Finish visit").assertIsDisplayed()
        }
        assertTrue(app.desk.started(booking.id))
    }

    /** Four digits that can't be the customer's: each one moved on by one. */
    private fun wrong(code: String): String = code.map { '0' + (it - '0' + 1) % 10 }.joinToString("")
}
