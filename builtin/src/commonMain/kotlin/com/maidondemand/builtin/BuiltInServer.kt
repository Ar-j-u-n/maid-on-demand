package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.PaymentResult
import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.ProfessionalDetail
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.WalletEntryType
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.store.BookedTask
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

/**
 * The built-in backend's server: business rules and data, with no network concerns (see [SimulatedNetwork] for
 * those). It keeps the maid-booking server's customer rules so the app behaves the same without one.
 *
 * - One [Mutex] serialises every read-modify-write, so two customers can never both take a slot.
 * - Writes are idempotent per key: a repeated key with the same request returns the first result;
 *   with a different request it is rejected.
 * - State is saved to [store] after every write, like a real server's database: bookings survive an
 *   app restart or process death.
 * - Holds expire lazily: whenever bookings are read, stale holds are moved to EXPIRED first.
 *
 * This class is the front desk: it takes the lock and hands each call to the desk that does it ([SignInCodes],
 * [CatalogueDesk], [BookingDesk], [PaymentDesk], [RefundDesk], [MoneyDesk], [PlacesDesk]), all sharing one
 * [ServerRecords] and one [Diary] of who is busy when.
 */
class BuiltInServer(
    clock: AppClock,
    private val simulation: SimulationController,
    ids: IdGenerator,
    store: KeyValueStore,
    /** Who works where, and for what. */
    val professionals: List<Professional> = SeedData.professionals,
    holdDuration: Duration = 10.minutes,
    pendingPaymentDelay: Duration = 8.seconds,
    /** Share of slots already taken by other (imaginary) customers, so the calendar looks lived-in. */
    otherCustomersLoad: Int = 20,
    /** Prices, surcharges, tips and refunds: the server's starting rules. */
    business: BusinessRules = BusinessRules.STANDARD,
) {
    private val mutex = Mutex()
    private val records = ServerRecords(store, clock)
    private val rules = SlotRules(clock.zone)
    private val diary = Diary(records, clock, otherCustomersLoad)
    private val codes = SignInCodes(clock)
    private val catalogue = CatalogueDesk(professionals, diary, rules, clock, business)
    private val money = MoneyDesk(records, clock, ids, simulation, business)
    private val holds = BookingDesk(records, diary, money, rules, clock, ids, simulation, professionals, business, holdDuration)
    private val payments = PaymentDesk(records, money, clock, ids, simulation, pendingPaymentDelay)
    private val refunds = RefundDesk(records, money, clock, business)
    private val places = PlacesDesk(records, ids)

    /**
     * The id of every booking this server changes (held, paid, cancelled, refunded, lapsed), as it changes: what
     * the maid-booking server sends as live events, so a screen showing it reloads at once.
     */
    val changedBookings: SharedFlow<String> = records.changedBookings

    // ---------- Auth (see SignInCodes for the rules) ----------

    suspend fun requestCode(mobile: String): CodeChallenge = locked { codes.request(mobile) }

    suspend fun verifyCode(challengeId: String, code: String): Session = locked { codes.verify(challengeId, code) }

    // ---------- Catalogue ----------

    suspend fun search(query: SearchQuery): List<SearchResult> = current { catalogue.search(query) }

    suspend fun professional(id: String, service: ServiceType, date: LocalDate): ProfessionalDetail =
        current { catalogue.professional(id, service, date) }

    /** The bill for one visit. Checks the slot's shape and timing, not whether it is still free. */
    suspend fun quote(request: QuoteRequest): PriceQuote = locked { catalogue.quote(request) }

    // ---------- Bookings ----------

    suspend fun createBooking(request: CreateBookingRequest, key: String): Booking = current { holds.createBooking(request, key) }

    suspend fun pay(request: PayRequest, key: String): PaymentResult = current { payments.pay(request, key) }

    suspend fun booking(customerId: String, bookingId: String): Booking = current { holds.booking(customerId, bookingId) }

    suspend fun bookings(customerId: String): List<Booking> = current { holds.bookings(customerId) }

    suspend fun cancel(
        customerId: String,
        bookingId: String,
        key: String,
        refundTo: RefundTo = RefundTo.ORIGINAL,
    ): Booking = current { refunds.cancel(customerId, bookingId, key, refundTo) }

    /** What cancelling now would refund, in whole rupees (rounded down). */
    suspend fun refundPreview(customerId: String, bookingId: String): Int = current { refunds.refundPreview(customerId, bookingId) }

    /** What cancelling now would refund, in paise: all of it to the paisa when it is all, else [refundPreview]'s. */
    suspend fun refundPreviewPaise(customerId: String, bookingId: String): Long =
        current { refunds.refundPreviewPaise(customerId, bookingId) }

    // ---------- Money ----------

    suspend fun wallet(customerId: String): Wallet = current { money.walletOf(customerId) }

    /** Adds whole rupees with UPI or a card. A repeated key answers with the balance; a declined one can be retried. */
    suspend fun topUp(customerId: String, amount: Int, method: PaymentMethod, key: String): Wallet =
        current { money.topUp(customerId, amount, method, key) }

    suspend fun referral(customerId: String): ReferralStatus = current { money.referral(customerId) }

    suspend fun useReferralCode(customerId: String, code: String): Wallet = current { money.useReferralCode(customerId, code) }

    // ---------- Places ----------

    suspend fun cities(): List<CityStatus> = locked { catalogue.cities() }

    suspend fun addresses(customerId: String): List<Address> = locked { places.addresses(customerId) }

    suspend fun saveAddress(customerId: String, address: Address): Address = locked { places.saveAddress(customerId, address) }

    suspend fun deleteAddress(customerId: String, addressId: String) = locked { places.deleteAddress(customerId, addressId) }

    suspend fun joinWaitlist(cityId: String?, pincode: String, mobile: String?) = locked { places.joinWaitlist(cityId, pincode, mobile) }

    // ---------- The shop: cart bookings, Money moves, accounts ----------

    /**
     * A cart visit the shop has priced, for [bookCart]: the professionals who could take it, best first; when it
     * starts and how long it lasts; from when they must be free ([freeFrom]: for Instant, from now, so they can travel
     * there); what they do; and its bill, in paise.
     */
    data class CartVisit(
        val customerId: String,
        val candidates: List<Professional>,
        val start: Instant,
        val minutes: Int,
        val freeFrom: Instant,
        val service: ServiceType,
        val tasks: List<BookedTask>,
        val customer: CustomerDetails,
        val pricePaise: Long,
        val surchargePaise: Long,
        val tipPaise: Long,
        val discountPaise: Long = 0,
        val discountLabel: String? = null,
        /** The picture in the customer's lists: the first task's. */
        val image: String? = null,
        /** The booking's name, as the server writes it ("Cleaning + 2 more"). */
        val title: String = "",
    )

    /**
     * Holds a cart visit for the customer, unpaid, with the first of [CartVisit.candidates] who is free for all of it
     * (no one free: [ApiError.SlotUnavailable]). Idempotent per [key], like [createBooking]; pay it with [pay].
     */
    suspend fun bookCart(visit: CartVisit, fingerprint: String, key: String): Booking = current { holds.bookCart(visit, fingerprint, key) }

    /** Who is free when, with every booking as it stands now: for the shop's times and Instant. */
    fun interface Availability {
        /** [pro] works from [start] to [end] and has nothing else from [freeFrom] to [end]. */
        fun isFree(pro: Professional, freeFrom: Instant, start: Instant, end: Instant): Boolean
    }

    /** Answers [question] about who is free, all of it against the same moment's bookings. */
    suspend fun <T> availability(question: (Availability) -> T): T = current { question(Availability(diary::isFree)) }

    /** Every booking of the customer's that the shop needs to look at (ratings, favourites, the live visit). */
    suspend fun allBookings(customerId: String): List<Booking> = bookings(customerId)

    /**
     * Pays a whole visit back, tip included (a support report settled in the customer's favour): into Money when
     * [refundTo] is BALANCE or Money paid for it, else to the card or UPI that paid (simulated). Once per booking:
     * null when it was never paid or is refunded already.
     */
    suspend fun refundVisit(customerId: String, bookingId: String, refundTo: RefundTo): Booking? =
        locked { refunds.refundVisit(customerId, bookingId, refundTo) }

    /** When the booking's money went back, if it did. */
    suspend fun refundedAt(bookingId: String): Instant? = locked { refunds.refundedAt(bookingId) }

    /** Whether the developer menu says the next card or UPI payment is declined (simulated). */
    fun paymentDeclined(): Boolean = simulation.shouldFail(Failure.PAYMENT_DECLINED)

    /**
     * Pays [rupees] from the customer's Money (bonus first, as for a visit), once per [reference]. Not enough:
     * [ApiError.PaymentDeclined] with how much there is.
     */
    suspend fun spendMoney(customerId: String, rupees: Int, note: String, reference: String) =
        locked { money.spendMoney(customerId, rupees, note, reference) }

    /** Adds [paise] to the customer's Money as cash, once per [reference]; answers with the balance. */
    suspend fun addMoney(customerId: String, paise: Long, type: WalletEntryType, note: String, reference: String): Wallet =
        locked { money.addMoney(customerId, paise, type, note, reference) }

    /**
     * Forgets the customer: addresses, Money and referral entries go; their bookings stay for the professionals'
     * records, without their name, number or address.
     */
    suspend fun forgetCustomer(customerId: String) = locked { records.forget(customerId) }

    /** Developer menu: forget every booking. */
    suspend fun reset() = locked { records.save(ServerState()) }

    /** Developer menu: how many bookings the server holds (all customers). */
    suspend fun bookingCount(): Int = locked { records.state.bookings.size }

    /** Runs [work] with the lock held. */
    private suspend fun <T> locked(work: () -> T): T = mutex.withLock { work() }

    /** Runs [work] with the lock held, on bookings as they stand now: holds that ran out lapse first (see [BookingDesk.expireHolds]). */
    private suspend fun <T> current(work: () -> T): T = mutex.withLock {
        holds.expireHolds()
        work()
    }
}
