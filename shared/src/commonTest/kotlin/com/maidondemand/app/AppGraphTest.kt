package com.maidondemand.app

import com.maidondemand.core.api.Session
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.storage.InMemorySecretStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a customer's build (no developer tools) must never do, and what a debug build keeps. */
class AppGraphTest {
    private val default = "https://api.example.in"

    @Test
    fun anUpdateKeepsASignedInCustomerSignedInWithTheSessionInSecureStorage() {
        // As the version before secure storage left it: the session, token and all, in the settings.
        val saved = """{"customerId":"cust-1","mobile":"9876543210","token":"tok-1"}"""
        val store = InMemoryKeyValueStore(mapOf("app.session" to saved))
        val secrets = InMemorySecretStore()

        val graph = AppGraph(store, secrets, defaultServerUrl = default)

        assertEquals(Session("cust-1", "9876543210", "tok-1"), graph.session.session.value)
        assertEquals(saved, secrets.getString("session"))
        assertNull(store.getString("app.session"))
        assertEquals("tok-1", AppGraph(store, secrets, defaultServerUrl = default).session.session.value?.token)
    }

    @Test
    fun aReinstallDoesNotFindThePreviousCustomersSession() {
        // The iOS Keychain outlives the app; the settings don't.
        val secrets = InMemorySecretStore(mapOf("session" to """{"customerId":"cust-1","mobile":"9876543210","token":"tok-1"}"""))

        assertNull(AppGraph(InMemoryKeyValueStore(), secrets, defaultServerUrl = default).session.session.value)
    }

    @Test
    fun aCustomersBuildAddsNoMadeUpDelayAndIgnoresAnyOtherServer() {
        val store = InMemoryKeyValueStore()
        // As if a developer build had saved a slow network and another server on this phone.
        AppGraph(store, InMemorySecretStore(), defaultServerUrl = default, developerTools = true).simulation.apply {
            setLatency(Latency.SLOW)
            setServerUrl("http://192.168.1.5:8080")
        }

        val customers = AppGraph(store, InMemorySecretStore(), defaultServerUrl = default)
        assertEquals(Latency.NONE, customers.simulation.settings.value.latency)
        assertEquals(default, customers.serverUrl)
    }

    @Test
    fun aDeveloperBuildKeepsItsSavedSettings() {
        val store = InMemoryKeyValueStore()
        AppGraph(store, InMemorySecretStore(), defaultServerUrl = default, developerTools = true).simulation.setServerUrl("http://192.168.1.5:8080/")

        val again = AppGraph(store, InMemorySecretStore(), defaultServerUrl = default, developerTools = true)
        assertEquals("http://192.168.1.5:8080", again.serverUrl)
    }
}
