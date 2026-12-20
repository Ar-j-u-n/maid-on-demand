package com.maidondemand.core

import com.maidondemand.core.admin.HttpAdminApi
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.partner.HttpPartnerApi
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.store.CartItem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

/**
 * Account deletion, gift cards, ratings and favourites over HTTP, for the customer, partner and admin clients,
 * against canned maid-booking answers (shapes from the server's RelationshipApiTest).
 */
class HttpRelationshipApiTest {
    private val simulation = SimulationController(initial = SimulationSettings(latency = Latency.NONE))
    private val sent = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()

    private val engine: (suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) -> MockEngine = { handler ->
        MockEngine { request ->
            sent += request
            bodies += (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            handler(request)
        }
    }

    private fun customer(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = HttpMaidApi(
        baseUrl = { "http://server.test:8080/" },
        simulation = simulation,
        network = SimulatedNetwork(simulation, Random(1)),
        token = { "tok" },
        engine = engine(handler),
    )

    private fun httpTest(block: suspend () -> Unit) = runTest { withContext(Dispatchers.Default) { block() } }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf("Content-Type", "application/json"))

    private fun MockRequestHandleScope.problem(status: Int, code: String?, detail: String) = respond(
        """{"title":"t","status":$status,"detail":"$detail"${code?.let { ""","code":"$it"""" } ?: ""}}""",
        HttpStatusCode.fromValue(status),
        headersOf("Content-Type", "application/problem+json"),
    )

    @Test
    fun deletingTheAccountChecksFirstThenSendsTheTypedWord() = httpTest {
        val api = customer { request ->
            if (request.method == HttpMethod.Get) {
                json("""{"allowed":false,"blockers":[{"code":"MONEY_BALANCE","message":"Use your ₹500 of Money first, or ask support to pay it back to you","count":500}],"removed":["Your addresses"],"kept":["Your bills"]}""")
            } else {
                problem(409, "DELETION_BLOCKED", "Use your ₹500 of Money first")
            }
        }
        val check = api.deletionCheck()
        assertEquals(false, check.allowed)
        assertTrue(check.blockers.single().startsWith("Use your ₹500"))
        assertEquals("http://server.test:8080/api/v1/me/deletion", sent[0].url.toString())

        assertEquals("confirm", assertFailsWith<ApiError.Invalid> { api.deleteAccount() }.field)
        assertEquals(HttpMethod.Delete, sent[1].method)
        assertEquals("""{"confirm":"DELETE"}""", bodies[1])
    }

    @Test
    fun aGiftCardIsBoughtWithTheKeyAndASimulatedInstrument() = httpTest {
        val card = """{"id":"gc-1","code":"ABCD-2345-EFGH","amount":500,"purchasedAt":"2026-12-20T05:00:00Z","expiresAt":"2027-12-20T05:00:00Z","state":"UNUSED"}"""
        val api = customer { json(card, HttpStatusCode.Created) }
        val bought = api.buyGiftCard(500, PaymentMethod.UPI, "gift-1")
        assertEquals("ABCD-2345-EFGH", bought.code)
        assertTrue(bought.unused)
        assertEquals("http://server.test:8080/api/v1/gift-cards", sent[0].url.toString())
        assertEquals("gift-1", sent[0].headers["Idempotency-Key"])
        assertEquals("""{"amount":500,"method":"UPI","details":{"vpa":"maidondemand.demo@okbank"}}""", bodies[0])

        // Money can't buy a gift card: never sent.
        assertEquals("method", assertFailsWith<ApiError.Invalid> { api.buyGiftCard(500, PaymentMethod.BALANCE, "gift-2") }.field)
        assertEquals(1, sent.size)
    }

    @Test
    fun redeemingAddsToMoneyAndUsedOrWrongCodesAreAboutTheCode() = httpTest {
        var answer: suspend MockRequestHandleScope.() -> HttpResponseData = {
            json("""{"accountId":"acc-42","total":500.00,"cash":500.00,"bonus":0,"entries":[]}""")
        }
        val api = customer { answer() }
        assertEquals(50_000, api.redeemGiftCard(" ABCD2345EFGH ").cashPaise)
        assertEquals("""{"code":"ABCD2345EFGH"}""", bodies[0])

        answer = { problem(409, "GIFT_CARD_USED", "This gift card has already been used") }
        assertEquals("code", assertFailsWith<ApiError.Invalid> { api.redeemGiftCard("ABCD2345EFGH") }.field)
        answer = { problem(429, null, "Too many wrong codes. Try again in 60 minutes") }
        assertFailsWith<ApiError.RateLimited> { api.redeemGiftCard("ZZZZ") }
    }

    @Test
    fun ratingsAreReadPerBookingAndSentOncePerVisit() = httpTest {
        var rated = false
        val api = customer { request ->
            when {
                request.method == HttpMethod.Get -> json(
                    """{"bookingId":"bk-1","maidId":"pro-asha","maidName":"Asha Rao","tagOptions":["On time","Thorough"],
                       "visits":[{"occurrenceId":"occ-1","completedAt":"2026-12-20T06:00:00Z","canRate":true,"rateBy":"2026-12-27T06:00:00Z","stars":null,"tags":[]}]}""",
                )
                rated -> problem(409, "ALREADY_RATED", "You've already rated this visit")
                else -> {
                    rated = true
                    json("""{"occurrenceId":"occ-1","stars":5}""", HttpStatusCode.Created)
                }
            }
        }
        val ratings = api.bookingRatings("bk-1")
        assertEquals(listOf("On time", "Thorough"), ratings.tagOptions)
        assertTrue(ratings.visits.single().canRate)
        assertNull(ratings.visits.single().stars)

        api.rateVisit("bk-1", "occ-1", 5, listOf("On time"), " Great ")
        assertEquals("http://server.test:8080/api/v1/bookings/bk-1/occurrences/occ-1/rating", sent[1].url.toString())
        assertEquals("""{"stars":5,"tags":["On time"],"comment":"Great"}""", bodies[1])
        assertEquals("rating", assertFailsWith<ApiError.Invalid> { api.rateVisit("bk-1", "occ-1", 4, emptyList(), "") }.field)
    }

    @Test
    fun favouritesArePutAndDeletedAndCarryWhatWasBookedLastTime() = httpTest {
        val list = """[{"maidId":"pro-asha","name":"Asha Rao","rating":4.6,"ratingCount":5,"ratingLabel":"4.6 (5)","city":"bengaluru",
            "bookable":true,"lastItems":[{"serviceId":"utensils","minutes":30}]}]"""
        val api = customer { request -> if (request.method == HttpMethod.Delete) json("[]") else json(list) }
        val kept = api.setFavourite("pro-asha", true)
        assertEquals(HttpMethod.Put, sent[0].method)
        assertEquals("http://server.test:8080/api/v1/me/favourites/pro-asha", sent[0].url.toString())
        assertEquals(listOf(CartItem("utensils", 30)), kept.single().lastItems)
        assertTrue(api.setFavourite("pro-asha", false).isEmpty())
        assertEquals(HttpMethod.Delete, sent[1].method)
    }

    @Test
    fun theProfessionalRatesTheHouseholdOnceAndLearnsWhichAreRated() = httpTest {
        var answer: suspend MockRequestHandleScope.() -> HttpResponseData = { json("""["occ-1"]""") }
        val api = HttpPartnerApi(baseUrl = { "http://server.test:8080" }, token = { "tok" }, engine = engine { answer() })
        assertEquals(listOf("occ-1"), api.householdRated("pro-asha"))
        assertEquals("http://server.test:8080/api/v1/partners/pro-asha/household-ratings", sent[0].url.toString())

        answer = { json("""{"occurrenceId":"occ-2","stars":4}""") }
        api.rateHousehold("bk-2", "occ-2", 4, "  ")
        assertEquals("""{"stars":4,"note":null}""", bodies[1]) // a blank note is sent as none
        answer = { problem(409, "ALREADY_RATED", "already") }
        assertEquals("rating", assertFailsWith<ApiError.Invalid> { api.rateHousehold("bk-2", "occ-2", 4, "") }.field)
        assertFailsWith<ApiError.Invalid> { api.rateHousehold("bk-2", "occ-2", 0, "") }
        assertEquals(3, sent.size) // no stars: never sent
    }

    @Test
    fun adminsReadGiftCardsWithoutCodesAndHouseholdRatings() = httpTest {
        val api = HttpAdminApi(baseUrl = { "http://server.test:8080" }, token = { "tok" }, engine = engine { request ->
            if (request.url.encodedPath.endsWith("gift-cards")) {
                json("""[{"id":"gc-1","lastFour":"EFGH","amount":500,"buyerId":"acc-1","buyerName":"Priya","purchasedAt":"2026-12-20T05:00:00Z","expiresAt":"2027-12-20T05:00:00Z","state":"USED","redeemedBy":"acc-2","redeemedByName":null,"redeemedAt":"2026-12-21T05:00:00Z"}]""")
            } else {
                json("""{"customerId":"acc-1","average":4.5,"count":2,"ratings":[{"bookingId":"bk-1","maidId":"pro-asha","maidName":"Asha Rao","stars":5,"note":"Kind","createdAt":"2026-12-20T05:00:00Z"}]}""")
            }
        })
        val card = api.giftCards().single()
        assertEquals("EFGH", card.lastFour)
        assertEquals("USED", card.state)
        assertTrue(card.redeemedAt != null)
        val household = api.householdRatings("acc-1")
        assertEquals(4.5, household.average)
        assertEquals("Asha Rao", household.ratings.single().maidName)
        assertEquals("http://server.test:8080/api/v1/admin/customers/acc-1/household-ratings", sent[1].url.toString())
    }
}
