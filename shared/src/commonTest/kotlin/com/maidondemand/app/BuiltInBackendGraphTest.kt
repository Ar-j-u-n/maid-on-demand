package com.maidondemand.app

import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.data.RetryPolicy
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.release.AppKind
import com.maidondemand.core.release.AppPlatform
import com.maidondemand.core.release.AppUpdater
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.RecordingUpdater
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.core.simulation.BackendChoice
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.storage.InMemorySecretStore
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.storage.SecretStore
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.util.RandomIdGenerator
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * A fresh debug build on the built-in backend (the `maid.backend` default): the whole app works with no server, and
 * the developer menu's choice signs the customer out and is remembered. A release build always uses the server.
 */
class BuiltInBackendGraphTest {

    private fun TestScope.graph(
        store: KeyValueStore = InMemoryKeyValueStore(),
        secrets: SecretStore = InMemorySecretStore(),
        developerTools: Boolean = true,
        /** Null: as the app starts, with what this phone saved. */
        simulationSettings: SimulationSettings? = SimulationSettings(latency = Latency.NONE),
        updater: AppUpdater? = null,
    ) = AppGraph(
        store,
        secrets,
        clock = TestClock(MONDAY_9AM, testScheduler),
        ids = RandomIdGenerator(Random(7)),
        retry = RetryPolicy(random = Random(1)),
        simulationSettings = simulationSettings,
        defaultServerUrl = NO_SERVER,
        defaultBackend = BackendChoice.BUILT_IN,
        developerTools = developerTools,
        updater = updater,
    )

    @Test
    fun theBuiltInBackendSaysThisBuildIsCurrentAndTheDeveloperMenuCanPretendOtherwise() = runTest {
        val updater = RecordingUpdater(InstalledApp(AppKind.CUSTOMER, AppPlatform.ANDROID, "1.0", 1))
        val graph = graph(updater = updater)
        val updates = assertNotNull(graph.updates)
        updates.checkIfDue()
        assertEquals(UpdateKind.NONE, updates.state.value.prompt)

        graph.simulation.setUpdatePrompt(UpdateKind.SOFT)
        updates.checkNow()
        assertEquals(UpdateKind.SOFT, updates.state.value.prompt)
        updates.update()
        assertEquals("https://play.google.com/store/apps/details?id=com.maidondemand.app", updater.started.single().storeUrl)

        // A customer's build has no developer menu, so no pretend update; it asks the server, here not running, and
        // a failed check shows nothing.
        val release = graph(
            developerTools = false,
            updater = updater,
            simulationSettings = SimulationSettings(latency = Latency.NONE, updatePrompt = UpdateKind.HARD),
        ).updates!!
        release.checkIfDue()
        assertEquals(UpdateKind.NONE, release.state.value.prompt)
        assertNull(release.checkNow())
        assertEquals(UpdateKind.NONE, release.state.value.prompt)

        assertNull(graph().updates)
    }

    @Test
    fun aFreshDebugBuildSignsInBooksFromTheCartAndCancelsWithNoServer() = runTest {
        val graph = graph()
        assertEquals(BackendChoice.BUILT_IN, graph.backendChoice)

        graph.session.signInForTest(MOBILE)
        graph.storefront.refreshBootstrap()
        val home = graph.storeApi.home(graph.place.cityId, null)
        assertTrue(home.sections.isNotEmpty() && home.instant.title.isNotBlank())

        val catalogue = graph.storefront.refreshCatalogue("bengaluru")
        graph.cart.put(catalogue.services.first { it.id == "sweeping-mopping" })
        graph.cart.put(catalogue.services.first { it.id == "utensils" })
        val address = graph.places.save(
            Address(house = "Flat 4B", street = "12th Main", area = "Indiranagar", cityId = "bengaluru", pincode = "560038", lat = 12.9719, lng = 77.6412),
        )
        val items = graph.cart.items.value
        val slots = graph.storeApi.slots(CartRequest("bengaluru", items, CartMode.SCHEDULED))
        val start = slots.days.first().periods.first().slots.first().start
        val quote = graph.storeApi.quote(CartRequest("bengaluru", items, CartMode.SCHEDULED, start))

        val held = graph.storeApi.book(CartBookingRequest(address.id, "bengaluru", items, CartMode.SCHEDULED, start), graph.ids.idempotencyKey())
        assertEquals(quote.total.paise, held.pricePaise)
        val paid = graph.bookings.pay(held.id, PaymentMethod.UPI, graph.ids.idempotencyKey()).booking
        assertEquals(BookingStatus.CONFIRMED, paid.status)
        assertEquals(listOf(paid.id), graph.bookings.bookings().map { it.id })
        assertEquals(TrackingStep.ASSIGNED, graph.bookingChanges.tracking(paid.id).step)

        val cancelled = graph.bookings.cancel(paid.id)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertEquals(BookingStatus.CANCELLED, graph.bookings.bookings().single().status)

        // Help and the account's extras are answered too.
        assertTrue(graph.support.help().isNotEmpty())
        assertTrue(graph.relationshipApi.giftCards().terms.amounts.isNotEmpty())
        assertTrue(graph.storefront.image("/media/login_bg.jpg")!!.isNotBlank())
    }

    @Test
    fun switchingBackendSignsOutAndIsRemembered() = runTest {
        val store = InMemoryKeyValueStore()
        val graph = graph(store)
        graph.session.signInForTest(MOBILE)

        graph.chooseBackend(BackendChoice.SERVER)
        assertNull(graph.session.session.value)
        assertEquals(BackendChoice.SERVER, graph.backendChoice)
        assertEquals(BackendChoice.SERVER, graph(store, simulationSettings = null).backendChoice)

        // Turning the simulations off keeps the choice.
        graph.resetDemo()
        assertEquals(BackendChoice.SERVER, graph.backendChoice)
    }

    @Test
    fun aReleaseBuildAlwaysUsesTheServer() = runTest {
        val store = InMemoryKeyValueStore()
        graph(store) // a debug build on this phone left the built-in backend chosen
        assertEquals(BackendChoice.SERVER, graph(store, developerTools = false).backendChoice)
    }

    private companion object {
        /** Nothing listens here: a test that switches to the server never reaches a real one. */
        const val NO_SERVER = "http://127.0.0.1:9"
    }
}
