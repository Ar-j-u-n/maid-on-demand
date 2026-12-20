package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.partner.Handover
import com.maidondemand.core.partner.HttpPartnerApi
import com.maidondemand.core.partner.PartnerApplication
import com.maidondemand.core.partner.PartnerGender
import com.maidondemand.core.partner.PartnerStage
import com.maidondemand.core.partner.StatementKind
import com.maidondemand.core.partner.WorkSchedule
import com.maidondemand.core.store.LatLng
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

/** The partner client against canned maid-booking answers (shapes from the server's PartnerAppApiTest). */
class HttpPartnerApiTest {

    private val sent = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()

    private var token: String? = null
    private var sessionEnded = 0

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = HttpPartnerApi(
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

    private fun MockRequestHandleScope.json(body: String) = respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))

    private fun MockRequestHandleScope.problem(status: Int, code: String?, detail: String = "refused") = respond(
        """{"title":"t","status":$status,"detail":"$detail"${code?.let { ""","code":"$it"""" } ?: ""}}""",
        HttpStatusCode.fromValue(status),
        headersOf("Content-Type", "application/problem+json"),
    )

    @Test
    fun theVersionCheckSaysWhichBuildThisIsAndReadsTheUpdate() = httpTest {
        val answer = api {
            json(
                """{"latestVersion":"1.4","latestBuild":14,"minimumBuild":10,"update":"HARD",
                "storeUrl":"https://example.test/store","title":"Update needed","message":"Update to 1.4.",
                "releaseNotes":"Faster sign-in."}""",
            )
        }.release(InstalledApp(AppKind.PARTNER, AppPlatform.IOS, "1.0", 3))
        val asked = sent.single().url
        assertEquals("/api/v1/app/version", asked.encodedPath)
        assertEquals("partner", asked.parameters["app"])
        assertEquals("ios", asked.parameters["platform"])
        assertEquals("1.0", asked.parameters["version"])
        assertEquals("3", asked.parameters["build"])
        assertEquals(UpdateKind.HARD, answer.update)
        assertEquals(10, answer.minimumBuild)
        assertEquals("Faster sign-in.", answer.releaseNotes)
    }

    @Test
    fun signInAsksForAPartnerCodeThenReadsTheProfileFromTheAccount() = httpTest {
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/code")) {
                json("""{"challengeId":"otp-1","expiresAt":"2026-12-22T04:35:00Z","resendAt":"2026-12-22T04:30:30Z"}""")
            } else {
                json("""{"token":"tok-asha","expiresAt":"2027-01-21T04:30:00Z","newAccount":false,
                    "account":{"id":"acc-1","role":"PARTNER","mobile":"9000000001","status":"ACTIVE","professional":$ASHA_MAID}}""")
            }
        }

        val challenge = api.requestCode("+91 90000 00001")
        val signedIn = api.verifyCode(challenge, " 123456 ")

        assertEquals("/api/v1/auth/code", sent[0].url.encodedPath)
        assertEquals("""{"role":"PARTNER","mobile":"9000000001"}""", bodies[0])
        assertEquals(Instant.parse("2026-12-22T04:30:30Z"), challenge.resendAt)
        assertEquals("/api/v1/auth/verify", sent[1].url.encodedPath)
        assertEquals("""{"challengeId":"otp-1","code":"123456"}""", bodies[1])
        assertEquals("tok-asha", signedIn.token)
        val session = signedIn.session!!
        assertEquals("pro-asha", session.id)
        assertEquals("9000000001", session.mobile)
        assertEquals(449, session.professional.priceFor(ServiceType.CLEANING))
        assertEquals(setOf(DayOfWeek.SUNDAY), session.professional.daysOff)
    }

    @Test
    fun aNewNumberSignsInWithoutAProfile() = httpTest {
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/code")) {
                json("""{"challengeId":"otp-2","expiresAt":"2026-12-22T04:35:00Z","resendAt":"2026-12-22T04:30:30Z"}""")
            } else {
                json("""{"token":"tok-new","expiresAt":"2027-01-21T04:30:00Z","newAccount":true,
                    "account":{"id":"acc-2","role":"PARTNER","mobile":"9000000123","status":"ACTIVE"}}""")
            }
        }

        val signedIn = api.verifyCode(api.requestCode("9000000123"), "123456")

        assertEquals("tok-new", signedIn.token)
        assertEquals("9000000123", signedIn.mobile)
        assertEquals(null, signedIn.session)
    }

    @Test
    fun homeSaysWhereTheApplicationStands() = httpTest {
        val api = api {
            json("""{"stage":"REJECTED","note":"Add the languages you speak","appliedAt":"2026-12-20T05:00:00Z",
                "accountId":"acc-2","mobile":"9000000123","professional":${PENDING_MAID}}""")
        }

        val home = api.home()

        assertEquals("/api/v1/partners/me", sent.single().url.encodedPath)
        assertEquals(PartnerStage.REJECTED, home.stage)
        assertEquals("Add the languages you speak", home.note)
        assertEquals(Instant.parse("2026-12-20T05:00:00Z"), home.appliedAt)
        assertEquals(PartnerGender.FEMALE, home.gender)
        assertEquals("pro-1a2b3c4d", home.profile!!.id)
        assertEquals("9000000123", home.profile!!.mobile)
    }

    @Test
    fun anApplicationIsSentWithItsScheduleAndAProblemIsCaughtFirst() = httpTest {
        val api = api { json("""{"stage":"APPLIED","appliedAt":"2026-12-22T04:20:00Z","mobile":"9000000123","professional":$PENDING_MAID}""") }
        val application = PartnerApplication(
            name = " Meena Rao ", gender = PartnerGender.FEMALE, cityId = "bengaluru", area = "HSR Layout", experienceYears = 3,
            languages = listOf("Kannada", " ", "Tamil"), bio = "Careful with plants.",
            schedule = WorkSchedule(setOf(DayOfWeek.MONDAY), 8, 18, mapOf(ServiceType.CLEANING to 399)),
        )

        assertFailsWith<ApiError.Invalid> { api.apply(application.copy(cityId = null)) }
        assertTrue(sent.isEmpty())

        val home = api.apply(application)

        assertEquals(HttpMethod.Post, sent.single().method)
        assertEquals("/api/v1/partners/applications", sent.single().url.encodedPath)
        assertEquals(
            """{"name":"Meena Rao","gender":"FEMALE","locality":"HSR Layout","city":"bengaluru","experienceYears":3,"languages":["Kannada","Tamil"],""" +
                """"bio":"Careful with plants.","days":["MONDAY"],"from":"08:00","to":"18:00","services":{"CLEANING":399.0}}""",
            bodies.single(),
        )
        assertEquals(PartnerStage.APPLIED, home.stage)
    }

    @Test
    fun anApprovedProfessionalCantApplyAgain() = httpTest {
        val api = api { problem(409, "ALREADY_APPROVED", "Already approved") }
        val error = assertFailsWith<ApiError.Invalid> {
            api.apply(
                PartnerApplication("Meena Rao", PartnerGender.FEMALE, "bengaluru", "HSR Layout", 3, emptyList(), "",
                    WorkSchedule(setOf(DayOfWeek.MONDAY), 8, 18, mapOf(ServiceType.CLEANING to 399))),
            )
        }
        assertTrue("Availability" in error.message.orEmpty())
    }

    @Test
    fun aWrongCodeIsAFieldErrorInASentence() = httpTest {
        val api = api { problem(409, "OTP_WRONG", "Wrong code: 4 tries left") }

        val error = assertFailsWith<ApiError.Invalid> { api.verifyCode(CodeChallenge("otp-1", "9000000001", Instant.DISTANT_PAST), "000000") }

        assertEquals("code", error.field)
        assertEquals("Wrong code. 4 tries left.", error.message)
        assertEquals(0, sessionEnded)
    }

    @Test
    fun suspendedAndTooManyCodesHaveTheirOwnErrors() = httpTest {
        val suspended = api { problem(403, "PARTNER_SUSPENDED", "Your profile is suspended: contact support") }
        assertFailsWith<ApiError.Forbidden> { suspended.requestCode("9000000001") }

        val limited = api {
            respond(
                """{"title":"t","status":429,"detail":"Wait a little before asking for another code","retryAfterSeconds":21}""",
                HttpStatusCode.TooManyRequests,
                headersOf("Content-Type", "application/problem+json"),
            )
        }
        assertEquals(21, assertFailsWith<ApiError.RateLimited> { limited.requestCode("9000000001") }.retryAfterSeconds)
    }

    @Test
    fun everyCallCarriesTheTokenAndA401EndsTheSession() = httpTest {
        token = "tok-asha"
        val api = api { problem(401, "SESSION_ENDED", "Your session has ended") }

        assertFailsWith<ApiError.Unauthorized> { api.jobs("pro-asha") }

        assertEquals("Bearer tok-asha", sent.single().headers["Authorization"])
        assertEquals(1, sessionEnded)
    }

    @Test
    fun someoneElsesJobLooksMissing() = httpTest {
        token = "tok-asha"
        val api = api { problem(403, "NOT_YOURS", "You can only act on your own jobs and schedule") }

        assertFailsWith<ApiError.NotFound> { api.accept("bk-9") }
    }

    @Test
    fun jobsAreMappedWithDecisionVisitAndPayout() = httpTest {
        val api = api { json("[$JOB]") }

        val job = api.jobs("pro-asha").single()

        assertEquals("/api/v1/partners/pro-asha/jobs", sent.single().url.encodedPath)
        assertEquals("bk-1", job.bookingId)
        assertEquals("occ-1", job.visitId)
        assertEquals(ServiceType.CLEANING, job.service)
        assertEquals(Instant.parse("2026-12-22T04:30:00Z"), job.start)
        assertEquals(44_900L, job.pricePaise)
        assertEquals(35_920L, job.payoutPaise) // ₹359.20 exactly, as the statement will show it
        assertEquals(BookingStatus.CONFIRMED, job.bookingStatus)
        assertEquals(PartnerDecision.PENDING, job.decision)
        assertEquals(VisitStatus.SCHEDULED, job.visit)
        assertEquals("Priya Sharma", job.customer.name)
        assertTrue(job.isNew)
        assertEquals(0L, job.boostPaise)
    }

    @Test
    fun aPinnedAddressCarriesItsPointForDirections() = httpTest {
        val pinned = JOB.replace(""""address":"12 CMH Road, Indiranagar"}""", """"address":"12 CMH Road, Indiranagar","lat":12.97,"lng":77.64}""")
        val api = api { json("[$pinned, $JOB]") }

        val (withPin, withoutPin) = api.jobs("pro-asha")

        assertEquals(LatLng(12.97, 77.64), withPin.customerPoint)
        assertNull(withoutPin.customerPoint)
    }

    @Test
    fun aBoostedJobSaysHowMuchOfThePayIsTheBoost() = httpTest {
        val api = api { json("[" + JOB.replace(""""payout":359.20,""", """"payout":459.20,"boost":100.00,""") + "]") }

        val job = api.jobs("pro-asha").single()

        assertEquals(45_920L, job.payoutPaise)
        assertEquals(10_000L, job.boostPaise)
    }

    @Test
    fun aJobsPhotosComeWithTheirRulesAndFullAddresses() = httpTest {
        val withPhotos = JOB.replace(
            """"createdAt":"2026-12-19T06:00:00Z"}""",
            """"createdAt":"2026-12-19T06:00:00Z","photos":{"before":[$PHOTO],"after":[],"minBefore":1,"minAfter":1,"maxPerKind":4}}""",
        )
        val api = api { json("[$withPhotos, $JOB]") }

        val (photographed, older) = api.jobs("pro-asha")

        val before = photographed.photos.before.single()
        assertEquals("ph-1", before.id)
        assertEquals(PhotoKind.BEFORE, before.kind)
        assertEquals("http://server.test:8080/api/v1/visit-photos/ph-1?expires=1&signature=s", before.url)
        assertEquals(Instant.parse("2026-12-22T04:20:00Z"), before.takenAt)
        assertEquals(0, photographed.photos.needed(PhotoKind.BEFORE))
        assertEquals(1, photographed.photos.needed(PhotoKind.AFTER))
        // A server from before visit photos: none, and nothing asked for.
        assertEquals(VisitPhotos.NONE, older.photos)
    }

    @Test
    fun aVisitPhotoIsSentAsItsBytesWithWhereItWasTaken() = httpTest {
        val api = api { respond(PHOTOS, HttpStatusCode.Created, headersOf("Content-Type", "application/json")) }
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01)

        val photos = api.uploadVisitPhoto("bk-1", "occ-1", PhotoKind.BEFORE, jpeg, LocationReading(12.97, 77.64, 9.0, mocked = true))

        val request = sent.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/api/v1/bookings/bk-1/occurrences/occ-1/photos", request.url.encodedPath)
        assertEquals("BEFORE", request.url.parameters["kind"])
        assertEquals("12.97", request.url.parameters["lat"])
        assertEquals("77.64", request.url.parameters["lng"])
        assertEquals("9.0", request.url.parameters["accuracyMeters"])
        assertEquals("true", request.url.parameters["mocked"])
        assertEquals("image/jpeg", request.body.contentType?.toString())
        assertTrue((request.body as OutgoingContent.ByteArrayContent).bytes().contentEquals(jpeg))
        // The visit's photos as the server has them now, links made full addresses.
        assertEquals("http://server.test:8080/api/v1/visit-photos/ph-1?expires=1&signature=s", photos.before.single().url)
    }

    @Test
    fun aPhotoWithoutALocationSendsNoneAndNotAPictureIsRefusedFirst() = httpTest {
        val api = api { respond(PHOTOS, HttpStatusCode.Created, headersOf("Content-Type", "application/json")) }

        api.uploadVisitPhoto("bk-1", "occ-1", PhotoKind.AFTER, byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A), null)
        val refused = assertFailsWith<ApiError.Invalid> {
            api.uploadVisitPhoto("bk-1", "occ-1", PhotoKind.AFTER, "not a photo".encodeToByteArray(), null)
        }

        assertEquals(setOf("kind"), sent.single().url.parameters.names())
        assertEquals("image/png", sent.single().body.contentType?.toString())
        assertEquals("photo", refused.field)
    }

    @Test
    fun photoRulesAreRefusalsOnThePhotosInTheServersWords() = httpTest {
        val api = api { request ->
            if (request.method == HttpMethod.Delete) problem(409, "PHOTO_NOT_NOW", "Before photos can't change once the visit has started")
            else problem(409, "BEFORE_PHOTOS_NEEDED", "Take at least 1 before photo, then enter the start code")
        }

        val start = assertFailsWith<ApiError.Invalid> { api.start("bk-1", "occ-1", "4821") }
        val delete = assertFailsWith<ApiError.Invalid> { api.deleteVisitPhoto("bk-1", "occ-1", "ph-1") }

        assertEquals("photos", start.field)
        assertEquals("Take at least 1 before photo, then enter the start code.", start.message)
        assertEquals("photos", delete.field)
        assertEquals("/api/v1/bookings/bk-1/occurrences/occ-1/photos/ph-1", sent.last().url.encodedPath)
    }

    @Test
    fun aWrongStartCodeIsAnErrorOnTheCodeField() = httpTest {
        val api = api { problem(409, "WRONG_START_CODE") }

        val error = assertFailsWith<ApiError.Invalid> { api.start("bk-1", "occ-1", "0000") }

        assertEquals("/api/v1/bookings/bk-1/occurrences/occ-1/start", sent.single().url.encodedPath)
        assertEquals("""{"code":"0000"}""", bodies.single())
        assertEquals("code", error.field)
    }

    @Test
    fun conflictsBecomeWordsAProfessionalCanActOn() = httpTest {
        val api = api { problem(409, "TOO_EARLY") }

        val error = assertFailsWith<ApiError.Invalid> { api.start("bk-1", "occ-1", "1234") }

        assertEquals("Tap I've arrived first, or wait until 15 minutes before the visit.", error.message)
    }

    @Test
    fun acceptDeclineAndCompleteHitTheirEndpoints() = httpTest {
        val api = api { request ->
            when {
                request.url.encodedPath.endsWith("/decline") ->
                    json("""{"outcome":"HANDED_ON","booking":null,"refunds":[],"totalRefunded":0}""")
                request.url.encodedPath.endsWith("/release") ->
                    json("""{"outcome":"WITHDRAWN","booking":$BOOKING,"refunds":[],"totalRefunded":449}""")
                else -> json(BOOKING)
            }
        }

        api.accept("bk-1")
        assertEquals(Handover.HANDED_ON, api.decline("bk-1"))
        assertEquals(Handover.WITHDRAWN, api.release("bk-1"))
        api.complete("bk-1", "occ-1")

        assertEquals(
            listOf(
                "/api/v1/bookings/bk-1/acceptance",
                "/api/v1/bookings/bk-1/decline",
                "/api/v1/bookings/bk-1/release",
                "/api/v1/bookings/bk-1/occurrences/occ-1/complete",
            ),
            sent.map { it.url.encodedPath },
        )
        assertTrue(sent.all { it.method == HttpMethod.Post })
    }

    @Test
    fun theStatementIsInPaiseWithEachKindOfLine() = httpTest {
        val api = api { json(STATEMENT) }

        val statement = api.statement("pro-asha")

        assertEquals("/api/v1/partners/pro-asha/payouts", sent.single().url.encodedPath)
        assertEquals(71840, statement.earnedPaise)
        assertEquals(35920, statement.paidOutPaise)
        assertEquals(35920, statement.availablePaise)
        assertEquals(10000, statement.minimumPaise)
        assertEquals(listOf(StatementKind.PAYOUT, StatementKind.VISIT), statement.lines.map { it.kind })
        assertEquals(-35920, statement.lines[0].amountPaise)
        assertEquals(ServiceType.CLEANING, statement.lines[1].service)
        assertEquals(8980, statement.lines[1].commissionPaise)
        assertEquals(3000, statement.lines[1].tipPaise)
    }

    @Test
    fun aWithdrawalCarriesItsKeyAndTheAmountInRupees() = httpTest {
        val api = api { json(STATEMENT) }

        api.withdraw("pro-asha", 15050, "key-1")

        assertEquals(HttpMethod.Post, sent.single().method)
        assertEquals("/api/v1/partners/pro-asha/payouts", sent.single().url.encodedPath)
        assertEquals("key-1", sent.single().headers["Idempotency-Key"])
        assertEquals("""{"amount":150.5}""", bodies.single())
    }

    @Test
    fun aRefusedWithdrawalReadsAsASentence() = httpTest {
        val api = api { problem(400, null, "amount: withdraw at least ₹100.00, or all of ₹40.00") }

        val error = assertFailsWith<ApiError.Invalid> { api.withdraw("pro-asha", 1000, "key-1") }

        assertEquals("Withdraw at least ₹100.00, or all of ₹40.00.", error.message)
    }

    @Test
    fun deletingAnAccountChecksFirstThenSendsTheConfirmWord() = httpTest {
        val api = api { request ->
            when (request.method) {
                HttpMethod.Get -> json("""{"allowed":false,"blockers":[{"code":"UNPAID_EARNINGS","message":"Withdraw your ₹359.20 of earnings first","count":1}],
                    "removed":["Your profile"],"kept":["Past visits"]}""")
                HttpMethod.Delete -> json("""{"deleted":true}""")
                else -> problem(405, null)
            }
        }

        val check = api.deletionCheck()
        api.deleteAccount()

        assertEquals(false, check.allowed)
        assertEquals(listOf("Withdraw your ₹359.20 of earnings first"), check.blockers)
        assertEquals(listOf("Your profile"), check.removed)
        assertEquals(listOf("/api/v1/me/deletion", "/api/v1/me"), sent.map { it.url.encodedPath })
        assertEquals("""{"confirm":"DELETE"}""", bodies[1])
    }

    @Test
    fun aBlockedDeletionSaysWhatToDo() = httpTest {
        val api = api { problem(409, "DELETION_BLOCKED", "Withdraw your ₹359.20 of earnings first") }

        val error = assertFailsWith<ApiError.Invalid> { api.deleteAccount() }

        assertEquals("Withdraw your ₹359.20 of earnings first.", error.message)
    }

    @Test
    fun aScheduleIsSentAsDaysHoursAndPrices() = httpTest {
        val api = api { json(ASHA_MAID) }

        val session = api.updateSchedule(
            "pro-asha",
            WorkSchedule(setOf(DayOfWeek.MONDAY), fromHour = 8, toHour = 24, prices = mapOf(ServiceType.COOKING to 500), openToBoosts = true),
        )

        assertEquals(HttpMethod.Put, sent.single().method)
        assertEquals("/api/v1/maids/pro-asha/schedule", sent.single().url.encodedPath)
        assertEquals(
            """{"days":["MONDAY"],"from":"08:00","to":"23:59","services":{"COOKING":500.0},"openToBoosts":true}""",
            bodies.single(),
        )
        assertTrue(session.professional.openToBoosts)
    }

    @Test
    fun theProfileIsTheProfessionalsOwnViewWithTheirNumberAndBoostChoice() = httpTest {
        val api = api { json("""{"stage":"APPROVED","mobile":"9000000001","professional":$ASHA_MAID}""") }

        val session = api.profile("pro-asha")

        // Not the public /maids/{id}, which leaves both out.
        assertEquals("/api/v1/partners/me", sent.single().url.encodedPath)
        assertEquals("9000000001", session.mobile)
        assertTrue(session.professional.openToBoosts)
    }

    @Test
    fun anInvalidScheduleIsRefusedBeforeAnythingIsSent() = httpTest {
        val api = api { json(ASHA_MAID) }

        assertFailsWith<ApiError.Invalid> { api.updateSchedule("pro-asha", WorkSchedule(emptySet(), 8, 20, mapOf(ServiceType.COOKING to 500))) }

        assertTrue(sent.isEmpty())
    }

    private companion object {
        const val ASHA_MAID = """{"id":"pro-asha","name":"Asha Kumari","locality":"Indiranagar","skills":["CLEANING"],
            "serviceRates":{"CLEANING":449},"rating":4.8,"reviewCount":212,"experienceYears":6,"languages":["Kannada"],
            "bio":"Tidy.","availability":[{"type":"WEEKLY","days":["MONDAY","TUESDAY","WEDNESDAY","THURSDAY","FRIDAY","SATURDAY"],
            "from":"07:00","to":"21:00"}],"mobile":"9000000001","openToBoosts":true}"""

        const val PENDING_MAID = """{"id":"pro-1a2b3c4d","name":"Meena Rao","gender":"FEMALE","locality":"HSR Layout",
            "skills":["CLEANING"],"serviceRates":{"CLEANING":399},"rating":0,"reviewCount":0,"experienceYears":3,
            "languages":["Kannada"],"bio":"","availability":[{"type":"WEEKLY","days":["MONDAY"],"from":"08:00","to":"18:00"}]}"""

        const val STATEMENT = """{"earned":718.40,"paidOut":359.20,"available":359.20,"minimum":100.00,"commissionPercent":20,
            "lines":[{"id":"payout:key-0","kind":"PAYOUT","at":"2026-12-21T06:00:00Z","amount":-359.20,"note":"Sent to your UPI (simulated)"},
            {"id":"bk-1:occ-1","kind":"VISIT","at":"2026-12-20T05:30:00Z","bookingId":"bk-1","service":"CLEANING","amount":389.20,
            "paid":449,"commission":89.80,"tip":30}]}"""

        const val JOB = """{"bookingId":"bk-1","occurrenceId":"occ-1","service":"CLEANING","start":"2026-12-22T04:30:00Z",
            "end":"2026-12-22T05:30:00Z","price":449,"payout":359.20,"bookingStatus":"CONFIRMED","occurrenceStatus":"CONFIRMED",
            "partnerDecision":"PENDING","visitStatus":"SCHEDULED","startedAt":null,"completedAt":null,
            "customer":{"name":"Priya Sharma","mobile":"9876543210","address":"12 CMH Road, Indiranagar"},
            "createdAt":"2026-12-19T06:00:00Z"}"""

        const val PHOTO = """{"id":"ph-1","kind":"BEFORE","url":"/api/v1/visit-photos/ph-1?expires=1&signature=s",
            "takenAt":"2026-12-22T04:20:00Z","width":1600,"height":1200,"stamp":null}"""

        const val PHOTOS = """{"before":[$PHOTO],"after":[],"minBefore":1,"minAfter":1,"maxPerKind":4}"""

        const val BOOKING = """{"id":"bk-1","maidId":"pro-asha","customerId":"cust-9876543210","service":"CLEANING",
            "status":"CONFIRMED","createdAt":"2026-12-19T06:00:00Z","occurrences":[{"id":"occ-1","start":"2026-12-22T04:30:00Z",
            "end":"2026-12-22T05:30:00Z","price":449,"status":"CONFIRMED"}],"partnerDecision":"ACCEPTED","startCode":"4821"}"""
    }
}
