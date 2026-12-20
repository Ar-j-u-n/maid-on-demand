package com.maidondemand.partner.journey

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import com.maidondemand.builtin.BuiltInBackend
import com.maidondemand.builtin.SeedData
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.Session
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.storage.InMemorySecretStore
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.Ist
import com.maidondemand.core.time.inZone
import com.maidondemand.core.util.RandomIdGenerator
import com.maidondemand.partner.PartnerApp
import com.maidondemand.partner.PartnerGraph
import com.maidondemand.partner.camera.CameraShot
import com.maidondemand.partner.camera.VisitCamera
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone

/** A made-up number for the professional; the desk signs any number in as [PartnerAppHarness.professional]. */
const val PARTNER_MOBILE = "9999900002"

/** A made-up customer who books the professional on the built-in backend. */
const val CUSTOMER_MOBILE = "9999900001"
val TEST_CUSTOMER = CustomerDetails("Test Customer", CUSTOMER_MOBILE, "Test House 1, Example Road, Indiranagar")

/** Monday 21 Dec 2026, 09:00 IST, moving with the test's frames. */
class SchedulerClock(private val scheduler: TestCoroutineScheduler) : AppClock {
    override val zone: TimeZone = Ist.zone
    override fun now(): Instant = START + scheduler.currentTime.milliseconds

    companion object {
        val START: Instant = LocalDateTime(2026, 12, 21, 9, 0).inZone(Ist.zone)
    }
}

/**
 * The partner app signed out on a fresh install, its jobs from the built-in backend: a customer books and pays there
 * ([book]) and the professional ([professional], from the backend's seed data) sees the request. See
 * [BuiltInPartnerDesk] for what stands in for the server's partner side.
 */
class PartnerAppHarness(scheduler: TestCoroutineScheduler) {
    val clock = SchedulerClock(scheduler)
    private val ids = RandomIdGenerator(Random(7))
    private val simulation = SimulationController(initial = SimulationSettings(latency = Latency.NONE))
    private var customer: Session? = null
    private val backend = BuiltInBackend(
        clock, simulation, SimulatedNetwork(simulation), ids, InMemoryKeyValueStore(), session = { customer }, otherCustomersLoad = 0,
    )

    /** The professional the desk signs in: one who cleans in Indiranagar from 7 AM. */
    val professional = SeedData.professionals.first { it.id == "pro-asha" }
    val desk = BuiltInPartnerDesk(backend.api, professional, clock)
    val graph = PartnerGraph(InMemoryKeyValueStore(), InMemorySecretStore(), clock, api = desk, visitChanges = desk)
    val camera = TestCamera()

    /**
     * The customer side, as the customer app does it: sign in, hold [professional] for a cleaning visit two hours from
     * now, and pay with the published test card (simulated). The paid booking reaches the professional's Jobs.
     */
    suspend fun book(): Booking {
        val api = backend.api
        val signedIn = api.verifyCode(api.requestCode(CUSTOMER_MOBILE), DEMO_SIGN_IN_CODE).also { customer = it }
        val hold = api.createBooking(
            CreateBookingRequest(signedIn.customerId, professional.id, ServiceType.CLEANING, clock.now() + 2.hours, TEST_CUSTOMER),
            ids.idempotencyKey(),
        )
        val card = PaymentInstrument(PaymentMethod.CARD, HttpMaidApi.DEMO_CARD_TOKEN)
        val paid = api.pay(PayRequest(signedIn.customerId, hold.id, PaymentMethod.CARD, card), ids.idempotencyKey()).booking
        desk.offer(paid)
        return paid
    }
}

@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.launch(app: PartnerAppHarness) = show { PartnerApp(app.graph, camera = app.camera) }

/** A camera that takes a tiny JPEG at once. */
class TestCamera : VisitCamera {
    override suspend fun take(fromLibrary: Boolean): CameraShot =
        CameraShot.Taken(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
}
