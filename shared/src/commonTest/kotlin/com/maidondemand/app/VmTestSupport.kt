package com.maidondemand.app

import com.maidondemand.core.data.SessionRepository
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import androidx.lifecycle.SavedStateHandle
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.data.RetryPolicy
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.testing.FakeMaidApi
import com.maidondemand.testing.FakeServer
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.storage.InMemorySecretStore
import com.maidondemand.core.storage.scoped
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.Ist
import com.maidondemand.core.util.RandomIdGenerator
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import com.maidondemand.core.time.inZone

fun ist(date: String, hour: Int, minute: Int = 0): Instant =
    LocalDateTime(LocalDate.parse(date), LocalTime(hour, minute)).inZone(Ist.zone)

/** Monday 21 Dec 2026, 09:00 IST. */
val MONDAY_9AM: Instant = ist("2026-12-21", 9)
val TUESDAY_10AM: Instant = ist("2026-12-22", 10)
const val MOBILE = "9876543210"
val DETAILS = CustomerDetails("Priya Sharma", MOBILE, "Flat 4B, Rose Apartments, 12th Main, Indiranagar")

class TestClock(
    private val start: Instant,
    private val scheduler: TestCoroutineScheduler,
    override val zone: TimeZone = Ist.zone,
) : AppClock {
    private var manual = Duration.ZERO
    fun advance(by: Duration) { manual += by }
    override fun now(): Instant = start + manual + scheduler.currentTime.milliseconds
}

/** ViewModels launch on Dispatchers.Main; point it at the test scheduler so runTest drives them. */
abstract class ViewModelTest {
    @BeforeTest fun setMain() = Dispatchers.setMain(StandardTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()
}

class TestApp(val clock: TestClock, val graph: AppGraph, val store: FakeStoreApi)

/**
 * The app against the built-in fake backend (a stand-in for the maid-booking server in tests): bookings and
 * money on [FakeServer], the shop on [FakeStoreApi].
 */
fun TestScope.testApp(start: Instant = MONDAY_9AM): TestApp {
    val clock = TestClock(start, testScheduler)
    val ids = RandomIdGenerator(Random(7))
    val kv = InMemoryKeyValueStore()
    var shop: FakeStoreApi? = null
    lateinit var graph: AppGraph
    graph = AppGraph(
        store = kv,
        secrets = InMemorySecretStore(),
        clock = clock,
        ids = ids,
        retry = RetryPolicy(random = Random(1)),
        simulationSettings = SimulationSettings(latency = Latency.NONE),
        backend = { simulation, network ->
            val api = FakeMaidApi(FakeServer(clock, simulation, ids, kv.scoped("server."), otherCustomersLoad = 0), network)
            val fake = FakeStoreApi(api) { graph.session.session.value?.customerId }
            shop = fake
            AppGraph.Backend(api, fake)
        },
    )
    return TestApp(clock, graph, shop!!)
}

suspend fun AppGraph.book(start: Instant = TUESDAY_10AM, professionalId: String = "pro-asha"): Booking {
    val hold = bookings.createBooking(
        { CreateBookingRequest(it, professionalId, ServiceType.CLEANING, start, DETAILS) },
        ids.idempotencyKey(),
    )
    return bookings.pay(hold.id, PaymentMethod.UPI, ids.idempotencyKey()).booking
}

/** What Android does across process death: the saved values come back in a fresh handle. */
fun SavedStateHandle.afterProcessDeath(): SavedStateHandle = SavedStateHandle(keys().associateWith { get<Any?>(it) })

/** Both sign-in steps with the demo code, for tests that only need a signed-in customer. */
suspend fun SessionRepository.signInForTest(mobile: String) = verify(requestCode(mobile), DEMO_SIGN_IN_CODE)
