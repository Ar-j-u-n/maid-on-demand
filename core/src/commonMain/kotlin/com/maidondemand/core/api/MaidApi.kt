package com.maidondemand.core.api

import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.Payment
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.model.Slot
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/**
 * The client-server contract. In production this would be HTTP + JSON; here a fake (the :testing module)
 * implements it in-process. Every method throws [ApiError] on failure.
 *
 * Writes take an idempotency key: sending the same key again returns the first result instead of
 * doing the work twice, so retrying after a timeout is always safe.
 */
interface MaidApi {
    /** Sends a one-time sign-in code by SMS to [mobile]. Throws [ApiError.RateLimited] when asked too often. */
    suspend fun requestCode(mobile: String): CodeChallenge

    /** Checks the code; a wrong or expired one throws [ApiError.Invalid] on the field "code". */
    suspend fun verifyCode(challenge: CodeChallenge, code: String): Session

    /** Ends the session on the backend. Best effort: the app forgets it either way. */
    suspend fun signOut(session: Session)

    suspend fun search(query: SearchQuery): List<SearchResult>
    suspend fun professional(id: String, service: ServiceType, date: LocalDate): ProfessionalDetail

    /** The bill for one visit under the rules in force: lines, total, GST inside it, refund steps. */
    suspend fun quote(request: QuoteRequest): PriceQuote

    /** What cancelling the booking now would refund, in paise. Throws as a cancellation would. */
    suspend fun refundPreview(customerId: String, bookingId: String): Long

    /** Holds the slot for the customer (status PENDING_PAYMENT) until they pay or the hold expires. */
    suspend fun createBooking(request: CreateBookingRequest, idempotencyKey: String): Booking

    /** Charges for a held booking. Returns SUCCEEDED or PENDING; a decline throws [ApiError.PaymentDeclined]. */
    suspend fun pay(request: PayRequest, idempotencyKey: String): PaymentResult

    suspend fun booking(customerId: String, bookingId: String): Booking
    suspend fun bookings(customerId: String): List<Booking>
    /**
     * Cancels and refunds by the notice given. [refundTo] BALANCE puts a card or UPI refund in Money at once; a
     * payment made from Money always goes back to Money.
     */
    suspend fun cancel(customerId: String, bookingId: String, idempotencyKey: String, refundTo: RefundTo = RefundTo.ORIGINAL): Booking

    /** The customer's Money: balance, bonus expiry, latest movements and the top-up terms. */
    suspend fun wallet(customerId: String): Wallet

    /** Adds [amount] whole rupees with UPI or a card (simulated instruments). A decline throws [ApiError.PaymentDeclined]. */
    suspend fun topUp(customerId: String, amount: Int, method: PaymentMethod, idempotencyKey: String): Wallet

    suspend fun referral(customerId: String): ReferralStatus

    /** A new customer uses a friend's code; answers with the balance, welcome bonus included. */
    suspend fun useReferralCode(customerId: String, code: String): Wallet

    /** Every city in the catalogue, and whether professionals work there yet. */
    suspend fun cities(): List<CityStatus>

    /** The customer's saved addresses, most recently saved first. */
    suspend fun addresses(customerId: String): List<Address>

    /** Adds the address (blank id) or updates it; at most [MAX_ADDRESSES]. Answers with it as saved. */
    suspend fun saveAddress(customerId: String, address: Address): Address

    suspend fun deleteAddress(customerId: String, addressId: String)

    /** Asks to be told when we open in [cityId] (null: a place outside our list), found by [pincode]. */
    suspend fun joinWaitlist(cityId: String?, pincode: String, mobile: String?)

    companion object {
        const val MAX_ADDRESSES = 10
    }
}

/**
 * A signed-in customer. [token] proves it to the server on every call; the built-in backend has none.
 * A session saved before code sign-in existed loads with no token and still works on the built-in backend.
 */
@Serializable
data class Session(val customerId: String, val mobile: String, val token: String? = null)

/** A code sent by SMS and waiting to be typed in. [resendAt]: when the customer may ask for another. */
@Serializable
data class CodeChallenge(val id: String, val mobile: String, val resendAt: Instant)

/** The built-in backend's code, and the server's in development. Shown on the sign-in screens. */
const val DEMO_SIGN_IN_CODE = "123456"
const val SIGN_IN_CODE_LENGTH = 6

data class ProfessionalDetail(
    val professional: Professional,
    val service: ServiceType,
    val price: Int,
    val date: LocalDate,
    val openSlots: List<Slot>,
)

data class CreateBookingRequest(
    val customerId: String,
    val professionalId: String,
    val service: ServiceType,
    val startAt: Instant,
    val customer: CustomerDetails,
    /** Rupees, all to the professional. */
    val tip: Int = 0,
)

data class QuoteRequest(val professionalId: String, val service: ServiceType, val startAt: Instant, val tip: Int = 0)

/** One line of the bill. Lines add up to [PriceQuote.total]. */
data class QuoteLine(val kind: Kind, val label: String, val amount: Int) {
    enum class Kind { VISIT, SURCHARGE, TIP }
}

/** "Cancel before [until]: ₹[refund] back." */
data class RefundStep(val until: Instant, val percent: Int, val refund: Int)

/**
 * The backend's price for a visit. Prices include GST: [gstIncluded] (rupees and paise) is the tax inside
 * [total], never added on top. After the last [refunds] step, cancelling refunds nothing but the tip.
 */
data class PriceQuote(
    val ruleVersion: Int,
    val lines: List<QuoteLine>,
    val total: Int,
    val gstPercent: Int,
    val gstIncluded: Double,
    /** The professional arrives between the start and this time. */
    val arriveBy: Instant,
    val refunds: List<RefundStep>,
    val cancellationPolicy: String,
    val tipOptions: List<Int>,
)

/** [instrument]: the demo card or UPI id from the payment page; null uses the method's default demo instrument. */
data class PayRequest(
    val customerId: String,
    val bookingId: String,
    val method: PaymentMethod,
    val instrument: PaymentInstrument? = null,
)

data class PaymentResult(val booking: Booking, val payment: Payment)
