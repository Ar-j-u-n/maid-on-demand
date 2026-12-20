package com.maidondemand.app.journey

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.payment.TestCardOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The customer's main journey through the real screens, on the built-in backend: sign in, add a task, pay with a
 * published test card (simulated: nothing real is ever charged), and the confirmation. Runs on the desktop JVM in
 * `./gradlew unitTests`, no device.
 */
@OptIn(ExperimentalTestApi::class)
class CustomerJourneyTest {

    @Test
    fun aCustomerSignsInAddsATaskPaysByTestCardAndIsBookedWithAStartCode() = runJourney { scheduler ->
        val app = CustomerApp(scheduler)
        val customer = app.seedAddress()
        launch(app)
        val t = app.words

        SignInRobot(this, t).signIn(CUSTOMER_MOBILE)
        HomeRobot(this, t).run {
            add(serviceName(app))
            openCart()
        }
        CartRobot(this, t).run {
            choose(PaymentMethod.CARD)
            pay()
        }
        CardPageRobot(this, t).run {
            useTestCard(TestCardOutcome.SUCCEEDS)
            pay()
        }

        val confirmation = ConfirmationRobot(this, t)
        confirmation.awaitBooked().assertIsDisplayed()
        val booking = app.bookingsOf(customer).single()
        assertEquals(BookingStatus.CONFIRMED, booking.status)
        assertEquals(PaymentStatus.SUCCEEDED, booking.payment?.status)
        confirmation.startCode(booking).assertIsDisplayed()
    }

    @Test
    fun theDeclineCardShowsWhyAndBooksNothing() = runJourney { scheduler ->
        val app = CustomerApp(scheduler)
        val customer = app.seedAddress()
        launch(app)
        val t = app.words

        SignInRobot(this, t).signIn(CUSTOMER_MOBILE)
        HomeRobot(this, t).run {
            add(serviceName(app))
            openCart()
        }
        CartRobot(this, t).run {
            choose(PaymentMethod.CARD)
            pay()
        }
        CardPageRobot(this, t).run {
            useTestCard(TestCardOutcome.DECLINED)
            pay()
            awaitFailure(CheckoutFailure.PAYMENT_DECLINED).assertIsDisplayed()
        }

        // The slot may stay held for a moment, but nothing is confirmed and nothing was charged.
        val bookings = app.bookingsOf(customer)
        assertTrue(bookings.none { it.status == BookingStatus.CONFIRMED }, "No booking is confirmed: $bookings")
        assertTrue(bookings.none { it.payment?.status == PaymentStatus.SUCCEEDED }, "Nothing is charged: $bookings")
    }

    /** The task the journeys book: sweeping and mopping, under the name the server gives it once Home has loaded. */
    private fun androidx.compose.ui.test.ComposeUiTest.serviceName(app: CustomerApp): String {
        awaitThat("Home has the catalogue") { app.graph.storefront.service(TEST_ADDRESS.cityId, SERVICE_ID) != null }
        return app.graph.storefront.service(TEST_ADDRESS.cityId, SERVICE_ID)!!.name
    }

    private companion object {
        const val SERVICE_ID = "sweeping-mopping"
    }
}
