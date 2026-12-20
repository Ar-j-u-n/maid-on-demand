package com.maidondemand.app.navigation

import kotlinx.serialization.Serializable

// Type-safe routes. Arguments are kept to strings and booleans: they are restored from the saved back
// stack after process death, so they must hold everything a screen needs to rebuild itself.

@Serializable data object LoginRoute

/** Home: the address, Instant and Schedule, and every task. The first tab. */
@Serializable data object HomeRoute

/** A service's page, by its id in the server's catalogue. */
@Serializable data class ServiceRoute(val serviceId: String)

/** The cart. */
@Serializable data object CartRoute

/**
 * "Schedule for later": the day and start time, as a page. [thenCart] goes on to the cart once a time is
 * chosen (opened from Home); otherwise it goes back to where it was opened (the cart).
 */
@Serializable data class ScheduleRoute(val thenCart: Boolean)

/** The map, to place the pin on a new address. */
@Serializable data object LocationRoute

/**
 * Choosing a professional yourself, step 1: the search (area, service, day, time of day, rating, price).
 * [service] is a service type's name ("CLEANING") when opened from a service page.
 */
@Serializable data class FindRoute(val service: String? = null)

/**
 * Step 2: who matches the search. Every field is text so the search comes back as it was after process death;
 * see [com.maidondemand.app.feature.pros.toQuery].
 */
@Serializable data class ResultsRoute(
    val city: String,
    val service: String,
    val date: String,
    val timeOfDay: String? = null,
    val minRating: String? = null,
    val maxPrice: String? = null,
    val area: String? = null,
)

/** Step 3: one professional, and their open times on [date] (ISO, IST) for [service]. */
@Serializable data class ProfessionalRoute(val id: String, val service: String, val date: String)

/** Step 4: review and pay for a 60-minute visit by [professionalId] starting at [start] (an ISO instant). */
@Serializable data class ReviewPayRoute(val professionalId: String, val service: String, val start: String)

/**
 * The simulated card or UPI page. [method] is "CARD" or "UPI"; [from] is the page whose checkout it pays for:
 * [PaymentRoute.FROM_CART] or [PaymentRoute.FROM_REVIEW] (review and pay, just below it on the back stack).
 */
@Serializable data class PaymentRoute(val method: String, val from: String) {
    companion object {
        const val FROM_CART = "cart"
        const val FROM_REVIEW = "review"
    }
}

@Serializable data class ConfirmationRoute(val bookingId: String)

@Serializable data object BookingsRoute

@Serializable data class BookingDetailRoute(val bookingId: String)

@Serializable data object DevToolsRoute

@Serializable data object AccountRoute

/** The in-app balance: add money, invite friends, see every movement. */
@Serializable data object MoneyRoute

/** The Pass: services free on a few short visits; the customer's own, or buying one. */
@Serializable data object PassRoute

/** Help and support: the customer's reports and refunds, and the questions everyone asks. */
@Serializable data object HelpRoute

@Serializable data object DesignSystemRoute
