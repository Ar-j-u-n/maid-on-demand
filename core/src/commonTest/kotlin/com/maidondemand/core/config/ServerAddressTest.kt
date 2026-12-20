package com.maidondemand.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A debug build may talk to the developer's computer; a release build only to the HTTPS address it was given. */
class ServerAddressTest {
    private val computer = "http://localhost:8080"

    @Test
    fun aDebugBuildUsesWhatWasSetElseTheDevelopersComputer() {
        assertEquals(computer, ServerAddress.choose(null, debugBuild = true, debugDefault = computer))
        assertEquals(computer, ServerAddress.choose("  ", debugBuild = true, debugDefault = computer))
        assertEquals("http://192.168.1.5:8080", ServerAddress.choose("http://192.168.1.5:8080", true, computer))
    }

    @Test
    fun aReleaseBuildNeedsAnHttpsAddress() {
        assertEquals("https://api.example.com", ServerAddress.choose("https://api.example.com/", false, computer))
        for (missing in listOf(null, "", "http://api.example.com", "https://")) {
            val refused = assertFailsWith<IllegalStateException> { ServerAddress.choose(missing, false, computer) }
            assertTrue(refused.message!!.contains("SERVER_URL"))
        }
    }
}
