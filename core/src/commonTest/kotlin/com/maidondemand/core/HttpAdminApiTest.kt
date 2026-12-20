package com.maidondemand.core

import com.maidondemand.core.admin.HttpAdminApi
import com.maidondemand.core.admin.RULES_CHANGED
import com.maidondemand.core.admin.Rules
import com.maidondemand.core.admin.inForce
import com.maidondemand.core.api.ApiError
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
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

/** The admin client's rule versions against canned maid-booking answers (shapes from the server's RulesApiTest). */
class HttpAdminApiTest {

    private val sent = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = HttpAdminApi(
        baseUrl = { "http://server.test:8080" },
        token = { "tok-admin" },
        engine = MockEngine { request ->
            sent += request
            bodies += (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            handler(request)
        },
    )

    private fun httpTest(block: suspend () -> Unit) = runTest { withContext(Dispatchers.Default) { block() } }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf("Content-Type", "application/json"))

    @Test
    fun anAccountsDevicesAreReadAndOneIsSignedOut() = httpTest {
        // The server's SignedInDevices.Device: an app that said everything, and an older one that said nothing.
        val devices = """
            [{"id":"0123456789abcdef","signedInAt":"2026-12-21T03:30:00Z","lastSeenAt":"2026-12-21T04:30:00Z",
              "client":{"app":"customer","version":"1.0","build":3,"platform":"android","os":"15",
                        "device":"Google Pixel 8","locale":"en-IN","timeZone":"Asia/Kolkata",
                        "installId":"1f0e5d4c-3b2a-4918-8776-655443322110"}},
             {"id":"fedcba9876543210","signedInAt":"2026-12-20T03:30:00Z","lastSeenAt":null,
              "client":{"app":null,"version":null,"build":null,"platform":null,"os":null,"device":null,
                        "locale":null,"timeZone":null,"installId":null}}]
        """.trimIndent()
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/sign-out")) json("[]") else json(devices)
        }

        val read = api.devices("acc-1")
        val left = api.signOutDevice("acc-1", "0123456789abcdef")

