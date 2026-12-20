package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CancelState
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.WalletEntry
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.time.AppClock
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The built-in server's data, like a real server's database: one [ServerState] saved to [store] after every write, so
 * bookings survive an app restart or process death. Also the lookups every desk of the server shares: a booking by id
 * or by its owner, the idempotency check, and a booking as the server answers it.
 *
 * Not locked itself: [BuiltInServer] calls every desk, and so this, with its lock held.
 */
internal class ServerRecords(private val store: KeyValueStore, private val clock: AppClock) {
    private val json = Json { ignoreUnknownKeys = true }
    private val changed = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** Everything the server keeps, as it stands now. Change it only with [save]. */
    var state: ServerState = load()
        private set

    /** The id of every booking [save] changes, as it changes. */
    val changedBookings: SharedFlow<String> = changed.asSharedFlow()

    /** Makes [next] the state, tells [changedBookings] which bookings changed and writes it all to the store. */
    fun save(next: ServerState) {
        val before = state.bookings.associateBy { it.id }
        state = next
        next.bookings.filter { before[it.id] != it }.forEach { changed.tryEmit(it.id) }
        store.putString(STORE_KEY, json.encodeToString(ServerState.serializer(), next))
    }

    fun bookingById(id: String): Booking = state.bookings.find { it.id == id } ?: throw ApiError.NotFound("Booking")

    /** The customer's own booking; someone else's is "not found", so others' bookings are never revealed. */
    fun ownBooking(customerId: String, bookingId: String): Booking {
        val booking = bookingById(bookingId)
        if (booking.customerId != customerId) throw ApiError.NotFound("Booking")
        return booking
    }

    /**
     * What an earlier write with [key] did, when it was this same request ([fingerprint]); null when the key is new.
     * The key reused for another request is [ApiError.IdempotencyMismatch].
     */
    fun idempotent(key: String, fingerprint: String): IdempotencyRecord? {
        if (key.isBlank()) throw ApiError.Invalid("Idempotency-Key", "Idempotency key is required.")
        val record = state.idempotency[key] ?: return null
        if (record.fingerprint != fingerprint) throw ApiError.IdempotencyMismatch()
        return record
    }

    /** As the server answers it: whether the booking can be cancelled now, and if not why. */
    fun out(booking: Booking): Booking = booking.copy(
        cancel = when (val decision = CancellationPolicy.evaluate(booking, clock.now())) {
            is CancelDecision.Allowed -> CancelState(allowed = true)
            is CancelDecision.Denied -> CancelState(allowed = false, reason = decision.reason)
        },
    )

    /**
     * Forgets the customer: addresses, Money and referral entries go; their bookings stay for the professionals'
     * records, without their name, number or address.
     */
    fun forget(customerId: String) {
        val gone = CustomerDetails("Deleted customer", "0000000000", "Deleted")
        save(
            state.copy(
                bookings = state.bookings.map { if (it.customerId == customerId) it.copy(customerId = "deleted", customer = gone) else it },
                addresses = state.addresses - customerId,
                ledger = state.ledger - customerId,
                referralCodes = state.referralCodes - customerId,
                referrals = state.referrals - customerId,
            ),
        )
    }

    private fun load(): ServerState = store.getString(STORE_KEY)
        ?.let { runCatching { json.decodeFromString(ServerState.serializer(), it) }.getOrNull() }
        ?: ServerState()

    private companion object {
        const val STORE_KEY = "fake_server_state_v2"
    }
}

/** Everything the built-in server keeps, saved as one JSON document. */
@Serializable
internal data class ServerState(
    val bookings: List<Booking> = emptyList(),
    val idempotency: Map<String, IdempotencyRecord> = emptyMap(),
    /** paymentId -> epoch millis when the bank answers. */
    val pendingPayments: Map<String, Long> = emptyMap(),
    /** customerId -> Money movements. */
    val ledger: Map<String, List<WalletEntry>> = emptyMap(),
    /** Top-up idempotency key -> fingerprint. */
    val topUps: Map<String, String> = emptyMap(),
    /** customerId -> their code to share. */
    val referralCodes: Map<String, String> = emptyMap(),
    /** The friend who joined (referee) -> how. */
    val referrals: Map<String, ReferralRecord> = emptyMap(),
    /** customerId -> saved addresses, newest first. */
    val addresses: Map<String, List<Address>> = emptyMap(),
    /** "city|pincode|mobile" of people waiting for us to open. */
    val waitlist: List<String> = emptyList(),
    /** bookingId -> epoch millis when its money went back (cancelled, or refunded after a report). */
    val refundedAt: Map<String, Long> = emptyMap(),
)

/** A friend's code used by a new customer; the friend is rewarded once, after that customer's first visit. */
@Serializable
internal data class ReferralRecord(val code: String, val referrerId: String, val claimedAtMillis: Long, val rewardedAt: Long? = null) {
    val rewarded: Boolean get() = rewardedAt != null
}

/** What a write with one idempotency key did: which request it was, and the booking (and payment) it made. */
@Serializable
internal data class IdempotencyRecord(val fingerprint: String, val bookingId: String, val paymentId: String? = null)

/** The list with [updated] in place of the booking with its id. */
internal fun List<Booking>.replace(updated: Booking) = map { if (it.id == updated.id) updated else it }

/** The fake prices in whole rupees, as the rules it copies do; the model carries paise. */
internal val Booking.priceRupees: Int get() = (pricePaise / 100).toInt()
internal val Booking.tipRupees: Int get() = (tipPaise / 100).toInt()
