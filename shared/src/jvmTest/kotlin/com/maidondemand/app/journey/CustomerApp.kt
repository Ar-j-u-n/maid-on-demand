package com.maidondemand.app.journey

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import com.maidondemand.app.App
import com.maidondemand.app.AppGraph
import com.maidondemand.app.MONDAY_9AM
import com.maidondemand.app.TestClock
import com.maidondemand.builtin.BuiltInBackend
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.Session
import com.maidondemand.core.data.RetryPolicy
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.storage.InMemorySecretStore
import com.maidondemand.core.store.Copy
import com.maidondemand.core.util.RandomIdGenerator
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.test.TestCoroutineScheduler

/** A made-up customer: any number signs in on the built-in backend, always with the demo code. */
const val CUSTOMER_MOBILE = "9999900001"

/** A made-up address in a neighbourhood the built-in backend serves (Bengaluru, Indiranagar). */
val TEST_ADDRESS = Address(
    house = "Test House 1", street = "Example Road", area = "Indiranagar", cityId = "bengaluru", pincode = "560038",
    lat = 12.9719, lng = 77.6412,
)

/**
 * The customer app as a fresh install, on the built-in backend (the server's rules and words, in process), with its
 * clock at Monday 09:00 IST moving with the test's frames. [backend] is the same one the app talks to, for setting
 * up and checking what the server side holds.
 */
class CustomerApp(scheduler: TestCoroutineScheduler) {
    val clock = TestClock(MONDAY_9AM, scheduler)
    lateinit var backend: BuiltInBackend
        private set

    val graph: AppGraph = run {
        val store = InMemoryKeyValueStore()
        val ids = RandomIdGenerator(Random(7))
        lateinit var graph: AppGraph
        graph = AppGraph(
            store = store,
            secrets = InMemorySecretStore(),
            clock = clock,
            ids = ids,
            retry = RetryPolicy(random = Random(1)),
            simulationSettings = SimulationSettings(latency = Latency.NONE),
            backend = { simulation, network ->
                // As AppGraph builds it for a debug build, without imaginary other customers taking slots at random.
                backend = BuiltInBackend(clock, simulation, network, ids, store, session = { graph.session.session.value }, otherCustomersLoad = 0)
                AppGraph.Backend(backend.api, backend.store, backend.changes, backend.relationships, backend.support, backend.releases)
            },
        )
        graph
    }

    /** The server's words, as the app shows them; null until the app has fetched them. */
    val words: Copy get() = Copy(checkNotNull(graph.storefront.bootstrap.value) { "The app hasn't loaded its words yet" }.copy)

    /**
     * Saves [address] on [mobile]'s account through the backend, as if added on another phone, and returns who that
     * customer is. The app then starts at it after sign-in: address entry needs the map, which a test can't drive.
     * The clock then moves past the resend limit, so the app can ask for its own code for the same number.
     */
    suspend fun seedAddress(mobile: String = CUSTOMER_MOBILE, address: Address = TEST_ADDRESS): Session {
        val api = backend.api
        val customer = api.verifyCode(api.requestCode(mobile), DEMO_SIGN_IN_CODE)
        api.saveAddress(customer.customerId, address)
        clock.advance(1.minutes)
        return customer
    }

    /** The customer's bookings as the backend holds them. */
    suspend fun bookingsOf(customer: Session): List<Booking> = backend.api.bookings(customer.customerId)
}

/** Launches the customer app and waits for its words: everything on screen after that is the server's. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.launch(app: CustomerApp) {
    show { App(app.graph) }
    awaitThat("the app has its words") { app.graph.storefront.bootstrap.value != null }
}
