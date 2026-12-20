package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CancelDenial
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.QuoteLine
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.Session
import com.maidondemand.core.format.money
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.payment.DemoPayments
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.TimeOfDay
import com.maidondemand.core.model.WalletEntryType
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.FailureMode
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.release.AppKind
import com.maidondemand.core.release.AppPlatform
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.UpdateKind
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
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

/**
 * The HTTP client against canned maid-booking responses (shapes copied from the server's own API test):
 * what it sends, and how every answer maps to app models and [ApiError]s.
 */
class HttpMaidApiTest {

    private val simulation = SimulationController(initial = SimulationSettings(latency = Latency.NONE))
    private val sent = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()

    private var token: String? = null

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = HttpMaidApi(
        baseUrl = { "http://server.test:8080/" },
        simulation = simulation,
        network = SimulatedNetwork(simulation, Random(1)),
        token = { token },
        engine = MockEngine { request ->
            sent += request
            bodies += (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            handler(request)
        },
    )

    /** Real time inside: MockEngine answers on its own thread, which virtual time would race past. */
    private fun httpTest(block: suspend () -> Unit) = runTest { withContext(Dispatchers.Default) { block() } }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf("Content-Type", "application/json"))

    private fun MockRequestHandleScope.problem(status: Int, code: String?, detail: String) = respond(
        """{"type":"about:blank","title":"t","status":$status,"detail":"$detail"${code?.let { ""","code":"$it"""" } ?: ""}}""",
        HttpStatusCode.fromValue(status),
        headersOf("Content-Type", "application/problem+json"),
    )

    /** A 400 as the server sends it: the fields and what's wrong with each. */
    private fun MockRequestHandleScope.fieldProblem(field: String, message: String) = respond(
        """{"status":400,"detail":"$message","errors":{"$field":"$message"}}""",
        HttpStatusCode.BadRequest,
        headersOf("Content-Type", "application/problem+json"),
    )

    private val request = CreateBookingRequest(CUSTOMER, "pro-asha", ServiceType.CLEANING, TUESDAY_10AM, ASHA_DETAILS)

    @Test
    fun theVersionCheckSaysWhichBuildThisIsAndReadsTheUpdate() = httpTest {
        val answer = api {
            json(
                """{"latestVersion":"1.4","latestBuild":14,"minimumBuild":10,"update":"HARD",
                "storeUrl":"https://example.test/store","title":"Update needed","message":"Update to 1.4.",
                "releaseNotes":"Faster sign-in."}""",
            )
        }.release(InstalledApp(AppKind.CUSTOMER, AppPlatform.ANDROID, "1.0", 3))
        val asked = sent.single().url
        assertEquals("/api/v1/app/version", asked.encodedPath)
        assertEquals("customer", asked.parameters["app"])
        assertEquals("android", asked.parameters["platform"])
        assertEquals("1.0", asked.parameters["version"])
        assertEquals("3", asked.parameters["build"])
        assertEquals(UpdateKind.HARD, answer.update)
        assertEquals(10, answer.minimumBuild)
        assertEquals("Faster sign-in.", answer.releaseNotes)
    }

    @Test
    fun aWeeklyBookingShowsItsNextVisitAndIsPricedForAllOfThem() = httpTest {
        val api = api {
            json(
                """
                {"id":"BK-7","maidId":"pro-asha","maidName":"Asha Nair","customerId":"$CUSTOMER","type":"RECURRING",
                 "service":"CLEANING","status":"CONFIRMED","createdAt":"2026-12-21T03:30:00Z",
                 "holdExpiresAt":"2026-12-21T03:40:00Z",
                 "occurrences":[
                  {"id":"o1","start":"2026-12-22T04:30:00Z","end":"2026-12-22T05:00:00Z","price":5.25,"status":"CANCELLED",
                   "discount":49.35,"discountLabel":"Pass"},
                  {"id":"o2","start":"2026-12-29T04:30:00Z","end":"2026-12-29T05:00:00Z","price":5.25,"status":"CONFIRMED",
                   "discount":49.35,"discountLabel":"Pass"},
                  {"id":"o3","start":"2027-01-05T04:30:00Z","end":"2027-01-05T05:00:00Z","price":54.60,"status":"CONFIRMED"}]}
                """.trimIndent(),
            )
        }

        val booking = api.booking(CUSTOMER, "BK-7")

        assertEquals(Instant.parse("2026-12-29T04:30:00Z"), booking.startAt) // the first one still on
        assertEquals(30, booking.minutes)
        assertEquals(6_510L, booking.pricePaise)
        assertEquals(listOf("o1", "o2", "o3"), booking.visits.map { it.id })
        assertEquals(BookingStatus.CANCELLED, booking.visits.first().status)
        assertEquals(9_870L, booking.discountPaise)
        assertEquals("Pass", booking.discountLabel)
    }

