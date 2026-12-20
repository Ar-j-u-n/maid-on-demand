package com.maidondemand.core

import com.maidondemand.core.admin.HttpAdminApi
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.changes.HttpBookingChanges
import com.maidondemand.core.device.Attestation
import com.maidondemand.core.device.ClientHeaders
import com.maidondemand.core.device.DeviceAttestation
import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.InstallId
import com.maidondemand.core.device.SensitiveAction
import com.maidondemand.core.device.identifyDevice
import com.maidondemand.core.device.sensitive
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.live.ServerLiveChanges
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.partner.HttpPartnerApi
import com.maidondemand.core.push.PushPlatform
import com.maidondemand.core.push.PushTokenSource
import com.maidondemand.core.push.ServerPushRegistration
import com.maidondemand.core.release.AppKind
import com.maidondemand.core.release.AppPlatform
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.support.HttpSupportApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.Headers
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Every request to the maid-booking server says which app and phone sent it ([DeviceContext]), cleaned so a strange
 * value can't break a request, and sensitive calls carry the phone's attestation token when there is one. Real time,
 * as the mock engine answers on its own thread.
 */
class DeviceHeadersTest {

    private val phone = DeviceContext.of(
        installed = InstalledApp(AppKind.PARTNER, AppPlatform.ANDROID, "1.2", 7),
        osVersion = "15",
        manufacturer = "samsung",
        model = "SM-S911B",
        locale = "en-IN",
        timeZone = "Asia/Kolkata",
        installId = INSTALL,
    )

    /** Hands out "token-for-<action>", like a set-up Play Integrity would hand out a fresh token. */
    private val attesting = DeviceAttestation { action -> Attestation.Token("token-for-${action.wire}") }

    private val sent = Channel<HttpRequestData>(Channel.UNLIMITED)
    private val engine = MockEngine { request ->
        sent.send(request)
        respond("{}", HttpStatusCode.OK)
    }

    private fun httpTest(block: suspend () -> Unit) = runTest { withContext(Dispatchers.Default) { block() } }

    private suspend fun next(): Headers = withTimeout(5_000) { sent.receive() }.headers

    private fun assertDescribesThePhone(headers: Headers) {
        assertEquals("partner", headers[ClientHeaders.APP])
        assertEquals("1.2", headers[ClientHeaders.VERSION])
        assertEquals("7", headers[ClientHeaders.BUILD])
        assertEquals("android", headers[ClientHeaders.PLATFORM])
        assertEquals("15", headers[ClientHeaders.OS])
        assertEquals("samsung SM-S911B", headers[ClientHeaders.DEVICE])
        assertEquals("en-IN", headers[ClientHeaders.LOCALE])
        assertEquals("Asia/Kolkata", headers[ClientHeaders.TIME_ZONE])
        assertEquals(INSTALL, headers[ClientHeaders.INSTALL_ID])
    }

    @Test
    fun everyRequestDescribesThePhoneAndOnlySensitiveOnesCarryTheProof() = httpTest {
        val client = HttpClient(engine) { identifyDevice(phone, attesting) }

        client.get("http://server.test/api/v1/partners/me")
        val plain = next()
        assertDescribesThePhone(plain)
        assertNull(plain[ClientHeaders.ATTESTATION])

        client.post("http://server.test/api/v1/bookings/b/occurrences/v/start") { sensitive(SensitiveAction.PARTNER_START) }
        val start = next()
        assertDescribesThePhone(start)
        assertEquals("token-for-partner-start", start[ClientHeaders.ATTESTATION])
    }

    @Test
    fun withoutAProofASensitiveRequestIsStillSentWithoutOne() = httpTest {
        val client = HttpClient(engine) {
            identifyDevice(phone, DeviceAttestation { Attestation.Unavailable("not set up") })
        }

        client.post("http://server.test/api/v1/wallet/top-ups") { sensitive(SensitiveAction.WALLET_TOP_UP) }

        assertNull(next()[ClientHeaders.ATTESTATION])
    }

