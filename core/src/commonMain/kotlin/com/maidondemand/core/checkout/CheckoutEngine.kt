package com.maidondemand.core.checkout

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.data.BookingRepository
import com.maidondemand.core.data.ConnectivityMonitor
import com.maidondemand.core.data.awaitOnline
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * Client side of "Review & Pay". Two server calls, each with its own idempotency key:
 *
 *   READY --pay--> HOLDING_SLOT --held--> PAYING --succeeded--> CONFIRMED
 *                       |                    |--pending / no answer--> CONFIRMING --> CONFIRMED
 *                       |                    |                              |--> FAILED(PAYMENT_UNKNOWN | NOT_CHARGED | ...)
 *                       |                    `--declined--> FAILED(PAYMENT_DECLINED)   (new payment key)
 *                       `--slot taken / invalid / no answer--> FAILED(...)
 *
 * Rules that keep money safe:
 * - [pay] is ignored while a step is running, so a double tap can't start two attempts.
 * - The booking key is fixed for the whole checkout; the payment key changes only after a definite
 *   decline (or a method change when no payment is in doubt). Every retry reuses the current key,
 *   so a retried request can never hold twice or charge twice.
 * - If a payment's outcome is unknown, we never pay again: we ask the server for the booking's
 *   status until it is definite, and only then allow another attempt.
 * - [snapshot] is saved by the ViewModel on every change. After process death a checkout that was
 *   PAYING or CONFIRMING resumes by checking status, not by paying.
 */