    @Test
    fun aBookingShowsTheLatestVisitsPhotosUntilTheNextVisitHasSome() = httpTest {
        val photo = """{"id":"ph-1","kind":"AFTER","url":"/api/v1/visit-photos/ph-1?expires=1&signature=s",
            "takenAt":"2026-12-22T05:20:00Z","width":1200,"height":1600,"stamp":null}"""
        val api = api {
            json(
                """
                {"id":"BK-8","maidId":"pro-asha","maidName":"Asha Nair","customerId":"$CUSTOMER","type":"RECURRING",
                 "service":"CLEANING","status":"CONFIRMED","createdAt":"2026-12-21T03:30:00Z",
                 "occurrences":[
                  {"id":"o1","start":"2026-12-22T04:30:00Z","end":"2026-12-22T05:30:00Z","price":449,"status":"CONFIRMED",
                   "visitStatus":"COMPLETED","photos":{"before":[],"after":[$photo],"minBefore":1,"minAfter":1,"maxPerKind":4}},
                  {"id":"o2","start":"2026-12-29T04:30:00Z","end":"2026-12-29T05:30:00Z","price":449,"status":"CONFIRMED",
                   "visitStatus":"SCHEDULED","photos":{"before":[],"after":[],"minBefore":1,"minAfter":1,"maxPerKind":4}}]}
                """.trimIndent(),
            )
        }

        val booking = api.booking(CUSTOMER, "BK-8")

        assertEquals(Instant.parse("2026-12-29T04:30:00Z"), booking.startAt) // the next visit
        val after = booking.photos.after.single() // the last visit's, until the next one has some
        assertEquals("/api/v1/visit-photos/ph-1?expires=1&signature=s", after.url) // the screen's image() adds the server
        assertEquals(1200, after.width)
        assertNull(after.stamp)
    }