    @Test
    fun strangeValuesAreCleanedAndCutAndEmptyOnesLeftOut() {
        val headers = DeviceContext(
            app = "customer",
            platform = "ios",
            version = "1.0\r\nX-Injected: yes",
            osVersion = "18.2\u0000",
            manufacturer = "Apple™",
            model = "iPhone 15 Pro Max ".repeat(10),
            locale = "",
            timeZone = "Asia/Kolkata\u202e",
            installId = INSTALL,
        ).headers()

        assertEquals("1.0X-Injected: yes", headers[ClientHeaders.VERSION])
        assertEquals("18.2", headers[ClientHeaders.OS])
        assertTrue(headers.getValue(ClientHeaders.DEVICE).startsWith("Apple iPhone 15 Pro Max"))
        assertTrue(headers.getValue(ClientHeaders.DEVICE).length <= DeviceContext.MAX_LENGTH)
        assertEquals("Asia/Kolkata", headers[ClientHeaders.TIME_ZONE])
        assertNull(headers[ClientHeaders.LOCALE])
        assertNull(headers[ClientHeaders.BUILD])
        assertTrue(headers.values.all { value -> value.all { it.code in 0x20..0x7e } })
    }

    @Test
    fun theInstallIdIsMadeOnceAndKeptButNeverTakenFromGarbage() {
        val store = InMemoryKeyValueStore()
        val first = InstallId.of(store)
        assertEquals(first, InstallId.of(store))
        assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").matches(first))

        val tampered = InMemoryKeyValueStore(mapOf("device.installId" to "353456789012345"))
        assertNotEquals("353456789012345", InstallId.of(tampered))
    }

    @Test
    fun everyClientOfTheServerDescribesThePhone() = httpTest {
        val base = { "http://server.test:8080" }
        val token = { "tok" }
        val simulation = SimulationController(initial = SimulationSettings(latency = Latency.NONE))
        val maid = HttpMaidApi(base, simulation, engine = engine, token = token, device = phone, attestation = attesting)
        val partner = HttpPartnerApi(base, engine = engine, token = token, device = phone, attestation = attesting)
        val changes = HttpBookingChanges(base, token, engine = engine, device = phone, attestation = attesting)
        val support = HttpSupportApi(base, engine = engine, token = token, device = phone)
        val admin = HttpAdminApi(base, engine = engine, token = token, device = phone)

        runCatching { maid.topUp("acc", 500, PaymentMethod.UPI, "top-1") }
        assertEquals("token-for-wallet-top-up", next().also(::assertDescribesThePhone)[ClientHeaders.ATTESTATION])
        runCatching { maid.useReferralCode("acc", "FRIEND1") }
        assertEquals("token-for-referral", next()[ClientHeaders.ATTESTATION])
        runCatching { maid.buyGiftCard(500, PaymentMethod.UPI, "gift-1") }
        assertEquals("token-for-gift-card-buy", next()[ClientHeaders.ATTESTATION])
        runCatching { partner.verifyCode(CodeChallenge("challenge-1", "9000000001", Instant.parse("2026-12-21T04:30:00Z")), "123456") }
        assertEquals("token-for-partner-sign-in", next().also(::assertDescribesThePhone)[ClientHeaders.ATTESTATION])
        runCatching { partner.start("b", "v", "1234") }
        assertEquals("token-for-partner-start", next().also(::assertDescribesThePhone)[ClientHeaders.ATTESTATION])
        runCatching { changes.arrived("b", "v") }
        assertEquals("token-for-partner-arrived", next().also(::assertDescribesThePhone)[ClientHeaders.ATTESTATION])
        runCatching { support.mine() }
        assertDescribesThePhone(next())
        runCatching { admin.dashboard() }
        assertDescribesThePhone(next())

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            scope.launch { ServerLiveChanges(base, token, MutableStateFlow(true), engine, device = phone).changes().first() }
            assertDescribesThePhone(next())
            ServerPushRegistration(base, flowOf("tok"), PushTokensOf("fcm-1"), engine, device = phone).start(scope)
            assertDescribesThePhone(next())
        } finally {
            scope.cancel()
        }
    }

    private class PushTokensOf(private val token: String) : PushTokenSource {
        override val platform = PushPlatform.ANDROID
        override fun tokens() = flowOf(token)
    }

    private companion object {
        const val INSTALL = "1f0e5d4c-3b2a-4918-8776-655443322110"
    }
}
