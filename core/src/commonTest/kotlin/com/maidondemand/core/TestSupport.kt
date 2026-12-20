package com.maidondemand.core

import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.api.Session
import com.maidondemand.core.data.BookingRepository
import com.maidondemand.core.data.CatalogRepository
import com.maidondemand.core.data.RetryPolicy
import com.maidondemand.core.data.SessionRepository
import com.maidondemand.core.data.SimulatedConnectivity
import com.maidondemand.testing.FakeMaidApi
import com.maidondemand.testing.FakeServer
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.storage.InMemorySecretStore
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.Ist
import com.maidondemand.core.util.IdGenerator
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import com.maidondemand.core.time.inZone

/** IST wall-clock time to an instant. */
fun ist(date: String, hour: Int, minute: Int = 0): Instant =
    LocalDateTime(LocalDate.parse(date), LocalTime(hour, minute)).inZone(Ist.zone)

/** Monday 21 Dec 2026, 09:00 IST. */
val MONDAY_9AM: Instant = ist("2026-12-21", 9)

/** A clock that starts at [start] and moves with the test scheduler's virtual time (plus manual [advance]). */
class TestClock(
    private val start: Instant = MONDAY_9AM,
    private val scheduler: TestCoroutineScheduler? = null,
    override val zone: TimeZone = Ist.zone,
) : AppClock {
    private var manual: Duration = Duration.ZERO
    fun advance(by: Duration) { manual += by }
    override fun now(): Instant = start + manual + (scheduler?.currentTime ?: 0L).milliseconds
}

class SequentialIds : IdGenerator {
    private var key = 0
    private var booking = 0
    private var payment = 0
    override fun idempotencyKey() = "key-${++key}"
    override fun bookingId() = "MOD-${(++booking).toString().padStart(4, '0')}"
    override fun paymentId() = "pay-${++payment}"
}

/** The whole backend and client stack, wired like the app but with no latency and an empty calendar. */
class TestBackend(
    val clock: TestClock,
    val store: KeyValueStore = InMemoryKeyValueStore(),
    val simulation: SimulationController = SimulationController(initial = SimulationSettings(latency = Latency.NONE)),
    val ids: SequentialIds = SequentialIds(),
    retry: RetryPolicy = RetryPolicy(random = Random(1)),
    pendingPaymentDelay: Duration = 8.seconds,
) {
    val server = FakeServer(clock, simulation, ids, store, otherCustomersLoad = 0, pendingPaymentDelay = pendingPaymentDelay)
    val api = FakeMaidApi(server, SimulatedNetwork(simulation, Random(1)))
    val connectivity = SimulatedConnectivity(simulation)
    val session = SessionRepository(api, InMemorySecretStore(), retry)
    val catalog = CatalogRepository(api, retry)
    val bookings = BookingRepository(api, session, ids, retry)
    val wallets = com.maidondemand.core.data.WalletRepository(api, session, retry)

    suspend fun loggedIn(mobile: String = "9876543210") = session.login(mobile)
}

/** Tuesday 22 Dec 2026, 10:00 IST: a free slot for Asha. */
val TUESDAY_10AM: Instant = ist("2026-12-22", 10)

const val CUSTOMER = "cust-9876543210"

val ASHA_DETAILS = CustomerDetails("Priya Sharma", "9876543210", "Flat 4B, Rose Apartments, 12th Main, Indiranagar")

fun holdRequest(
    start: Instant,
    professionalId: String = "pro-asha",
    service: ServiceType = ServiceType.CLEANING,
    details: CustomerDetails = ASHA_DETAILS,
): (String) -> CreateBookingRequest = { customerId -> CreateBookingRequest(customerId, professionalId, service, start, details) }

/** Both sign-in steps with the demo code, for tests that only need a signed-in customer. */
suspend fun SessionRepository.login(mobile: String): Session = verify(requestCode(mobile), DEMO_SIGN_IN_CODE)

/** Both sign-in steps against the API directly. */
suspend fun MaidApi.login(mobile: String): Session = verifyCode(requestCode(mobile), DEMO_SIGN_IN_CODE)
