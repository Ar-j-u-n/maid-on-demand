package com.maidondemand.partner

import com.maidondemand.core.release.AppKind
import com.maidondemand.core.release.AppPlatform
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.RecordingUpdater
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.storage.InMemorySecretStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class PartnerGraphTest {
    private val default = "https://api.example.in"
    private val secrets = InMemorySecretStore()

    @Test
    fun anUpdateKeepsASignedInProfessionalSignedInWithTheTokenInSecureStorage() {
        // As the version before secure storage left it: everything in the settings.
        val store = InMemoryKeyValueStore(mapOf("partner.token" to "tok-asha", "partner.maidId" to "pro-asha", "partner.mobile" to "9000000001"))

        val session = PartnerGraph(store, secrets).session

        assertEquals("tok-asha", session.token)
        assertEquals("pro-asha", session.maidId.value)
        assertEquals("tok-asha", secrets.getString("token"))
        assertNull(store.getString("partner.token"))
        assertEquals("9000000001", store.getString("partner.mobile")) // not a secret: stays a setting
        assertEquals("tok-asha", PartnerGraph(store, secrets).session.token) // and after the next start
    }

    @Test
    fun aReinstallDoesNotFindThePreviousProfessionalsToken() {
        // The iOS Keychain outlives the app; the settings don't.
        secrets.putString("token", "tok-left-behind")

        val session = PartnerGraph(InMemoryKeyValueStore(), secrets).session

        assertNull(session.token)
        assertFalse(session.signedIn.value)
    }

    @Test
    fun aReleaseBuildAlwaysTalksToItsOwnServer() {
        val store = InMemoryKeyValueStore()
        PartnerGraph(store, secrets, defaultServerUrl = default, developerTools = true).setServerUrl("http://192.168.1.5:8080")

        assertEquals("http://192.168.1.5:8080", PartnerGraph(store, secrets, defaultServerUrl = default, developerTools = true).serverUrl)
        assertEquals(default, PartnerGraph(store, secrets, defaultServerUrl = default).serverUrl)
    }

    @Test
    fun aPretendUpdateIsADebugBuildsAloneAndIsRemembered() = runTest {
        val store = InMemoryKeyValueStore()
        val updater = RecordingUpdater(InstalledApp(AppKind.PARTNER, AppPlatform.ANDROID, "1.0", 1))
        val debug = PartnerGraph(store, secrets, defaultServerUrl = NO_SERVER, developerTools = true, updater = updater)
        debug.setPretendUpdate(UpdateKind.HARD)
        // No server here: the pretend update still shows, and can be left.
        val updates = assertNotNull(debug.updates)
        updates.checkNow()
        assertEquals(UpdateKind.HARD, updates.state.value.prompt)
        assertTrue(updates.state.value.pretend)

        assertEquals(UpdateKind.HARD, PartnerGraph(store, secrets, developerTools = true).pretendUpdate.value)
        assertNull(PartnerGraph(store, secrets).pretendUpdate.value)
        PartnerGraph(store, secrets).setPretendUpdate(UpdateKind.SOFT)
        assertEquals(UpdateKind.HARD, PartnerGraph(store, secrets, developerTools = true).pretendUpdate.value)
        debug.setPretendUpdate(UpdateKind.NONE)
        assertNull(PartnerGraph(store, secrets, developerTools = true).pretendUpdate.value)
        assertNull(PartnerGraph(store, secrets).updates)
    }

    private companion object {
        const val NO_SERVER = "http://127.0.0.1:9"
    }
}
