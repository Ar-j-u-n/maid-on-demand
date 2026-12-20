package com.maidondemand.core.data

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.PaymentResult
import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.api.ProfessionalDetail
import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.storage.SecretStore
import com.maidondemand.core.util.IdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json

/** Whether the device is online. Simulated here; ConnectivityManager / NWPathMonitor in production. */
interface ConnectivityMonitor {
    val isOnline: Flow<Boolean>
    val isOnlineNow: Boolean
}

class SimulatedConnectivity(private val simulation: SimulationController) : ConnectivityMonitor {
    override val isOnline: Flow<Boolean> = simulation.settings.map { !it.offline }.distinctUntilChanged()
    override val isOnlineNow: Boolean get() = !simulation.settings.value.offline
}

suspend fun ConnectivityMonitor.awaitOnline() { isOnline.first { it } }

/** The logged-in customer, kept across restarts in [secrets] (the session holds the sign-in token). */
class SessionRepository(
    private val api: MaidApi,
    private val secrets: SecretStore,
    private val retry: RetryPolicy = RetryPolicy(),
    /** Runs the server sign-out after the screen that asked for it has gone. */
    private val background: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _session = MutableStateFlow(load())
    val session: StateFlow<Session?> = _session.asStateFlow()

    fun requireSession(): Session = _session.value ?: throw ApiError.Unauthorized()

    /**
     * Step one of sign-in. Not retried: a lost answer may still have sent an SMS, and asking again too
     * soon is refused. The customer taps "Resend" instead.
     */
    suspend fun requestCode(mobile: String): CodeChallenge = api.requestCode(mobile)

    /** Step two. A wrong code throws [ApiError.Invalid] on "code"; only transient failures are retried. */
    suspend fun verify(challenge: CodeChallenge, code: String): Session {
        val session = retry.run { api.verifyCode(challenge, code) }
        secrets.putString(SESSION_KEY, json.encodeToString(Session.serializer(), session))
        _session.value = session
        return session
    }

    /**
     * Forgets the session at once and tells the backend in the background (best effort). [tellServer] is
     * false when the backend already ended it (it answered 401).
     */
    fun logout(tellServer: Boolean = true) {
        val ended = _session.value
        secrets.remove(SESSION_KEY)
        _session.value = null
        if (tellServer && ended?.token != null) background.launch { runCatching { api.signOut(ended) } }
    }

    /**
     * Runs a signed-in call. If the backend says the session has ended (signed out elsewhere, account
     * suspended or deleted, or a session from the other backend), forgets it so the app returns to sign-in.
     */
    suspend fun <T> signedIn(call: suspend (Session) -> T): T {
        val current = requireSession()
        return try {
            call(current)
        } catch (e: ApiError.Unauthorized) {
            if (_session.value == current) logout(tellServer = false)
            throw e
        }
    }

    private fun load(): Session? = secrets.getString(SESSION_KEY)?.let {
        runCatching { json.decodeFromString(Session.serializer(), it) }.getOrNull()
    }

    companion object {
        /** The session's key in [SecretStore]. Versions before secure storage kept it in the settings under this key. */
        const val SESSION_KEY = "session"
    }
}

class CatalogRepository(private val api: MaidApi, private val retry: RetryPolicy = RetryPolicy()) {
    suspend fun search(query: SearchQuery): List<SearchResult> = retry.run { api.search(query) }

    suspend fun professional(id: String, service: ServiceType, date: LocalDate): ProfessionalDetail =
        retry.run { api.professional(id, service, date) }

    suspend fun quote(request: QuoteRequest): PriceQuote = retry.run { api.quote(request) }
}

/**
 * Bookings for the logged-in customer. Every write takes its idempotency key from the caller (who keeps
 * it across retries and process death) and reuses it on every retry here.
 */