class CheckoutEngine(
    private val bookings: BookingRepository,
    private val ids: IdGenerator,
    private val connectivity: ConnectivityMonitor,
    private val scope: CoroutineScope,
    restored: CheckoutSnapshot? = null,
    existingBookingId: String? = null,
    private val pollSchedule: List<Duration> = DEFAULT_POLL_SCHEDULE,
) {
    private val _state = MutableStateFlow(
        restored ?: CheckoutSnapshot(
            bookingKey = ids.idempotencyKey(),
            paymentKey = ids.idempotencyKey(),
            bookingId = existingBookingId,
            holdRequested = existingBookingId != null,
        ),
    )
    val state: StateFlow<CheckoutSnapshot> = _state.asStateFlow()
    val snapshot: CheckoutSnapshot get() = _state.value

    private var job: Job? = null

    init {
        when (restored?.step) {
            // The hold call may or may not have landed; repeating it with the same key is safe, so wait for Pay.
            CheckoutStep.HOLDING_SLOT -> update { it.copy(step = CheckoutStep.READY, attempt = 1) }
            // A payment may have been taken: find out, never pay blindly.
            CheckoutStep.PAYING, CheckoutStep.CONFIRMING -> restored.bookingId?.let { id -> job = scope.launch { confirmPayment(id) } }
                ?: update { it.copy(step = CheckoutStep.READY) }
            else -> Unit
        }
    }

    val isBusy: Boolean get() = _state.value.isBusy

    /** True when the customer may tap Pay now. */
    val canPay: Boolean get() = _state.value.canPay

    fun selectMethod(method: PaymentMethod) {
        val s = _state.value
        if (s.method == method || !canPay) return
        // A new method is a new payment attempt. Safe: canPay means no earlier payment is in doubt.
        update { it.copy(method = method, instrument = null, paymentKey = ids.idempotencyKey()) }
    }

    /**
     * Pays the next attempt with [instrument], from the card or UPI page (its method becomes the method). Another
     * instrument is a new payment attempt, so it gets a new payment key; the same one keeps the key. Ignored, and
     * false, while a payment can't start.
     */
    fun use(instrument: PaymentInstrument): Boolean {
        val s = _state.value
        if (!canPay) return false
        if (s.instrument == instrument && s.method == instrument.method) return true
        update { it.copy(method = instrument.method, instrument = instrument, paymentKey = ids.idempotencyKey()) }
        return true
    }

    /**
     * Starts holding the slot (if not yet held) and paying. [request] builds the hold request for a
     * customer id. Returns false if ignored: already running, finished, or the slot must be re-picked.
     */
    fun pay(request: (customerId: String) -> CreateBookingRequest): Boolean =
        payWith { key, onRetry -> bookings.createBooking(request, key, onRetry) }

    /**
     * Like [pay], for any way of creating the booking (the cart: the server picks the professional).
     * [hold] gets the checkout's fixed booking key, so a retry never books twice.
     */
    fun payWith(hold: suspend (idempotencyKey: String, onRetry: (Int, ApiError) -> Unit) -> Booking): Boolean {
        if (job?.isActive == true || !canPay) return false
        // Change state before launching, so a second tap in the same frame already sees "busy".
        val first = if (_state.value.bookingId == null) CheckoutStep.HOLDING_SLOT else CheckoutStep.PAYING
        update { it.copy(step = first, failure = null, failureDetail = null, attempt = 1, holdRequested = true) }
        job = scope.launch { run(hold) }
        return true
    }

    /** "Check payment status" after an unknown outcome. */
    fun checkStatus(): Boolean {
        val s = _state.value
        val id = s.bookingId ?: return false
        if (job?.isActive == true || s.failure != CheckoutFailure.PAYMENT_UNKNOWN) return false
        update { it.copy(step = CheckoutStep.CONFIRMING, failure = null, failureDetail = null) }
        job = scope.launch { confirmPayment(id) }
        return true
    }

    private suspend fun run(hold: suspend (String, (Int, ApiError) -> Unit) -> Booking) {
        val bookingId = _state.value.bookingId ?: hold(hold) ?: return
        payFor(bookingId)
    }

    private suspend fun hold(create: suspend (String, (Int, ApiError) -> Unit) -> Booking): String? {
        val booking = try {
            create(_state.value.bookingKey, ::onRetry)
        } catch (e: ApiError) {
            fail(holdFailure(e), e.message)
            return null
        }
        update { it.copy(bookingId = booking.id, step = CheckoutStep.PAYING, attempt = 1) }
        return when (booking.status) {
            BookingStatus.CONFIRMED -> { confirmed(booking); null } // replay of a checkout that already finished
            BookingStatus.PENDING_PAYMENT -> booking.id
            BookingStatus.EXPIRED -> { fail(CheckoutFailure.HOLD_EXPIRED); null }
            BookingStatus.CANCELLED -> { fail(CheckoutFailure.BOOKING_CANCELLED); null }
        }
    }

    private suspend fun payFor(bookingId: String) {
        update { it.copy(step = CheckoutStep.PAYING, attempt = 1) }
        val s = _state.value
        try {
            val result = bookings.pay(bookingId, s.method, s.paymentKey, onRetry = ::onRetry, instrument = s.instrument)
            when (result.payment.status) {
                PaymentStatus.SUCCEEDED -> confirmed(result.booking)
                PaymentStatus.PENDING -> confirmPayment(bookingId)
                PaymentStatus.DECLINED -> declined(result.payment.declineReason)
            }
        } catch (e: ApiError.PaymentDeclined) {
            declined(e.reason)
        } catch (e: ApiError) {
            // No definite answer after retries: the charge may or may not have happened. Ask, don't guess.
            if (e.isTransient) confirmPayment(bookingId) else fail(payFailure(e), e.message)
        }
    }

    /** Polls the booking until the payment is definitely settled one way or the other. */
    private suspend fun confirmPayment(bookingId: String) {
        update { it.copy(step = CheckoutStep.CONFIRMING, failure = null, failureDetail = null) }
        for (wait in pollSchedule) {
            if (!connectivity.isOnlineNow) connectivity.awaitOnline()
            val booking = try {
                bookings.bookingOnce(bookingId)
            } catch (e: ApiError) {
                if (e.isTransient) { delay(wait); continue }
                fail(payFailure(e), e.message)
                return
            }
            val payment = booking.payment
            when {
                booking.status == BookingStatus.CONFIRMED -> return confirmed(booking)
                booking.status == BookingStatus.EXPIRED -> return fail(CheckoutFailure.HOLD_EXPIRED)
                booking.status == BookingStatus.CANCELLED -> return fail(CheckoutFailure.BOOKING_CANCELLED)
                // The payment never reached the server. Sending it again (same key) is safe.
                payment == null -> return fail(CheckoutFailure.NOT_CHARGED)
                payment.status == PaymentStatus.DECLINED -> return declined(payment.declineReason)
                else -> delay(wait) // PENDING with the bank: keep asking
            }
        }
        fail(CheckoutFailure.PAYMENT_UNKNOWN)
    }

    private fun confirmed(booking: Booking) =
        update { it.copy(step = CheckoutStep.CONFIRMED, confirmedBookingId = booking.id, bookingId = booking.id, failure = null) }

    private fun declined(reason: String?) = update {
        it.copy(
            step = CheckoutStep.FAILED,
            failure = CheckoutFailure.PAYMENT_DECLINED,
            failureDetail = reason,
            paymentKey = ids.idempotencyKey(), // a declined attempt is finished; the next one is new
        )
    }

    private fun fail(failure: CheckoutFailure, detail: String? = null) =
        update { it.copy(step = CheckoutStep.FAILED, failure = failure, failureDetail = detail) }

    private fun onRetry(attempt: Int, @Suppress("UNUSED_PARAMETER") error: ApiError) = update { it.copy(attempt = attempt + 1) }

    private fun update(transform: (CheckoutSnapshot) -> CheckoutSnapshot) = _state.update(transform)

    private fun holdFailure(e: ApiError): CheckoutFailure = when (e) {
        is ApiError.SlotUnavailable -> CheckoutFailure.SLOT_TAKEN
        is ApiError.BoostNeeded -> CheckoutFailure.BOOST_NEEDED
        is ApiError.Invalid -> if (e.field == "slot" || e.field == "start") CheckoutFailure.SLOT_INVALID else CheckoutFailure.DETAILS_INVALID
        is ApiError.Offline -> CheckoutFailure.OFFLINE
        else -> if (e.isTransient) CheckoutFailure.NOT_CHARGED else CheckoutFailure.UNEXPECTED
    }

    private fun payFailure(e: ApiError): CheckoutFailure = when (e) {
        is ApiError.HoldExpired -> CheckoutFailure.HOLD_EXPIRED
        is ApiError.Invalid -> if (e.field == "booking") CheckoutFailure.BOOKING_CANCELLED else CheckoutFailure.UNEXPECTED
        else -> CheckoutFailure.UNEXPECTED
    }

    companion object {
        /** ~30 s of status checks, then hand over to the customer with "Check status". */
        val DEFAULT_POLL_SCHEDULE: List<Duration> = listOf(1, 2, 2, 3, 4, 5, 5, 8).map { it.seconds }
    }
}