        assertEquals("/api/v1/admin/accounts/acc-1/devices", sent[0].url.encodedPath)
        assertEquals("Google Pixel 8", read[0].device)
        assertEquals(3, read[0].build)
        assertEquals("15", read[0].osVersion)
        assertEquals(kotlin.time.Instant.parse("2026-12-21T04:30:00Z"), read[0].lastSeenAt)
        assertEquals(null, read[1].app)
        assertEquals(null, read[1].lastSeenAt)
        assertEquals("/api/v1/admin/accounts/acc-1/devices/0123456789abcdef/sign-out", sent[1].url.encodedPath)
        assertEquals(io.ktor.http.HttpMethod.Post, sent[1].method)
        assertEquals(emptyList(), left)
    }

    @Test
    fun aBookingsPhotosComeWithTheirStampAndFullAddressesButNoStartCode() = httpTest {
        val api = api {
            json(
                """
                {"booking":{"id":"bk-1","maidId":"pro-asha","maidName":"Asha Nair","customerId":"cust-1","service":"CLEANING",
                  "status":"CONFIRMED","createdAt":"2026-12-21T03:30:00Z","startCode":null,
                  "occurrences":[{"id":"occ-1","start":"2027-01-07T04:30:00Z","end":"2027-01-07T05:30:00Z","price":300.00,
                    "status":"CONFIRMED","visitStatus":"IN_PROGRESS","photos":{"before":[{"id":"ph-1","kind":"BEFORE",
                    "url":"/api/v1/visit-photos/ph-1?expires=1&signature=s","takenAt":"2027-01-07T04:20:00Z","width":1600,
                    "height":1200,"stamp":{"takenAt":"2027-01-07T04:20:00Z","lat":12.9719,"lng":77.6412,"accuracyMeters":12.0,
                    "mocked":true,"distanceMeters":4500,"far":true,"device":"samsung SM-S911B"}}],"after":[],
                    "minBefore":1,"minAfter":1,"maxPerKind":4}}]},
                 "customerName":"Priya Sharma","customerMobile":"9876543210","history":[]}
                """.trimIndent(),
            )
        }

        val detail = api.booking("bk-1")

        val photo = detail.booking.photos.before.single()
        assertEquals("http://server.test:8080/api/v1/visit-photos/ph-1?expires=1&signature=s", photo.url)
        val stamp = checkNotNull(photo.stamp)
        assertTrue(stamp.mocked)
        assertTrue(stamp.far)
        assertEquals(4500, stamp.distanceMeters)
        assertEquals("samsung SM-S911B", stamp.device)
        assertNull(detail.booking.startCode)
    }


    @Test
    fun cancellingForTheCompanySendsTheReasonThenReadsTheBookingAgain() = httpTest {
        val booking = """
            {"booking":{"id":"bk-1","maidId":"pro-asha","maidName":"Asha Nair","locality":"Indiranagar","customerId":"cust-1",
              "type":"SCHEDULED","service":"CLEANING","status":"CANCELLED","activeTotal":0,
              "createdAt":"2026-12-21T03:30:00Z","holdExpiresAt":"2026-12-21T03:40:00Z",
              "customer":{"name":"Priya Sharma","mobile":"9876543210","address":"Flat 4B"},
              "occurrences":[{"id":"occ-1","start":"2027-01-07T04:30:00Z","end":"2027-01-07T05:30:00Z","price":300.00,"status":"CANCELLED"}],
              "latestPayment":null,"totalRefunded":0},
             "customerName":"Priya Sharma","customerMobile":"9876543210","history":[]}
        """.trimIndent()
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/company-cancellation")) json("""{"booking":{},"recovery":{"id":"rc-1"}}""") else json(booking)
        }

        val detail = api.cancelForCompany("bk-1", "  Flooding in the area ")

        assertEquals("/api/v1/admin/bookings/bk-1/company-cancellation", sent[0].url.encodedPath)
        assertEquals("""{"reason":"Flooding in the area"}""", bodies[0])
        assertEquals("/api/v1/admin/bookings/bk-1", sent[1].url.encodedPath)
        assertEquals(com.maidondemand.core.model.BookingStatus.CANCELLED, detail.booking.status)
    }

    @Test
    fun versionsAreReadWithMoneyInPaiseAndTimesAsClockTimes() = httpTest {
        val api = api { json("[${version(2, "2030-01-01T00:00:00Z")},${version(1, "1970-01-01T00:00:00Z")}]") }

        val versions = api.ruleVersions()

        assertEquals("/api/v1/admin/rules", sent.single().url.encodedPath)
        assertEquals("Bearer tok-admin", sent.single().headers["Authorization"])
        assertEquals(listOf(2, 1), versions.map { it.version })
        val pricing = versions[1].rules.pricing
        assertEquals(Rules.Surcharge("Weekend morning", setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), LocalTime(8, 0), LocalTime(11, 0), 2050), pricing.surcharges.single())
        assertEquals(500L, pricing.serviceFeePaise)
        assertEquals(100, pricing.boostRupees)
        assertEquals(LocalTime(7, 0), versions[1].rules.slots.firstStart)
        assertEquals(listOf(Rules.RefundTier(24, 100), Rules.RefundTier(2, 50)), versions[1].rules.refunds)
        assertEquals(30, versions[1].rules.money.referralExpiryDays)
        // Version 2 starts in 2030: version 1 is the one in force today.
        assertEquals(1, inForce(versions, Instant.parse("2027-01-04T03:30:00Z"))?.version)
    }

    @Test
    fun publishingSendsTheWholeSetWithTheVersionItStartedFrom() = httpTest {
        val api = api { json(version(3, "2027-01-05T18:30:00Z"), HttpStatusCode.Created) }
        val v1 = api { json("[${version(1, "1970-01-01T00:00:00Z")}]") }.ruleVersions().single()
        sent.clear(); bodies.clear()

        val published = api.publishRules(
            baseVersion = 2,
            effectiveFrom = Instant.parse("2027-01-05T18:30:00Z"),
            note = "  Higher commission ",
            rules = v1.rules.copy(partner = Rules.Partner(25, 30)),
        )

        assertEquals(HttpMethod.Post, sent.single().method)
        assertEquals("/api/v1/admin/rules", sent.single().url.encodedPath)
        val body = bodies.single()
        listOf(
            """"baseVersion":2""",
            """"effectiveFrom":"2027-01-05T18:30:00Z"""",
            """"note":"Higher commission"""",
            """"partner":{"commissionPercent":25,"acceptWithinMinutes":30}""",
            """{"label":"Weekend morning","days":["SATURDAY","SUNDAY"],"from":"08:00","until":"11:00","amount":20.5}""",
            """"serviceFee":5.0""",
            """"cancellation":{"tiers":[{"hoursBefore":24,"refundPercent":100},{"hoursBefore":2,"refundPercent":50}]}""",
            """"referralExpiryDays":30""",
        ).forEach { part -> assertTrue(part in body, "$part not in $body") }
        assertEquals(3, published.version)
    }

    @Test
    fun aVersionPublishedMeanwhileIsRefusedWithTheServersWords() = httpTest {
        val v1 = api { json("[${version(1, "1970-01-01T00:00:00Z")}]") }.ruleVersions().single()
        val api = api {
            respond(
                """{"status":409,"detail":"Version 2 was published after you started. Reload to see it, then make your change again","code":"RULES_CHANGED"}""",
                HttpStatusCode.Conflict,
                headersOf("Content-Type", "application/problem+json"),
            )
        }

        val refused = assertFailsWith<ApiError.Invalid> { api.publishRules(1, null, "Late", v1.rules) }

        assertEquals(RULES_CHANGED, refused.field)
        assertEquals("Version 2 was published after you started. Reload to see it, then make your change again.", refused.message)
    }

    @Test
    fun theCatalogueIsReadWithPricesInPaiseAndAServiceIsSavedWhole() = httpTest {
        val catalogue = """
            {"version":4,"createdAt":"2027-01-04T03:30:00Z","note":"Paused",
             "categories":[{"id":"cleaning","name":"Cleaning"}],"skills":[{"id":"CLEANING","name":"Cleaning"}],
             "images":["/media/task_mopping.jpg"],"defaultPriceFactor":0.9,"priceFactors":{"pune":0.8},
             "services":[{"id":"sweeping-mopping","name":"Sweeping & Mopping","category":"cleaning","skill":"CLEANING",
               "image":"/media/task_mopping.jpg","badge":null,"rating":4.8,"ratingCount":120,
               "durations":[{"minutes":30,"price":47.5,"mrp":125}],"defaultMinutes":30,"summary":"Floors",
               "included":["All rooms"],"excluded":[],"steps":[{"title":"x","body":"y"}],"faqs":[],"pairsWith":[],"hidden":true}]}
        """.trimIndent()
        val api = api { json(catalogue) }

        val read = api.catalogue()
        val mopping = read.services.single()
        assertEquals(4750L, mopping.lengths.single().pricePaise)
        assertEquals(12500L, mopping.lengths.single().mrpPaise)
        assertEquals(true, mopping.hidden)
        assertEquals(mapOf("pune" to 0.8), read.priceFactors)

        api.saveService(4, " Back on sale ", mopping.copy(hidden = false))
        assertEquals(HttpMethod.Put, sent.last().method)
        assertEquals("/api/v1/admin/catalogue/services/sweeping-mopping", sent.last().url.encodedPath)
        listOf(
            """"baseVersion":4""", """"note":"Back on sale"""", """"skill":"CLEANING"""",
            """"durations":[{"minutes":30,"price":47.5,"mrp":125.0}]""", """"hidden":false""",
        ).forEach { part -> assertTrue(part in bodies.last(), "$part not in ${bodies.last()}") }
    }

    private fun version(n: Int, from: String) = """
        {"version":$n,"effectiveFrom":"$from","createdAt":"1970-01-01T00:00:00Z","createdBy":"system","note":"Starting rules",
         "pricing":{"durationsMinutes":[30,60,90,120],"gstPercent":5,
           "surcharges":[{"label":"Weekend morning","days":["SATURDAY","SUNDAY"],"from":"08:00:00","until":"11:00:00","amount":20.5}],
           "tipOptions":[20,30,50],"maxTip":500,"serviceFee":5.0,"boost":100.0},
         "slots":{"firstStart":"07:00:00","lastEnd":"21:00:00","startEveryMinutes":60,"minLeadMinutes":30,"daysAhead":7,"arrivalWindowMinutes":30},
         "cancellation":{"tiers":[{"hoursBefore":24,"refundPercent":100},{"hoursBefore":2,"refundPercent":50}]},
         "partner":{"commissionPercent":20,"acceptWithinMinutes":15},
         "wallet":{"topUpOptions":[250,500,1000],"minTopUp":100,"maxTopUp":10000,"topUpBonusPercent":5,"bonusMinTopUp":250,
           "bonusExpiryDays":15,"bonusMaxSharePercent":100,"referrerReward":100,"refereeReward":50,"referralExpiryDays":30}}
    """.trimIndent()
}