    @Test
    fun signInIsACustomerCodeThenTheServersAccountAndToken() = httpTest {
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/code")) {
                json("""{"challengeId":"otp-7","expiresAt":"2026-12-22T04:35:00Z","resendAt":"2026-12-22T04:30:30Z"}""", HttpStatusCode.Created)
            } else {
                json("""{"token":"tok-1","expiresAt":"2027-01-21T04:30:00Z","newAccount":true,
                    "account":{"id":"acc-42","role":"CUSTOMER","mobile":"9876543210","status":"ACTIVE"}}""")
            }
        }

        val challenge = api.requestCode("98765 43210")
        val session = api.verifyCode(challenge, "123456")

        assertEquals("""{"role":"CUSTOMER","mobile":"9876543210"}""", bodies[0])
        assertEquals("otp-7", challenge.id)
        assertEquals("""{"challengeId":"otp-7","code":"123456"}""", bodies[1])
        assertEquals(Session("acc-42", "9876543210", "tok-1"), session)
        assertEquals(null, sent[0].headers["Authorization"]) // nobody is signed in yet
    }

    @Test
    fun storeCallsSendTheCartAndReadTheServersWords() = httpTest {
        token = "tok-1"
        val api = api { request ->
            when (request.url.encodedPath) {
                "/api/v1/app/bootstrap" -> json("""{"version":"v9","copy":{"cart.go":"Go to cart"},"config":{"map":{"defaultZoom":16}}}""")
                "/api/v1/catalogue" -> json("""{"city":"pune","services":[{"id":"utensils","name":"Utensils","fromPriceLabel":"₹47",
                    "durations":[{"minutes":30,"label":"30 mins","priceLabel":"₹47"}],"pairsWith":["kitchen-cleaning"]}],"extra":1}""")
                "/api/v1/cart/quote" -> json("""{"summary":{"title":"1 service","totalMinutes":30},"lines":[{"label":"Item total","value":"₹47"}],
                    "total":{"label":"To pay","value":"₹54.62","paise":5462},"problem":null}""")
                "/api/v1/cart/bookings" -> json(
                    """{"id":"bk-1","maidId":"pro-asha","maidName":"Asha Nair","customerId":"$CUSTOMER","service":"DISHWASHING","status":"PENDING_PAYMENT",
                    "createdAt":"2026-12-21T03:30:00Z","holdExpiresAt":"2026-12-21T03:40:00Z",
                    "occurrences":[{"id":"o1","start":"2026-12-22T04:30:00Z","end":"2026-12-22T05:30:00Z","price":54.62,"status":"ACTIVE"}],
                    "tasks":[{"serviceId":"utensils","name":"Utensils","minutes":60}],"display":{"title":"Utensils","statusLabel":"Waiting for payment"}}""",
                    HttpStatusCode.Created,
                )
                else -> respond(
                    """{"status":400,"detail":"Check the address.","errors":{"house":"Add the flat or house number."}}""",
                    HttpStatusCode.BadRequest,
                    headersOf("Content-Type", "application/problem+json"),
                )
            }
        }

        val boot = api.bootstrap()
        assertEquals("Go to cart", boot.copy["cart.go"])
        assertEquals(16, boot.config.map.defaultZoom)
        assertEquals("customer", sent.last().url.parameters["app"])
        assertEquals("kitchen-cleaning", api.catalogue("pune")["utensils"]?.pairsWith?.single())
        assertEquals("pune", sent.last().url.parameters["city"])

        val quote = api.quote(CartRequest("pune", listOf(CartItem("utensils", 30))))
        assertEquals("₹54.62", quote.total.value)
        assertTrue(bodies.last().contains("\"items\":[{\"serviceId\":\"utensils\",\"minutes\":30}]"))

        val booked = api.book(CartBookingRequest("a-1", "pune", listOf(CartItem("utensils", 60)), CartMode.INSTANT), "key-1")
        assertEquals("key-1", sent.last().headers["Idempotency-Key"])
        assertEquals(60, booked.minutes)
        assertEquals("Utensils", booked.tasks.single().name)
        assertEquals("Waiting for payment", booked.display?.statusLabel)

        val refused = assertFailsWith<ApiError.Invalid> {
            api.saveAddress(CUSTOMER, Address(house = "", area = "Kothrud", cityId = "pune", pincode = "411038"))
        }
        assertEquals("Add the flat or house number.", refused.fields["house"])
        assertEquals("http://server.test:8080/media/a.jpg", api.imageUrl("/media/a.jpg"))
    }

    @Test
    fun aCartTotalWithPaiseIsShownToThePaisaNotRounded() = httpTest {
        token = "tok-1"
        // A cart bill can end in paise (5% GST): ₹54.60 must not read back as ₹55 on the receipt.
        val payment = """{"id":"pay-1","method":"UPI","amount":54.60,"status":"SUCCEEDED","createdAt":"2026-12-21T03:31:00Z"}"""
        val api = api {
            json(
                booking(status = "CONFIRMED", latestPayment = payment)
                    .replace(""""price":449.00""", """"price":54.60""")
                    .replace(""""activeTotal":449.00""", """"activeTotal":54.60"""),
            )
        }
        val booking = api.booking(CUSTOMER, "BK-1")
        assertEquals(5_460L, booking.pricePaise)
        assertEquals(5_460L, booking.payment?.amountPaise)
        assertEquals("₹54.60", money(booking.pricePaise))
    }

    @Test
    fun aSavedAddressWithNoLandmarkReadsBack() = httpTest {
        token = "tok-1"
        // The server sends null for fields the customer left empty; that must not read as a broken answer.
        val api = api {
            json(
                """{"id":"a-1","label":"HOME","name":null,"house":"4B","street":"100 Feet Road","area":"Indiranagar","landmark":null,
                "city":"bengaluru","pincode":"560038","lat":12.97,"lng":77.64,"title":"Home","subtitle":"4B, 100 Feet Road"}""",
                HttpStatusCode.Created,
            )
        }
        val saved = api.saveAddress(CUSTOMER, Address(house = "4B", area = "Indiranagar", cityId = "bengaluru", pincode = "560038"))
        assertEquals("a-1", saved.id)
        assertEquals("", saved.landmark)
        assertEquals("Home", saved.title)
    }

    @Test
    fun aCityAddedOnTheServerAfterThisAppShippedIsKeptNotDroppedOrRelabelled() = httpTest {
        token = "tok-1"
        val api = api { request ->
            when (request.url.encodedPath) {
                "/api/v1/cities" -> json("""[{"id":"jaipur","name":"Jaipur","state":"Rajasthan","served":true,"professionals":3}]""")
                else -> json("""[{"id":"a-9","label":"HOME","house":"12","area":"C-Scheme","city":"jaipur","pincode":"302001"}]""")
            }
        }
        val jaipur = api.cities().single()
        assertEquals("jaipur", jaipur.city.id)
        assertEquals("Jaipur", jaipur.city.name)
        assertEquals("jaipur", api.addresses(CUSTOMER).single().cityId)
    }

    @Test
    fun signedInCallsCarryTheTokenAndServerRefusalsMapToAppErrors() = httpTest {
        token = "tok-1"
        var answer: Pair<Int, String?> = 401 to "SESSION_ENDED"
        val api = api { problem(answer.first, answer.second, "refused") }

        assertFailsWith<ApiError.Unauthorized> { api.bookings(CUSTOMER) }
        assertEquals("Bearer tok-1", sent.single().headers["Authorization"])

        answer = 403 to "NOT_YOURS"
        assertFailsWith<ApiError.NotFound> { api.booking(CUSTOMER, "bk-9") } // someone else's: reveal nothing

        answer = 409 to "OTP_EXPIRED"
        val expired = assertFailsWith<ApiError.Invalid> { api.verifyCode(CodeChallenge("otp-7", "9876543210", Instant.DISTANT_PAST), "123456") }
        assertEquals("code", expired.field)
    }

    @Test
    fun daySearchSendsTheQueryAndMapsProfessionals() = httpTest {
        val api = api { json("[${searchResult(ASHA)}, ${searchResult(ASHA.replace("\"locality\":\"Indiranagar\"", "\"locality\":\"Powai\",\"city\":\"mumbai\""))}]") }

        val results = api.search(SearchQuery("bengaluru", ServiceType.CLEANING, LocalDate(2026, 12, 22), TimeOfDay.MORNING, 4.5, 500, area = "Indiranagar"))

        val url = sent.single().url
        assertEquals("/api/v1/maids/search/day", url.encodedPath)
        assertEquals("bengaluru", url.parameters["city"])
        assertEquals("Indiranagar", url.parameters["locality"])
        assertEquals("CLEANING", url.parameters["service"])
        assertEquals("2026-12-22", url.parameters["date"])
        assertEquals("MORNING", url.parameters["timeOfDay"])
        assertEquals("4.5", url.parameters["minRating"])
        assertEquals("500", url.parameters["maxPrice"])
        // A professional in another city isn't one the customer can book: dropped.
        val asha = results.single()
        assertEquals("pro-asha", asha.professional.id)
        assertEquals(449, asha.price)
        assertEquals(TUESDAY_10AM, asha.earliestSlot.start)
        assertEquals(3, asha.matchingSlots)
    }

    @Test
    fun professionalCarriesPricesHoursDaysOffAndSlots() = httpTest {
        val api = api {
            json("""{"maid":$ASHA,"service":"CLEANING","date":"2026-12-22","price":449.00,
                     "slots":[{"start":"2026-12-22T04:30:00Z","end":"2026-12-22T05:30:00Z"}]}""")
        }

        val detail = api.professional("pro-asha", ServiceType.CLEANING, LocalDate(2026, 12, 22))

        assertEquals("/api/v1/maids/pro-asha/slots", sent.single().url.encodedPath)
        assertEquals(449, detail.price)
        assertEquals(listOf(TUESDAY_10AM), detail.openSlots.map { it.start })
        val asha = detail.professional
        assertEquals("Indiranagar", asha.area)
        assertEquals("bengaluru", asha.cityId)
        assertEquals(mapOf(ServiceType.CLEANING to 449, ServiceType.DISHWASHING to 299, ServiceType.LAUNDRY to 199), asha.prices)
        assertEquals(7 to 15, asha.workStartHour to asha.workEndHour)
        assertEquals(setOf(DayOfWeek.SUNDAY), asha.daysOff)
        assertEquals(listOf("Kannada", "English"), asha.languages)
    }

    @Test
    fun createBookingSendsTheKeyAndTheVisitAndMapsTheHold() = httpTest {
        val api = api { json(booking(), HttpStatusCode.Created) }

        val booking = api.createBooking(request, "key-1")

        val post = sent.single()
        assertEquals(HttpMethod.Post, post.method)
        assertEquals("key-1", post.headers["Idempotency-Key"])
        val body = bodies.single()
        assertTrue(""""start":"2026-12-22T04:30:00Z"""" in body, body)
        assertTrue(""""end":"2026-12-22T05:30:00Z"""" in body, body)
        assertTrue(""""type":"SCHEDULED"""" in body && """"mobile":"9876543210"""" in body, body)
        assertEquals("BK-1", booking.id)
        assertEquals(BookingStatus.PENDING_PAYMENT, booking.status)
        assertEquals("Asha Nair", booking.professionalName)
        assertEquals(44_900L, booking.pricePaise)
        assertEquals(TUESDAY_10AM, booking.startAt)
        assertEquals(MONDAY_9AM + 10.minutes, booking.holdExpiresAt)
    }

    @Test
    fun serverRefusalsBecomeTheAppsErrors() = httpTest {
        var answer: MockRequestHandleScope.() -> HttpResponseData = { problem(409, "SLOT_UNAVAILABLE", "Maid pro-asha is not available") }
        val api = api { answer() }

        assertFailsWith<ApiError.SlotUnavailable> { api.createBooking(request, "k") }

        answer = { problem(409, "BOOST_NEEDED", "Nobody is free at 8:00 pm in their usual hours now. Add a ₹100 boost") }
        val boost = assertFailsWith<ApiError.BoostNeeded> { api.createBooking(request, "k") }
        assertTrue(boost.message!!.startsWith("Nobody is free at 8:00 pm"))

        answer = { fieldProblem("customer.mobile", "Enter a 10-digit Indian mobile number") }
        val invalid = assertFailsWith<ApiError.Invalid> { api.createBooking(request, "k") }
        assertEquals("mobile", invalid.field)

        answer = { problem(400, null, "A SCHEDULED booking must start in the future") }
        assertEquals("slot", assertFailsWith<ApiError.Invalid> { api.createBooking(request, "k") }.field)

        answer = { problem(409, "IDEMPOTENCY_CONFLICT", "Idempotency-Key 'k' was already used for a different booking request") }
        assertFailsWith<ApiError.IdempotencyMismatch> { api.createBooking(request, "k") }

        answer = { problem(409, "IDEMPOTENCY_IN_PROGRESS", "A booking with Idempotency-Key 'k' is still being processed") }
        assertTrue(assertFailsWith<ApiError.Server> { api.createBooking(request, "k") }.isTransient)

        answer = { problem(500, null, "Something went wrong") }
        assertEquals(500, assertFailsWith<ApiError.Server> { api.createBooking(request, "k") }.code)

        answer = { respond("<html>not json</html>", HttpStatusCode.OK, headersOf("Content-Type", "text/html")) }
        assertEquals(502, assertFailsWith<ApiError.Server> { api.createBooking(request, "k") }.code)

        answer = { throw IllegalStateException("connection refused") }
        val unreachable = assertFailsWith<ApiError.Unreachable> { api.createBooking(request, "k") }
        assertEquals("http://server.test:8080/", unreachable.url)
        assertTrue(unreachable.isTransient)
    }

    @Test
    fun slotConflictSimulationBooksTheSlotAsSomeoneElseFirst() = httpTest {
        simulation.setFailure(Failure.SLOT_CONFLICT, FailureMode.ONCE)
        val api = api { req ->
            when {
                req.url.encodedPath.endsWith("/payments") -> json(payment("SUCCEEDED"), HttpStatusCode.Created)
                sent.size == 1 -> json(booking(customerId = "someone-else", id = "BK-other"), HttpStatusCode.Created)
                else -> problem(409, "SLOT_UNAVAILABLE", "taken")
            }
        }

        assertFailsWith<ApiError.SlotUnavailable> { api.createBooking(request, "key-1") }

        assertEquals(
            listOf("/api/v1/bookings", "/api/v1/bookings/BK-other/payments", "/api/v1/bookings"),
            sent.map { it.url.encodedPath },
        )
        assertTrue(""""customerId":"someone-else"""" in bodies[0])
        assertNull(sent[0].headers["Idempotency-Key"])
        assertEquals("key-1", sent[2].headers["Idempotency-Key"])
    }

    @Test
    fun payUsesSimulatedInstrumentsAndThenReadsTheBooking() = httpTest {
        val api = api { req ->
            if (req.method == HttpMethod.Post) json(payment("SUCCEEDED"), HttpStatusCode.Created)
            else json(booking(status = "CONFIRMED", latestPayment = payment("SUCCEEDED")))
        }

        val result = api.pay(PayRequest(CUSTOMER, "BK-1", PaymentMethod.UPI), "pay-key")

        assertEquals("pay-key", sent[0].headers["Idempotency-Key"])
        assertTrue(""""vpa":"${HttpMaidApi.DEMO_UPI_ID}"""" in bodies[0], bodies[0])
        assertEquals(BookingStatus.CONFIRMED, result.booking.status)
        assertEquals(PaymentStatus.SUCCEEDED, result.payment.status)
        assertEquals(44_900L, result.payment.amountPaise)

        api.pay(PayRequest(CUSTOMER, "BK-1", PaymentMethod.CARD), "pay-key-2")
        assertTrue(""""cardToken":"${HttpMaidApi.DEMO_CARD_TOKEN}"""" in bodies[2], bodies[2])
    }

    @Test
    fun aDeclineIsAnErrorAndItsRetrySendsTheSameInstrument() = httpTest {
        simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        val api = api { json(payment("FAILED"), HttpStatusCode.Created) }

        val declined = assertFailsWith<ApiError.PaymentDeclined> { api.pay(PayRequest(CUSTOMER, "BK-1", PaymentMethod.UPI), "k1") }
        assertTrue("Declined by issuer" in declined.reason)
        assertFailsWith<ApiError.PaymentDeclined> { api.pay(PayRequest(CUSTOMER, "BK-1", PaymentMethod.UPI), "k1") }

        assertTrue("decline@okbank" in bodies[0])
        assertEquals(bodies[0], bodies[1]) // same key, same request: the server replays instead of refusing
    }

    @Test
    fun theCardPagesTestCardIsSentAsItsTokenOnly() = httpTest {
        val api = api { req ->
            if (req.method == HttpMethod.Post) json(payment("FAILED"), HttpStatusCode.Created)
            else json(booking(status = "PENDING_PAYMENT"))
        }
        val declining = PaymentInstrument(PaymentMethod.CARD, DemoPayments.DECLINE_CARD_TOKEN)

        assertFailsWith<ApiError.PaymentDeclined> { api.pay(PayRequest(CUSTOMER, "BK-1", PaymentMethod.CARD, declining), "k1") }

        assertEquals("""{"method":"CARD","details":{"cardToken":"tok_decline"}}""", bodies[0])
        assertTrue(DemoPayments.TEST_CARDS.none { it.number in bodies[0] })
    }

    @Test
    fun anExpiredHoldOrCancelledBookingCannotBePaid() = httpTest {
        var code = "HOLD_EXPIRED"
        val api = api { problem(409, code, "refused") }

        assertFailsWith<ApiError.HoldExpired> { api.pay(PayRequest(CUSTOMER, "BK-1", PaymentMethod.UPI), "k") }
        code = "ALREADY_CANCELLED"
        assertEquals("booking", assertFailsWith<ApiError.Invalid> { api.pay(PayRequest(CUSTOMER, "BK-1", PaymentMethod.UPI), "k") }.field)
    }

    @Test
    fun anotherCustomersBookingIsNotFound() = httpTest {
        val api = api { json(booking(customerId = "cust-9000000000")) }

        assertFailsWith<ApiError.NotFound> { api.booking(CUSTOMER, "BK-1") }
        assertFailsWith<ApiError.NotFound> { api.cancel(CUSTOMER, "BK-1", "k") }
        assertEquals(2, sent.size) // cancel stopped at the ownership check
    }

    @Test
    fun cancelSendsTheKeyAndShowsTheServersRefund() = httpTest {
        val api = api { req ->
            if (req.method == HttpMethod.Get) json(booking(status = "CONFIRMED"))
            else json("""{"booking":${booking(status = "CANCELLED", totalRefunded = 224.5)},"refunds":[],"totalRefunded":224.50}""")
        }

        val cancelled = api.cancel(CUSTOMER, "BK-1", "cancel-key")

        assertEquals("cancel-key", sent[1].headers["Idempotency-Key"])
        // No scope: the server cancels the one visit, or what's left of a weekly booking.
        assertTrue(""""scope":null""" in bodies[1])
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertEquals(22_450L, cancelled.refundPaise) // ₹224.50 exactly: never rounded
    }

    @Test
    fun aRefundToMoneyIsAskedForAndShown() = httpTest {
        val payment = """{"id":"pay-1","bookingId":"BK-1","method":"UPI","amount":449.00,"status":"REFUNDED",
            "createdAt":"2026-12-21T03:31:00Z","refundedTo":"BALANCE"}"""
        val api = api { req ->
            if (req.method == HttpMethod.Get) json(booking(status = "CONFIRMED"))
            else json("""{"booking":${booking(status = "CANCELLED", totalRefunded = 449.0, latestPayment = payment)},"refunds":[],"totalRefunded":449.00}""")
        }

        val cancelled = api.cancel(CUSTOMER, "BK-1", "cancel-key", RefundTo.BALANCE)

        assertTrue(""""refundTo":"BALANCE"""" in bodies[1])
        assertEquals(RefundTo.BALANCE, cancelled.refundedTo)
        assertEquals(44_900L, cancelled.refundPaise)
    }

    @Test
    fun moneyIsReadInPaiseWithItsTermsAndEntries() = httpTest {
        token = "tok-1"
        val api = api {
            json(
                """{"accountId":"acc-42","total":262.50,"cash":250.00,"bonus":12.50,"expired":0.00,
                "nextExpiry":{"amount":12.50,"at":"2027-01-05T03:30:00Z"},
                "entries":[{"id":"e2","bucket":"BONUS","type":"TOP_UP_BONUS","amount":12.50,"note":"5% extra","createdAt":"2026-12-21T03:30:00Z","expiresAt":"2027-01-05T03:30:00Z"},
                           {"id":"e1","bucket":"CASH","type":"TOP_UP","amount":250.00,"note":"Added","createdAt":"2026-12-21T03:30:00Z"},
                           {"id":"e0","bucket":"CASH","type":"SOMETHING_NEW","amount":1.00,"createdAt":"2026-12-21T03:30:00Z"}],
                "rules":{"topUpOptions":[250,500,1000],"minTopUp":100,"maxTopUp":10000,"topUpBonusPercent":5,"bonusMinTopUp":250,
                         "bonusExpiryDays":15,"bonusMaxSharePercent":100,"referrerReward":100,"refereeReward":50,"referralExpiryDays":30}}"""
            )
        }

        val wallet = api.wallet(CUSTOMER)

        assertEquals("/api/v1/wallet", sent.single().url.encodedPath)
        assertEquals("Bearer tok-1", sent.single().headers["Authorization"])
        assertEquals(26_250, wallet.totalPaise)
        assertEquals(1_250, wallet.bonusPaise)
        assertEquals(Instant.parse("2027-01-05T03:30:00Z"), wallet.nextExpiry?.at)
        assertEquals(listOf(WalletEntryType.TOP_UP_BONUS, WalletEntryType.TOP_UP), wallet.entries.map { it.type }) // unknown kinds left out
        assertTrue(wallet.entries.first().bonus)
        assertEquals(listOf(250, 500, 1000), wallet.terms.topUpOptions)
    }

    @Test
    fun aTopUpSendsTheKeyAndASimulatedInstrumentAndKeepsItForRetries() = httpTest {
        val empty = """{"accountId":"acc-42","total":525.00,"cash":500.00,"bonus":25.00,"entries":[]}"""
        var answer: Pair<Int, String?>? = null
        val api = api { answer?.let { problem(it.first, it.second, "Payment declined: Card declined") } ?: json(empty, HttpStatusCode.Created) }

        assertEquals(52_500, api.topUp(CUSTOMER, 500, PaymentMethod.UPI, "top-1").totalPaise)
        assertEquals("top-1", sent[0].headers["Idempotency-Key"])
        assertEquals("""{"amount":500,"method":"UPI","details":{"vpa":"maidondemand.demo@okbank"}}""", bodies[0])

        simulation.setFailure(Failure.PAYMENT_DECLINED, FailureMode.ONCE)
        answer = 409 to "PAYMENT_DECLINED"
        assertFailsWith<ApiError.PaymentDeclined> { api.topUp(CUSTOMER, 250, PaymentMethod.CARD, "top-2") }
        assertTrue("tok_decline" in bodies[1])
        assertFailsWith<ApiError.PaymentDeclined> { api.topUp(CUSTOMER, 250, PaymentMethod.CARD, "top-2") }
        assertTrue("tok_decline" in bodies[2]) // the same request again for the same key

        answer = 400 to null
        assertEquals("amount", assertFailsWith<ApiError.Invalid> { api.topUp(CUSTOMER, 50, PaymentMethod.UPI, "top-3") }.field)
        assertEquals("method", assertFailsWith<ApiError.Invalid> { api.topUp(CUSTOMER, 50, PaymentMethod.BALANCE, "top-4") }.field)
        assertEquals(4, sent.size) // Money can't top up Money: never sent
    }

    @Test
    fun payingFromMoneySendsNoInstrumentAndAShortBalanceSaysHowShort() = httpTest {
        val api = api { req ->
            if (req.method == HttpMethod.Get) json(booking())
            else json(
                """{"id":"pay-1","bookingId":"BK-1","method":"BALANCE","amount":449.00,"status":"FAILED",
                "failureReason":"Not enough balance: ₹262.50 available for ₹449.00","createdAt":"2026-12-21T03:31:00Z"}""",
                HttpStatusCode.Created,
            )
        }

        val short = assertFailsWith<ApiError.PaymentDeclined> {
            api.pay(PayRequest(CUSTOMER, "BK-1", PaymentMethod.BALANCE), "pay-key")
        }

        assertEquals("""{"method":"BALANCE","details":{}}""", bodies[0])
        assertEquals("Not enough balance. ₹262.50 available for ₹449.00.", short.reason)
    }

    @Test
    fun referralCodesAreReadAndUsedAndRefusalsLandOnTheCodeField() = httpTest {
        var refusal: Pair<Int, String?>? = null
        val api = api { req ->
            when {
                refusal != null -> problem(refusal!!.first, refusal!!.second, "You have already used a referral code")
                req.method == HttpMethod.Get -> json(
                    """{"code":"ABC234","unlocked":true,"referrerReward":100,"refereeReward":50,"friendsJoined":2,
                    "friendsRewarded":1,"earned":100.00,"joinedWith":null,"canUseCode":false}"""
                )
                else -> json("""{"accountId":"acc-42","total":50.00,"cash":0.00,"bonus":50.00,"entries":[]}""")
            }
        }

        val status = api.referral(CUSTOMER)
        assertEquals("ABC234", status.code)
        assertEquals(2, status.friendsJoined)
        assertEquals(10_000, status.earnedPaise)
        assertEquals(5_000, api.useReferralCode(CUSTOMER, " abc234 ").bonusPaise)
        assertEquals("""{"code":"abc234"}""", bodies[1])

        refusal = 409 to "ALREADY_REFERRED"
        val again = assertFailsWith<ApiError.Invalid> { api.useReferralCode(CUSTOMER, "ABC234") }
        assertEquals("code", again.field)
        assertEquals("You have already used a referral code.", again.message)
        refusal = 400 to null
        assertEquals("code", assertFailsWith<ApiError.Invalid> { api.useReferralCode(CUSTOMER, "NOPE99") }.field)
    }

    @Test
    fun cancelRefusalsKeepTheirReason() = httpTest {
        var code = "ALREADY_STARTED"
        val api = api { req -> if (req.method == HttpMethod.Get) json(booking()) else problem(409, code, "no") }

        assertEquals(CancelDenial.ALREADY_STARTED, assertFailsWith<ApiError.NotCancellable> { api.cancel(CUSTOMER, "BK-1", "k") }.reason)
        code = "ALREADY_CANCELLED"
        assertEquals(CancelDenial.ALREADY_CANCELLED, assertFailsWith<ApiError.NotCancellable> { api.cancel(CUSTOMER, "BK-1", "k") }.reason)
        code = "HOLD_EXPIRED"
        assertEquals(CancelDenial.NOT_ACTIVE, assertFailsWith<ApiError.NotCancellable> { api.cancel(CUSTOMER, "BK-1", "k") }.reason)
    }

    @Test
    fun bookingsAreTheCustomersOwnSoonestFirst() = httpTest {
        val api = api {
            json("[${booking(id = "late", start = "2026-12-23T04:30:00Z")}, ${booking(id = "soon")}, ${booking(id = "theirs", customerId = "cust-9000000000")}]")
        }

        assertEquals(listOf("soon", "late"), api.bookings(CUSTOMER).map { it.id })
        assertEquals(CUSTOMER, sent.single().url.parameters["customerId"])
    }

    @Test
    fun aQuoteSendsTheVisitAndTipAndShowsTheServersBill() = httpTest {
        val api = api { json(QUOTE) }

        val quote = api.quote(QuoteRequest("pro-asha", ServiceType.CLEANING, Instant.parse("2026-12-26T03:30:00Z"), tip = 30))

        assertEquals("/api/v1/quotes", sent.single().url.encodedPath)
        assertTrue(""""maidId":"pro-asha"""" in bodies.single() && """"tip":30""" in bodies.single())
        assertTrue(""""start":"2026-12-26T03:30:00Z"""" in bodies.single())
        assertEquals(listOf(QuoteLine.Kind.VISIT, QuoteLine.Kind.SURCHARGE, QuoteLine.Kind.TIP), quote.lines.map { it.kind })
        assertEquals(listOf(449, 20, 30), quote.lines.map { it.amount })
        assertEquals(499, quote.total)
        assertEquals(22.33, quote.gstIncluded)
        assertEquals(listOf(499, 264), quote.refunds.map { it.refund }) // 264.50 shows as 264
        assertEquals(Instant.parse("2026-12-26T04:00:00Z"), quote.arriveBy)
        assertEquals(listOf(20, 30, 50), quote.tipOptions)
    }

    @Test
    fun aRefusedTipIsAboutTheTip() = httpTest {
        val api = api { fieldProblem("tip", "A tip is whole rupees from 0 to 500") }

        val refused = assertFailsWith<ApiError.Invalid> {
            api.quote(QuoteRequest("pro-asha", ServiceType.CLEANING, Instant.parse("2026-12-26T03:30:00Z"), tip = 900))
        }
        assertEquals("tip", refused.field)
    }

    @Test
    fun slotsAndBookingsCarryTheSurchargeTipAndBoost() = httpTest {
        val api = api { req ->
            if (req.url.encodedPath.endsWith("/slots")) {
                json(
                    """{"maid":$ASHA,"service":"CLEANING","date":"2026-12-26","price":449.00,"ruleVersion":1,"slots":[
                    {"start":"2026-12-26T03:30:00Z","end":"2026-12-26T04:30:00Z","surcharge":20.00,"surchargeLabel":"Weekend morning"},
                    {"start":"2026-12-26T05:30:00Z","end":"2026-12-26T06:30:00Z","surcharge":0.00,"surchargeLabel":null}]}""",
                )
            } else {
                json(
                    booking().replace(""""price":449.00,""", """"price":599.00,"surcharge":20.00,"tip":30.00,"boost":100.00,""")
                        .replace(""""totalRefunded":0.0""", """"totalRefunded":0.0,"ruleVersion":1"""),
                )
            }
        }

        val slots = api.professional("pro-asha", ServiceType.CLEANING, LocalDate.parse("2026-12-26")).openSlots
        assertEquals(listOf(20, 0), slots.map { it.surcharge })
        assertEquals(listOf("Weekend morning", null), slots.map { it.surchargeLabel })

        val held = api.createBooking(holdRequest(Instant.parse("2026-12-22T04:30:00Z"))(CUSTOMER).copy(tip = 30), "k")
        assertTrue(""""tip":30""" in bodies.last())
        assertEquals(59_900L, held.pricePaise)
        assertEquals(2_000L, held.surchargePaise)
        assertEquals(3_000L, held.tipPaise)
        assertEquals(10_000L, held.boostPaise)
        assertEquals(1, held.ruleVersion)
    }

    @Test
    fun theRefundPreviewIsTheServersAndOnlyForTheOwner() = httpTest {
        var owner = CUSTOMER
        val api = api { json("""{"booking":${booking(status = "CONFIRMED", customerId = owner)},"refunds":[],"totalRefunded":254.50}""") }

        assertEquals(25_450L, api.refundPreview(CUSTOMER, "BK-1")) // ₹254.50, as the server will refund it
        assertEquals("/api/v1/bookings/BK-1/cancellations/preview", sent.single().url.encodedPath)
        assertNull(sent.single().url.parameters["scope"])
        owner = "cust-9000000000"
        assertFailsWith<ApiError.NotFound> { api.refundPreview(CUSTOMER, "BK-1") }
    }

    @Test
    fun simulatedOfflineAndServerErrorsNeverReachTheServer() = httpTest {
        val api = api { json("[]") }

        simulation.setOffline(true)
        assertFailsWith<ApiError.Offline> { api.bookings(CUSTOMER) }
        simulation.setOffline(false)
        simulation.setFailure(Failure.SERVER_ERROR, FailureMode.ONCE)
        assertFailsWith<ApiError.Server> { api.bookings(CUSTOMER) }

        assertTrue(sent.isEmpty())
        assertTrue(api.bookings(CUSTOMER).isEmpty())
    }

    private companion object {
        val QUOTE = """
            {"ruleVersion":1,"maidId":"pro-asha","maidName":"Asha Nair","service":"CLEANING",
             "start":"2026-12-26T03:30:00Z","end":"2026-12-26T04:30:00Z","arriveBy":"2026-12-26T04:00:00Z",
             "lines":[{"kind":"VISIT","label":"Cleaning, 60 min","amount":449.00},
                      {"kind":"SURCHARGE","label":"Weekend morning","amount":20.00},
                      {"kind":"TIP","label":"Tip for Asha","amount":30.00}],
             "total":499.00,"gstPercent":5,"gstIncluded":22.33,
             "refunds":[{"until":"2026-12-25T03:30:00Z","percent":100,"refund":499.00},
                        {"until":"2026-12-26T01:30:00Z","percent":50,"refund":264.50}],
             "cancellationPolicy":"Full refund up to 24 hours before the visit, then no refund. Tips are always refunded.",
             "tipOptions":[20,30,50],"durationsMinutes":[30,60,90,120]}
        """.trimIndent()

        val ASHA = """
            {"id":"pro-asha","name":"Asha Nair","locality":"Indiranagar","skills":["CLEANING","DISHWASHING","LAUNDRY"],
             "hourlyRate":299.00,"serviceRates":{"CLEANING":449.00,"DISHWASHING":299.00,"LAUNDRY":199.00},
             "gender":"FEMALE","rating":4.8,"reviewCount":214,"experienceYears":9,"languages":["Kannada","English"],
             "bio":"Spotless kitchens.","timeZone":"Asia/Kolkata",
             "availability":[{"type":"WEEKLY","days":["MONDAY","TUESDAY","WEDNESDAY","THURSDAY","FRIDAY","SATURDAY"],
                              "from":"07:00:00","to":"15:00:00"}]}
        """.trimIndent()

        fun searchResult(maid: String) =
            """{"maid":$maid,"price":449.00,"earliestSlot":{"start":"2026-12-22T04:30:00Z","end":"2026-12-22T05:30:00Z"},"matchingSlots":3}"""

        fun payment(status: String) = """
            {"id":"pay-1","bookingId":"BK-1","occurrenceId":"occ-1","method":"UPI","amount":449.00,"status":"$status",
             "gatewayReference":"mock_ch_1","failureReason":${if (status == "FAILED") "\"Declined by issuer (mock)\"" else "null"},
             "refundedAmount":null,"createdAt":"2026-12-21T03:31:00Z","refundedAt":null}
        """.trimIndent()

        fun booking(
            id: String = "BK-1",
            status: String = "PENDING_PAYMENT",
            customerId: String = CUSTOMER,
            start: String = "2026-12-22T04:30:00Z",
            latestPayment: String? = null,
            totalRefunded: Double = 0.0,
        ) = """
            {"id":"$id","maidId":"pro-asha","maidName":"Asha Nair","locality":"Indiranagar","customerId":"$customerId",
             "type":"SCHEDULED","service":"CLEANING","status":"$status","activeTotal":449.00,
             "createdAt":"2026-12-21T03:30:00Z","holdExpiresAt":"2026-12-21T03:40:00Z",
             "customer":{"name":"Priya Sharma","mobile":"9876543210","address":"Flat 4B, Rose Apartments"},
             "occurrences":[{"id":"occ-1","start":"$start","end":"2026-12-22T05:30:00Z","price":449.00,"status":"$status"}],
             "latestPayment":${latestPayment ?: "null"},"totalRefunded":$totalRefunded}
        """.trimIndent()
    }
}