@Serializable
enum class CheckoutStep { READY, HOLDING_SLOT, PAYING, CONFIRMING, CONFIRMED, FAILED }

@Serializable
enum class CheckoutFailure(
    val title: String,
    val message: String,
    /** The customer can tap Pay again on this screen. */
    val allowsPayRetry: Boolean,
    /** The slot is gone; the customer has to pick a slot again. */
    val needsNewSlot: Boolean = false,
) {
    SLOT_TAKEN("This slot was just booked", "Someone else booked it a moment ago. Pick another time.", false, needsNewSlot = true),
    /** Nothing was booked or charged; the bill now shows the boost and paying again agrees to it. */
    BOOST_NEEDED("Nobody's free then without a boost", "We've added the boost to your total. Check it, then pay again.", true),
    SLOT_INVALID("That time is no longer available", "It has passed or is too soon. Pick another time.", false, needsNewSlot = true),
    HOLD_EXPIRED("Your hold on the slot expired", "Slots are held for 10 minutes while you pay. Pick the slot again.", false, needsNewSlot = true),
    BOOKING_CANCELLED("This booking was cancelled", "Pick a slot to book again.", false, needsNewSlot = true),
    PAYMENT_DECLINED("Payment declined", "You haven't been charged. Try again or use another method.", true),
    NOT_CHARGED("We couldn't reach the server", "You haven't been charged. Try again; it's safe to.", true),
    OFFLINE("You're offline", "You haven't been charged. Connect and try again.", true),
    PAYMENT_UNKNOWN(
        "We're still confirming your payment",
        "Your bank hasn't told us the result yet. Please don't pay again; check the status in a moment.",
        false,
    ),
    DETAILS_INVALID("Check your details", "Some details need fixing before you can pay.", true),
    UNEXPECTED("Something went wrong", "Please start again.", false, needsNewSlot = true),
}

/** Everything needed to rebuild a checkout after process death. Serializable into SavedStateHandle. */
@Serializable
data class CheckoutSnapshot(
    val bookingKey: String,
    val paymentKey: String,
    val bookingId: String? = null,
    val step: CheckoutStep = CheckoutStep.READY,
    val failure: CheckoutFailure? = null,
    val failureDetail: String? = null,
    val method: PaymentMethod = PaymentMethod.UPI,
    /** Attempt number of the running request, for "Retrying (2 of 3)". */
    val attempt: Int = 1,
    /** Once a hold request has been sent, the customer details are locked: they're part of that request. */
    val holdRequested: Boolean = false,
    val confirmedBookingId: String? = null,
    /** The demo card or UPI id chosen on the payment page; null pays the method's default demo instrument. */
    val instrument: PaymentInstrument? = null,
) {
    val isBusy: Boolean get() = step == CheckoutStep.HOLDING_SLOT || step == CheckoutStep.PAYING || step == CheckoutStep.CONFIRMING

    /** The customer may tap Pay now: nothing running, and no payment whose outcome is in doubt. */
    val canPay: Boolean get() = step == CheckoutStep.READY || (step == CheckoutStep.FAILED && failure?.allowsPayRetry == true)
}
