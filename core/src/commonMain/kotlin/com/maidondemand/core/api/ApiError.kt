package com.maidondemand.core.api

import com.maidondemand.core.api.CancelDenial

/**
 * Everything a call to the backend can fail with. [isTransient] marks the failures where the same
 * request may succeed if sent again (with the same idempotency key for writes).
 */
sealed class ApiError(message: String) : Exception(message) {
    open val isTransient: Boolean = false

    /** The device has no connection. Nothing reached the server. */
    class Offline : ApiError("You're offline. Check your connection and try again.") {
        override val isTransient = true
    }

    /** Nothing answered at [url] (server not running, wrong address). Nothing reached a server. */
    class Unreachable(val url: String) :
        ApiError("Can't reach the server at $url. Check that it's running and that this phone can reach it.") {
        override val isTransient = true
    }

    /** No response in time. The server may or may not have done the work. */
    class Timeout : ApiError("The server took too long to answer.") {
        override val isTransient = true
    }

    class Server(val code: Int = 500) : ApiError("Something went wrong on our side (error $code).") {
        override val isTransient = true
    }

    class Unauthorized : ApiError("Your session has ended. Log in again.")

    /** The server refused this account here (wrong app, suspended). Retrying won't help. */
    class Forbidden(message: String) : ApiError(message)

    /** Asked too often, e.g. for sign-in codes. Try again after [retryAfterSeconds]. */
    class RateLimited(val retryAfterSeconds: Long, message: String) : ApiError(message)
    class NotFound(what: String) : ApiError("$what was not found.")
    /** [fields] holds the server's sentence for each form field it refused, when it says. */
    class Invalid(val field: String, message: String, val fields: Map<String, String> = emptyMap()) : ApiError(message)

    /** Someone else holds or booked the slot. */
    class SlotUnavailable : ApiError("Someone just booked this slot. Pick another time.")

    /** Nobody is free then in their usual hours any more: booking it now needs the customer's OK to a boost. */
    class BoostNeeded(message: String) : ApiError(message)

    /** The 10-minute hold on the slot ran out before payment. */
    class HoldExpired : ApiError("Your hold on this slot expired. Pick the slot again.")

    class PaymentDeclined(val reason: String) : ApiError(reason)
    class NotCancellable(val reason: CancelDenial) : ApiError(reason.message)

    /** The same idempotency key was sent with a different request: a client bug, never retried. */
    class IdempotencyMismatch : ApiError("This request conflicts with an earlier one. Start again.")
}
