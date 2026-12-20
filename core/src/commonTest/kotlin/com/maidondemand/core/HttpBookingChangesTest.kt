package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.ExtensionStatus
import com.maidondemand.core.changes.HttpBookingChanges
import com.maidondemand.core.changes.JourneyKey
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.RecoveryChoice
import com.maidondemand.core.changes.TrackingStep
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.model.LocationReading
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

/** Changing a booking over HTTP against canned maid-booking answers (shapes from the server's BookingChangesApiTest). */
class HttpBookingChangesTest {

    private val sent = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()
    private var token: String? = "tok-priya"
    private var sessionEnded = 0

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = HttpBookingChanges(
        baseUrl = { "http://server.test:8080/" },
        token = { token },
        onSessionEnded = { sessionEnded++ },
        engine = MockEngine { request ->
            sent += request
            bodies += (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            handler(request)
        },
    )

    private fun httpTest(block: suspend () -> Unit) = runTest { withContext(Dispatchers.Default) { block() } }

    private fun MockRequestHandleScope.json(body: String) =
        respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))

    private fun MockRequestHandleScope.problem(status: Int, code: String?, detail: String = "refused", errors: String? = null) = respond(
        """{"title":"t","status":$status,"detail":"$detail"${code?.let { ""","code":"$it"""" } ?: ""}${errors?.let { ""","errors":$it""" } ?: ""}}""",
        HttpStatusCode.fromValue(status),
        headersOf("Content-Type", "application/problem+json"),
    )

    @Test
    fun theChangesAreReadWithTheTokenAndEverySentenceComesFromTheServer() = httpTest {
        val api = api { json(CHANGES) }

        val changes = api.changes("bk-1")

        assertEquals(HttpMethod.Get, sent[0].method)
        assertEquals("/api/v1/bookings/bk-1/changes", sent[0].url.encodedPath)
        assertEquals("Bearer tok-priya", sent[0].headers["Authorization"])
        val progress = changes.progressOf("occ-1")!!
        assertEquals(ProgressStep.ON_THE_WAY, progress.step)
        assertEquals("Your professional is on the way", progress.label)
        assertEquals(Instant.parse("2027-01-05T03:30:00Z"), progress.onTheWayAt)
        assertEquals(false, changes.reschedule!!.allowed)
        assertEquals("Visits can be moved until 2 hours before they start.", changes.reschedule!!.reason)
        val extension = changes.extension!!
        assertEquals(listOf(30, 60), extension.options.map { it.minutes })
        assertEquals(10_395, extension.options[0].amountPaise)
        assertEquals(ExtensionStatus.PENDING, extension.pending!!.status)
        val recovery = changes.recovery!!
        assertTrue(recovery.open)
        assertEquals(30_000, recovery.amountPaise)
        assertEquals(listOf(RecoveryChoice.NEW_TIME, RecoveryChoice.REFUND, RecoveryChoice.CREDITS), recovery.choices.map { it.choice })
    }

    @Test
    fun anEmptyAnswerIsNothingToShow() = httpTest {
        val changes = api { json("""{"progress":[],"reschedule":null,"extension":null,"recovery":null}""") }.changes("bk-1")

        assertTrue(changes.progress.isEmpty())
        assertNull(changes.reschedule)
        assertNull(changes.recovery)
    }

    @Test
    fun timesAndTheQuoteUseTheCartsShape() = httpTest {
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/times")) {
                json("""{"occurrenceId":"occ-1","days":[{"date":"2027-01-05","label":"Tomorrow","periods":[
                    {"id":"afternoon","label":"Afternoon","slots":[{"start":"2027-01-05T08:30:00Z","label":"2:00 PM","tag":null}]}]}],"note":"Same professional when they're free."}""")
            } else {
                json("""{"start":"2027-01-09T03:30:00Z","when":"Sat 9 Jan, 9:00 AM","price":320.00,"difference":20.00,
                    "differenceLabel":"₹20 more","payNeeded":true,"sameProfessional":true,"note":null}""")
            }
        }

        val times = api.rescheduleTimes("bk-1", "occ-1")
        val quote = api.rescheduleQuote("bk-1", "occ-1", "2027-01-09T03:30:00Z")

        assertEquals("/api/v1/bookings/bk-1/occurrences/occ-1/reschedule/times", sent[0].url.encodedPath)
        assertEquals("2:00 PM", times.days.single().periods.single().slots.single().label)
        assertEquals("Same professional when they're free.", times.note)
        assertEquals("2027-01-09T03:30:00Z", sent[1].url.parameters["start"])
        assertEquals(2_000, quote.differencePaise)
        assertEquals("₹20 more", quote.differenceLabel)
        assertTrue(quote.payNeeded)
    }

    @Test
    fun movingSendsTheKeyAndASimulatedInstrumentOnly() = httpTest {
        val api = api { json(BOOKING) }

        val moved = api.reschedule("bk-1", "occ-1", "2027-01-09T03:30:00Z", PaymentMethod.UPI, "move-1")
        api.reschedule("bk-1", "occ-1", "2027-01-05T08:30:00Z", null, "move-2")

        assertEquals(HttpMethod.Post, sent[0].method)
        assertEquals("/api/v1/bookings/bk-1/occurrences/occ-1/reschedule", sent[0].url.encodedPath)
        assertEquals("move-1", sent[0].headers["Idempotency-Key"])
        assertEquals("""{"start":"2027-01-09T03:30:00Z","method":"UPI","details":{"vpa":"maidondemand.demo@okbank"}}""", bodies[0])
        assertEquals("""{"start":"2027-01-05T08:30:00Z","method":null,"details":null}""", bodies[1])
        assertEquals("bk-1", moved.id)
    }

    @Test
    fun moreTimeIsPaidWithTheKeyAndTheChoiceIsSent() = httpTest {
        val api = api { json(CHANGES) }

        api.requestExtension("bk-1", "occ-1", 30, PaymentMethod.CARD, "more-1")
        api.chooseRecovery("bk-1", RecoveryChoice.NEW_TIME, "2027-01-06T04:30:00Z")

        assertEquals("/api/v1/bookings/bk-1/occurrences/occ-1/extensions", sent[0].url.encodedPath)
        assertEquals("more-1", sent[0].headers["Idempotency-Key"])
        assertEquals("""{"minutes":30,"method":"CARD","details":{"cardToken":"tok_visa_4242"}}""", bodies[0])
        assertEquals("/api/v1/bookings/bk-1/recovery", sent[1].url.encodedPath)
        assertEquals("""{"choice":"NEW_TIME","start":"2027-01-06T04:30:00Z"}""", bodies[1])
    }

    @Test
    fun theProfessionalSaysWhereTheyAreAndAnswers() = httpTest {
        token = "tok-asha"
        val api = api { json(CHANGES) }

        api.onTheWay("bk-1", "occ-1")
        api.arrived("bk-1", "occ-1")
        api.acceptExtension("bk-1", "ext-1")
        api.declineExtension("bk-1", "ext-1")

        assertEquals(
            listOf(
                "/api/v1/bookings/bk-1/occurrences/occ-1/on-the-way",
                "/api/v1/bookings/bk-1/occurrences/occ-1/arrived",
                "/api/v1/bookings/bk-1/extensions/ext-1/acceptance",
                "/api/v1/bookings/bk-1/extensions/ext-1/decline",
            ),
            sent.map { it.url.encodedPath },
        )
        assertTrue(sent.all { it.method == HttpMethod.Post && it.headers["Authorization"] == "Bearer tok-asha" })
        // Without a reading the steps send no body, as before.
        assertEquals(listOf("", ""), bodies.take(2))
    }

    @Test
    fun theStepsCarryWhereThePhoneIsWhenItKnows() = httpTest {
        token = "tok-asha"
        val api = api { json(CHANGES) }

        api.onTheWay("bk-1", "occ-1", LocationReading(12.9, 77.6, 30.0))
        api.arrived("bk-1", "occ-1", LocationReading(12.9719, 77.6412, null, mocked = true))

        assertEquals("""{"lat":12.9,"lng":77.6,"accuracyMeters":30.0,"mocked":false}""", bodies[0])
        assertEquals("""{"lat":12.9719,"lng":77.6412,"accuracyMeters":null,"mocked":true}""", bodies[1])
    }

    @Test
    fun anArrivalTheServerRefusesKeepsItsReasonAndWords() = httpTest {
        token = "tok-asha"
        val api = api { problem(409, "TOO_FAR_TO_ARRIVE", "You're about 4.5 km from the address. Tap I've arrived when you're there.") }

        val refused = assertFailsWith<ApiError.Invalid> { api.arrived("bk-1", "occ-1", LocationReading(13.1, 77.6)) }

        assertEquals("too_far_to_arrive", refused.field)
        assertEquals("You're about 4.5 km from the address. Tap I've arrived when you're there.", refused.message)
    }

    @Test
    fun refusalsKeepTheServersWordsAndOthersBookingsAreNotFound() = httpTest {
        var answer: suspend MockRequestHandleScope.() -> HttpResponseData = { problem(409, "RESCHEDULE_CLOSED", "Visits can be moved until 2 hours before they start") }
        val api = api { answer() }

        val closed = assertFailsWith<ApiError.Invalid> { api.rescheduleTimes("bk-1", "occ-1") }
        assertEquals("Visits can be moved until 2 hours before they start.", closed.message)

        answer = { problem(403, "NOT_YOURS", "This booking isn't yours") }
        assertFailsWith<ApiError.NotFound> { api.changes("bk-1") }

        answer = { problem(409, "PAYMENT_DECLINED", "Your bank declined the payment") }
        assertFailsWith<ApiError.PaymentDeclined> { api.requestExtension("bk-1", "occ-1", 30, PaymentMethod.UPI, "k") }

        answer = { problem(409, "SLOT_TAKEN", "That time was just taken") }
        assertFailsWith<ApiError.SlotUnavailable> { api.reschedule("bk-1", "occ-1", "x", null, "k") }

        answer = { problem(400, null, "Check the form", """{"method":"Choose how to pay the difference"}""") }
        val form = assertFailsWith<ApiError.Invalid> { api.reschedule("bk-1", "occ-1", "x", null, "k") }
        assertEquals("method", form.field)
        assertEquals("Choose how to pay the difference", form.message)

        answer = { problem(401, null) }
        assertFailsWith<ApiError.Unauthorized> { api.changes("bk-1") }
        assertEquals(1, sessionEnded)
    }

    @Test
    fun theCustomerFollowsTheVisitInTheServersWords() = httpTest {
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/tracking")) json(TRACKING) else json(LIVE_VISIT)
        }

        val tracking = api.tracking("bk-1")
        api.tracking("bk-1", "occ-2")
        val live = api.liveVisit()!!

        assertEquals("/api/v1/bookings/bk-1/tracking", sent[0].url.encodedPath)
        assertNull(sent[0].url.parameters["occurrenceId"])
        assertEquals("occ-2", sent[1].url.parameters["occurrenceId"])
        assertEquals("/api/v1/me/live-visit", sent[2].url.encodedPath)
        assertTrue(sent.all { it.method == HttpMethod.Get && it.headers["Authorization"] == "Bearer tok-priya" })

        assertEquals(TrackingStep.ON_THE_WAY, tracking.step)
        assertEquals("occ-1", tracking.visitId)
        assertEquals("Asha is on the way", tracking.title)
        assertEquals("About 15 min away", tracking.subtitle)
        assertEquals("Asha", tracking.professionalName)
        assertEquals(LatLng(12.9719, 77.6412), tracking.home)
        assertTrue(tracking.live)
        assertEquals(LatLng(12.9352, 77.6245), tracking.location!!.position)
        assertEquals(12.0, tracking.location!!.accuracyMeters)
        assertEquals(Instant.parse("2027-01-12T03:40:00Z"), tracking.location!!.recordedAt)
        assertEquals(4.5, tracking.distanceKm)
        assertEquals(15, tracking.etaMinutes)
        assertEquals(10, tracking.refreshSeconds)
        assertEquals(JourneyKey.entries, tracking.steps.map { it.key })
        assertEquals(listOf(true, true, false, false, false), tracking.steps.map { it.done })
        assertEquals(JourneyKey.ON_THE_WAY, tracking.steps.single { it.current }.key)
        assertEquals(Instant.parse("2027-01-12T03:30:00Z"), tracking.steps[1].at)

        assertEquals(TrackingStep.ON_THE_WAY, live.step)
        assertEquals("4821", live.startCode)
        assertEquals(1, live.more)
        assertEquals(Instant.parse("2027-01-12T04:30:00Z"), live.start)
    }

    @Test
    fun nothingLiveAndAStaleOrUnknownAnswerShowOnlyTheWords() = httpTest {
        var answer = """{"visit":null}"""
        val api = api { json(answer) }
        assertNull(api.liveVisit())

        answer = """{"bookingId":"bk-1","occurrenceId":"occ-1","step":"SOMETHING_NEW","title":"Hold on","subtitle":"",
            "steps":[{"key":"TELEPORTED","label":"?","done":true,"current":true}],"home":null,"professional":{"name":null},
            "location":null,"live":true,"distanceKm":null,"etaMinutes":null,"refreshSeconds":10}"""
        val tracking = api.tracking("bk-1")
        assertEquals(TrackingStep.WAITING, tracking.step)
        assertEquals("Hold on", tracking.title)
        assertTrue(tracking.steps.isEmpty())
        assertNull(tracking.professionalName)
        assertEquals(false, tracking.live)
    }

    @Test
    fun theProfessionalSendsWhereTheyAreOnlyWhileOnTheWay() = httpTest {
        token = "tok-asha"
        var answer: suspend MockRequestHandleScope.() -> HttpResponseData = { respond("", HttpStatusCode.NoContent) }
        val api = api { answer() }

        api.sendLocation("bk-1", "occ-1", 12.9352, 77.6245, 12.0)
        api.sendLocation("bk-1", "occ-1", 12.94, 77.63, mocked = true)

        assertEquals(HttpMethod.Post, sent[0].method)
        assertEquals("/api/v1/bookings/bk-1/occurrences/occ-1/location", sent[0].url.encodedPath)
        assertEquals("Bearer tok-asha", sent[0].headers["Authorization"])
        assertEquals("""{"lat":12.9352,"lng":77.6245,"accuracyMeters":12.0,"mocked":false}""", bodies[0])
        // The phone said the fix was simulated: the server decides what to do with it.
        assertEquals("""{"lat":12.94,"lng":77.63,"accuracyMeters":null,"mocked":true}""", bodies[1])

        answer = { problem(409, "NOT_ON_THE_WAY", "Your location is shared only between On my way and I've arrived") }
        val refused = assertFailsWith<ApiError.Invalid> { api.sendLocation("bk-1", "occ-1", 12.9, 77.6) }
        assertEquals("not_on_the_way", refused.field)
    }

    private companion object {
        val TRACKING = """
            {"bookingId":"bk-1","occurrenceId":"occ-1","step":"ON_THE_WAY","title":"Asha is on the way",
             "subtitle":"About 15 min away",
             "steps":[{"key":"ACCEPTED","label":"Accepted","done":true,"current":false,"at":null},
                      {"key":"ON_THE_WAY","label":"On the way","done":true,"current":true,"at":"2027-01-12T03:30:00Z"},
                      {"key":"ARRIVED","label":"Arrived","done":false,"current":false,"at":null},
                      {"key":"STARTED","label":"Started","done":false,"current":false,"at":null},
                      {"key":"DONE","label":"Done","done":false,"current":false,"at":null}],
             "home":{"lat":12.9719,"lng":77.6412},"professional":{"name":"Asha"},
             "location":{"lat":12.9352,"lng":77.6245,"accuracyMeters":12.0,"recordedAt":"2027-01-12T03:40:00Z"},
             "live":true,"distanceKm":4.5,"etaMinutes":15,"refreshSeconds":10}
        """.trimIndent()

        val LIVE_VISIT = """
            {"visit":{"bookingId":"bk-1","occurrenceId":"occ-1","step":"ON_THE_WAY","title":"Asha is on the way",
             "subtitle":"About 15 min away","professional":{"name":"Asha"},"startCode":"4821",
             "start":"2027-01-12T04:30:00Z","more":1,"refreshSeconds":10}}
        """.trimIndent()

        val CHANGES = """
            {"progress":[{"occurrenceId":"occ-1","step":"ON_THE_WAY","label":"Your professional is on the way",
               "onTheWayAt":"2027-01-05T03:30:00Z","arrivedAt":null}],
             "reschedule":{"occurrenceId":"occ-1","allowed":false,
               "reason":"Visits can be moved until 2 hours before they start.","deadline":"2027-01-05T02:30:00Z","moved":0},
             "extension":{"occurrenceId":"occ-1","allowed":false,"reason":null,
               "options":[{"minutes":30,"amount":103.95,"label":"30 min more"},{"minutes":60,"amount":207.90,"label":"1 hour more"}],
               "latest":{"id":"ext-1","minutes":30,"amount":103.95,"status":"PENDING","requestedAt":"2027-01-05T04:40:00Z",
                 "label":"30 min more asked for. Waiting for your professional."}},
             "recovery":{"id":"rc-1","cause":"COMPANY_CANCELLED","title":"We had to cancel your visit","message":"Your ₹300 is safe.",
               "amount":300.00,"chooseBy":"2027-01-07T03:30:00Z",
               "choices":[{"choice":"NEW_TIME","title":"Pick a new time","detail":"Same price"},
                          {"choice":"REFUND","title":"Refund ₹300","detail":"Back to where you paid from"},
                          {"choice":"CREDITS","title":"₹300 + ₹30 to Money","detail":"Use it on any booking, at once"}],
               "chosen":null,"chosenLabel":null,"newBookingId":null}}
        """.trimIndent()

        val BOOKING = """
            {"id":"bk-1","maidId":"pro-asha","maidName":"Asha Nair","locality":"Indiranagar","customerId":"cust-1",
             "type":"SCHEDULED","service":"CLEANING","status":"CONFIRMED","activeTotal":449.00,
             "createdAt":"2026-12-21T03:30:00Z","holdExpiresAt":"2026-12-21T03:40:00Z",
             "customer":{"name":"Priya Sharma","mobile":"9876543210","address":"Flat 4B, Rose Apartments"},
             "occurrences":[{"id":"occ-1","start":"2027-01-09T03:30:00Z","end":"2027-01-09T04:30:00Z","price":449.00,"status":"CONFIRMED"}],
             "latestPayment":null,"totalRefunded":0}
        """.trimIndent()
    }
}
