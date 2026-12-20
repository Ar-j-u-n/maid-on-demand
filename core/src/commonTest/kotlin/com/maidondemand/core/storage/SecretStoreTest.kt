package com.maidondemand.core.storage

import com.maidondemand.core.TestBackend
import com.maidondemand.core.TestClock
import com.maidondemand.core.data.SessionRepository
import com.maidondemand.core.login
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

/** Secrets out of the plain settings: the move on update, a fresh install, and what the session keeps where. */
class SecretStoreTest {
    private val settings = InMemoryKeyValueStore()
    private val secrets = InMemorySecretStore()

    @Test
    fun `an update moves a secret out of the settings`() {
        settings.putString("token", "tok-1")
        settings.putString("serverUrl", "http://localhost:8080")

        secrets.prepare(settings, movedKeys = listOf("token"))

        assertEquals("tok-1", secrets.getString("token"))
        assertNull(settings.getString("token"))
        assertEquals("http://localhost:8080", settings.getString("serverUrl")) // settings stay settings
    }

    @Test
    fun `a secret already in secure storage is newer and wins`() {
        // A crash after the copy, before the old value was deleted; then a sign-in that replaced it.
        secrets.prepare(settings, movedKeys = listOf("token"))
        secrets.putString("token", "tok-new")
        settings.putString("token", "tok-old")

        secrets.prepare(settings, movedKeys = listOf("token"))

        assertEquals("tok-new", secrets.getString("token"))
        assertNull(settings.getString("token"))
    }

    @Test
    fun `a fresh install starts without the secrets a deleted app left behind`() {
        secrets.putString("session", "the last user's")

        secrets.prepare(settings, movedKeys = listOf("session"))

        assertNull(secrets.getString("session"))
    }

    @Test
    fun `later starts keep the secrets`() {
        secrets.prepare(settings, movedKeys = listOf("session"))
        secrets.putString("session", "signed in")

        secrets.prepare(settings, movedKeys = listOf("session"))

        assertEquals("signed in", secrets.getString("session"))
    }

    @Test
    fun `the in-memory store keeps removes and clears`() {
        secrets.putString("a", "1")
        secrets.putString("b", "2")
        secrets.remove("a")
        assertNull(secrets.getString("a"))
        assertEquals("2", secrets.getString("b"))

        secrets.clear()

        assertNull(secrets.getString("b"))
    }

    @Test
    fun `the customer session is kept in secure storage and forgotten on sign-out`() = runTest {
        val backend = TestBackend(TestClock(scheduler = testScheduler))
        val session = SessionRepository(backend.api, secrets)

        val signedIn = session.login("9876543210")

        assertNotNull(secrets.getString(SessionRepository.SESSION_KEY))
        assertEquals(signedIn, SessionRepository(backend.api, secrets).session.value) // after a restart
        session.logout(tellServer = false)
        assertNull(secrets.getString(SessionRepository.SESSION_KEY))
    }
}