class BookingRepository(
    private val api: MaidApi,
    private val session: SessionRepository,
    private val ids: IdGenerator,
    private val retry: RetryPolicy = RetryPolicy(),
) {
    private val cache = MutableStateFlow<Map<String, Booking>>(emptyMap())

    /** Last known copy of each booking, so screens can show something at once while they refresh. */
    fun cached(id: String): Booking? = cache.value[id]

    suspend fun createBooking(
        request: (customerId: String) -> CreateBookingRequest,
        idempotencyKey: String,
        onRetry: (Int, ApiError) -> Unit = { _, _ -> },
    ): Booking {
        return session.signedIn { me ->
            retry.run(onRetry) { api.createBooking(request(me.customerId), idempotencyKey) }
        }.also(::remember)
    }

    suspend fun pay(
        bookingId: String,
        method: PaymentMethod,
        idempotencyKey: String,
        onRetry: (Int, ApiError) -> Unit = { _, _ -> },
        instrument: PaymentInstrument? = null,
    ): PaymentResult {
        return session.signedIn { me ->
            retry.run(onRetry) { api.pay(PayRequest(me.customerId, bookingId, method, instrument), idempotencyKey) }
        }.also { remember(it.booking) }
    }

    suspend fun booking(id: String): Booking =
        session.signedIn { me -> retry.run { api.booking(me.customerId, id) } }.also(::remember)

    /** A single status check with no retries: used when polling, where the poll loop is the retry. */
    suspend fun bookingOnce(id: String): Booking =
        session.signedIn { me -> api.booking(me.customerId, id) }.also(::remember)

    suspend fun bookings(): List<Booking> =
        session.signedIn { me -> retry.run { api.bookings(me.customerId) } }.also { list -> list.forEach(::remember) }

    /** One cancel attempt = one key, reused across retries, so a lost response can't turn into "already cancelled". */
    suspend fun cancel(
        id: String,
        idempotencyKey: String = ids.idempotencyKey(),
        refundTo: RefundTo = RefundTo.ORIGINAL,
    ): Booking =
        session.signedIn { me -> retry.run { api.cancel(me.customerId, id, idempotencyKey, refundTo) } }.also(::remember)

    /** What cancelling now would refund, in paise. A read: safe to retry. */
    suspend fun refundPreview(id: String): Long =
        session.signedIn { me -> retry.run { api.refundPreview(me.customerId, id) } }

    /** Keep a booking that came from elsewhere (the cart) so its screens open at once. */
    fun remember(booking: Booking) {
        cache.value = cache.value + (booking.id to booking)
    }
}

/**
 * The signed-in customer's Money. [cached] is the last balance seen for whoever is signed in now, so checkout
 * and the account screen can show it at once while they refresh.
 */
class WalletRepository(
    private val api: MaidApi,
    private val session: SessionRepository,
    private val retry: RetryPolicy = RetryPolicy(),
) {
    private val cache = MutableStateFlow<Pair<String, Wallet>?>(null)

    /** Never another customer's: the cache is keyed by who asked. */
    fun cached(): Wallet? = cache.value?.takeIf { it.first == session.session.value?.customerId }?.second

    suspend fun wallet(): Wallet = session.signedIn { me -> retry.run { api.wallet(me.customerId) }.also { remember(me, it) } }

    /** One top-up = one key, reused on every retry: a lost answer never adds the money twice. */
    suspend fun topUp(amount: Int, method: PaymentMethod, idempotencyKey: String): Wallet =
        session.signedIn { me -> retry.run { api.topUp(me.customerId, amount, method, idempotencyKey) }.also { remember(me, it) } }

    suspend fun referral(): ReferralStatus = session.signedIn { me -> retry.run { api.referral(me.customerId) } }

    suspend fun useReferralCode(code: String): Wallet =
        session.signedIn { me -> retry.run { api.useReferralCode(me.customerId, code) }.also { remember(me, it) } }

    private fun remember(me: Session, wallet: Wallet) {
        cache.value = me.customerId to wallet
    }
}

/**
 * Where the customer can be served: the city list and their saved addresses. Saving
 * is not retried blindly: a timed-out add could have been stored, so the list is read again instead.
 */
class PlacesRepository(
    private val api: MaidApi,
    private val session: SessionRepository,
    private val retry: RetryPolicy = RetryPolicy(),
) {
    /** Not cached here: the built-in backend and the server serve different cities. */
    suspend fun cities(): List<CityStatus> = retry.run { api.cities() }

    suspend fun addresses(): List<Address> = session.signedIn { me -> retry.run { api.addresses(me.customerId) } }

    suspend fun save(address: Address): Address = session.signedIn { me ->
        if (address.id.isNotBlank()) retry.run { api.saveAddress(me.customerId, address) } else api.saveAddress(me.customerId, address)
    }

    suspend fun delete(addressId: String) = session.signedIn { me -> retry.run { api.deleteAddress(me.customerId, addressId) } }

    suspend fun notifyMe(cityId: String?, pincode: String) =
        retry.run { api.joinWaitlist(cityId, pincode, session.session.value?.mobile) }
}
