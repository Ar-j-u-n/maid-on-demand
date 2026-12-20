package com.maidondemand.core

import com.maidondemand.core.admin.HttpAdminApi
import com.maidondemand.core.admin.SupportDecision
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.HttpSupportApi
import com.maidondemand.core.support.RefundReason
import com.maidondemand.core.support.ReportDraft
import com.maidondemand.core.support.SupportKind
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

/** Help and reports against canned maid-booking answers (shapes from the server's SupportApiTest). */
class HttpSupportApiTest {

    private val sent = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()

    private fun engine(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = MockEngine { request ->
        sent += request
        bodies += (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
        handler(request)
    }

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        HttpSupportApi(baseUrl = { "http://server.test:8080" }, engine = engine(handler), token = { "tok-1" })

    private fun admin(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        HttpAdminApi(baseUrl = { "http://server.test:8080" }, engine = engine(handler), token = { "tok-admin" })

    private fun httpTest(block: suspend () -> Unit) = runTest { withContext(Dispatchers.Default) { block() } }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf("Content-Type", "application/json"))

    private val refunded = """
        {"id":"c-1","bookingId":"b-1","occurrenceId":"o-1","title":"Sweeping & Mopping","visitStart":"2027-01-05T04:30:00Z",
         "kind":"NO_SHOW","status":"RESOLVED","description":"","claimAmount":null,"refundTo":"BALANCE",
         "openedAt":"2027-01-05T07:01:00Z",
         "resolution":{"outcome":"REFUND","amount":52.5,"refundTo":"BALANCE","note":null,
                       "resolvedAt":"2027-01-05T07:01:00Z","automatic":true}}"""

    @Test
    fun helpIsReadByTopic() = httpTest {
        val api = api {
            json("""{"topics":[{"id":"problems","title":"Problems with a visit","questions":[
                {"question":"Something was damaged","answer":"Damage cover pays up to ₹6,000 a booking."}]}]}""")
        }

        val topics = api.help()

        assertEquals("/api/v1/help", sent.single().url.encodedPath)
        assertEquals("problems", topics.single().id)
        assertEquals("Something was damaged", topics.single().questions.single().question)
    }

    @Test
    fun theCustomersReportsRefundsAndReportableVisitsAreReadInPaise() = httpTest {
        val api = api {
            json("""{"cases":[$refunded,{"id":"c-2","bookingId":"b-2","occurrenceId":"o-2","kind":"TELEPORTED",
                     "status":"OPEN","openedAt":"2027-01-05T07:02:00Z"}],
                   "refunds":[{"bookingId":"b-1","title":"Sweeping & Mopping","amount":52.5,"to":"ORIGINAL","method":"UPI",
                               "at":"2027-01-05T07:01:00Z","expectedBy":"2027-01-12T07:01:00Z","arrived":false,
                               "reason":"SUPPORT","kind":"NO_SHOW"}],
                   "recent":[{"bookingId":"b-3","occurrenceId":"o-3","title":"Cooking","start":"2027-01-05T06:30:00Z",
                              "options":["DIFFERENT_WORK","NOT_FINISHED","DAMAGE"]},
                             {"bookingId":"b-4","occurrenceId":"o-4","title":"Ironing","start":"2027-01-05T06:30:00Z",
                              "options":["SOMETHING_NEW"]}],
                   "policy":{"reportHours":24,"damageCover":6000,"refundDays":7},"instantRefunds":false}""")
        }

        val mine = api.mine()

        assertEquals("/api/v1/support", sent.single().url.encodedPath)
        assertEquals("Bearer tok-1", sent.single().headers["Authorization"])
        // A report of a kind this app doesn't know is left out, not shown wrongly.
        val case = mine.cases.single()
        assertEquals(SupportKind.NO_SHOW, case.kind)
        assertEquals(CaseStatus.RESOLVED, case.status)
        assertEquals(5250L, case.resolution?.amountPaise)
        assertEquals(true, case.resolution?.automatic)
        assertEquals(RefundTo.BALANCE, case.resolution?.refundTo)
        val refund = mine.refunds.single()
        assertEquals(PaymentMethod.UPI, refund.method)
        assertEquals(RefundReason.SUPPORT, refund.reason)
        assertEquals(Instant.parse("2027-01-12T07:01:00Z"), refund.expectedBy)
        assertEquals(listOf("o-3"), mine.recent.map { it.occurrenceId })
        assertEquals(600_000L, mine.policy.damageCoverPaise)
        assertEquals(false, mine.instantRefunds)
    }

    @Test
    fun aReportSendsItsKeyAndOnlyWhatItsKindNeeds() = httpTest {
        val api = api { json(refunded, HttpStatusCode.Created) }

        val case = api.report("b-1", ReportDraft(SupportKind.NO_SHOW, claimRupees = 500, refundTo = RefundTo.BALANCE), "key-1")

        val request = sent.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/api/v1/bookings/b-1/support", request.url.encodedPath)
        assertEquals("key-1", request.headers["Idempotency-Key"])
        assertTrue("\"kind\":\"NO_SHOW\"" in bodies.single())
        assertTrue("\"refundTo\":\"BALANCE\"" in bodies.single())
        assertTrue("claimAmount" !in bodies.single(), "a claim is sent only with a damage report")
        assertEquals("c-1", case.id)
    }

    @Test
    fun refusalsKeepTheServersWordsAndFormErrorsNameTheirField() = httpTest {
        val tooLate = api {
            json("""{"title":"Conflict","detail":"Problems can be reported until 24 hours after the visit",
                    "code":"TOO_LATE_TO_REPORT"}""", HttpStatusCode.Conflict)
        }
        val error = assertFailsWith<ApiError.Invalid> { tooLate.report("b-1", ReportDraft(SupportKind.QUALITY), "k") }
        assertEquals("Problems can be reported until 24 hours after the visit.", error.message)

        val form = api {
            json("""{"detail":"Invalid","errors":{"description":"Tell us what happened, in a sentence or two"}}""",
                HttpStatusCode.BadRequest)
        }
        val invalid = assertFailsWith<ApiError.Invalid> { form.report("b-1", ReportDraft(SupportKind.QUALITY), "k") }
        assertEquals("description", invalid.field)

        val notYours = api { json("""{"code":"NOT_YOURS","detail":"This booking isn't yours"}""", HttpStatusCode.Forbidden) }
        assertFailsWith<ApiError.NotFound> { notYours.forBooking("b-9") }
    }

    @Test
    fun theSupportTeamReadsTheQueueAndSettlesAReport() = httpTest {
        val adminCase = """{"report":$refunded,"customerName":"Priya","customerMobile":"9822200401",
            "professionalName":"Asha","paid":52.5,"refundable":0,"visitValue":52.5,"damageLeft":6000,
            "photos":{"before":[],"after":[{"id":"ph-2","kind":"AFTER","url":"/api/v1/visit-photos/ph-2?expires=1&signature=s",
            "takenAt":"2026-12-22T05:20:00Z","stamp":{"takenAt":"2026-12-22T05:20:00Z","device":"Unknown device"}}]}}"""
        val api = admin { request ->
            if (request.method == HttpMethod.Get) json("[$adminCase]") else json(adminCase)
        }

        val queue = api.supportCases(CaseStatus.OPEN)
        val settled = api.decideSupport("c-1", SupportDecision(CaseOutcome.CREDITS, amountRupees = 100, note = "  Sorry. "))

        assertEquals("OPEN", sent[0].url.parameters["status"])
        assertEquals("Priya", queue.single().customerName)
        assertEquals(600_000L, queue.single().damageLeftPaise)
        // What the home looked like after, for the decision: a full address and the stamp's facts.
        val after = queue.single().photos.after.single()
        assertTrue(after.url.startsWith("http") && after.url.endsWith("/api/v1/visit-photos/ph-2?expires=1&signature=s"))
        assertEquals("Unknown device", after.stamp?.device)
        assertEquals("/api/v1/admin/support/c-1/decision", sent[1].url.encodedPath)
        assertTrue("\"outcome\":\"CREDITS\"" in bodies[1])
        assertTrue("\"amount\":100" in bodies[1])
        assertTrue("\"note\":\"Sorry.\"" in bodies[1])
        assertNull(settled.case.claimPaise)
    }
}
