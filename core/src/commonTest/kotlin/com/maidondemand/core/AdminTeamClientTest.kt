package com.maidondemand.core

import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.admin.AdminRole
import com.maidondemand.core.admin.AreaAccess
import com.maidondemand.core.admin.HttpAdminApi
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.partner.WorkSchedule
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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.DayOfWeek

/** The admin client's roles, team, review papers and schedule edits (shapes from the server's AdminRolesApiTest). */
class AdminTeamClientTest {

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

    private fun MockRequestHandleScope.problem(status: Int, code: String, detail: String) = respond(
        """{"title":"t","status":$status,"detail":"$detail","code":"$code"}""",
        HttpStatusCode.fromValue(status),
        headersOf("Content-Type", "application/problem+json"),
    )

    @Test
    fun meSaysWhatEachAreaAllowsAndIgnoresAreasItDoesNotKnow() = httpTest {
        val me = api {
            json("""{"accountId":"acc-9","mobile":"9000000083","name":"Demo Support","role":"SUPPORT","roleLabel":"Support",
                "areas":{"GENERAL":"READ","BOOKING_NOTES":"CHANGE","MONEY":"READ","SOMETHING_NEW":"CHANGE"}}""")
        }.me()

        assertEquals("/api/v1/admin/me", sent.single().url.encodedPath)
        assertEquals(AdminRole.SUPPORT, me.role)
        assertTrue(me.canChange(AdminArea.BOOKING_NOTES))
        assertTrue(me.canRead(AdminArea.MONEY))
        assertFalse(me.canChange(AdminArea.MONEY))
        assertFalse(me.canRead(AdminArea.ADMINS))
        assertEquals(AreaAccess.READ, me.areas[AdminArea.GENERAL])
        assertEquals(3, me.areas.size)
    }

    @Test
    fun theTeamIsListedAndChanged() = httpTest {
        val api = api { request ->
            when {
                request.method == HttpMethod.Get -> json("""{"admins":[$OWNER,$FINANCE],
                    "roles":[{"role":"OWNER","label":"Owner","description":"Everything"},{"role":"FINANCE","label":"Finance","description":"Money"}]}""")
                request.method == HttpMethod.Delete -> respond("", HttpStatusCode.NoContent)
                request.method == HttpMethod.Post -> json(FINANCE, HttpStatusCode.Created)
                else -> json(FINANCE.replace("FINANCE", "SUPPORT").replace("Finance", "Support"))
            }
        }

        val team = api.admins()
        assertEquals(listOf("acc-owner", "acc-fin"), team.members.map { it.accountId })
        assertTrue(team.members.first().you)
        assertEquals(1, team.owners)
        assertEquals("Money", team.roles.last().description)

        assertEquals("acc-fin", api.addAdmin("+91 90000 00082", " Priya ", AdminRole.FINANCE).accountId)
        assertEquals("""{"mobile":"9000000082","name":"Priya","role":"FINANCE"}""", bodies[1])

        assertEquals(AdminRole.SUPPORT, api.changeAdminRole("acc-fin", AdminRole.SUPPORT).role)
        assertEquals("/api/v1/admin/admins/acc-fin/role", sent[2].url.encodedPath)
        assertEquals("""{"role":"SUPPORT"}""", bodies[2])

        api.removeAdmin("acc-fin")
        assertEquals(HttpMethod.Delete, sent[3].method)
        assertEquals("/api/v1/admin/admins/acc-fin", sent[3].url.encodedPath)

        assertEquals("mobile", assertFailsWith<ApiError.Invalid> { api.addAdmin("12", "X", AdminRole.SUPPORT) }.field)
        assertEquals(4, sent.size)
    }

    @Test
    fun refusalsKeepTheServersCodeAndWords() = httpTest {
        val lastOwner = api { problem(409, "LAST_OWNER", "Make someone else an owner first") }
        val error = assertFailsWith<ApiError.Invalid> { lastOwner.changeAdminRole("acc-owner", AdminRole.SUPPORT) }
        assertEquals("LAST_OWNER", error.field)
        assertEquals("Make someone else an owner first.", error.message)

        val notAllowed = api { problem(403, "ROLE_NOT_ALLOWED", "Your role (Support) can't change this") }
        assertEquals("Your role (Support) can't change this.", assertFailsWith<ApiError.Forbidden> { notAllowed.removeAdmin("x") }.message)

        val noRole = api { problem(403, "NO_ADMIN_ROLE", "No role") }
        assertEquals(
            "Your number has no admin role. Ask an owner to give you one.",
            assertFailsWith<ApiError.Forbidden> { noRole.me() }.message,
        )
    }

    @Test
    fun aProfessionalsPapersAndPhotoAreReadSeparately() = httpTest {
        val photo = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/id-photo")) {
                respond(photo, HttpStatusCode.OK, headersOf("Content-Type", "image/png"))
            } else {
                json("""{"idPhoto":{"contentType":"image/png","size":7,"uploadedAt":"2026-12-20T04:30:00Z"},
                    "references":[{"name":"Kavya Rao","mobile":"9000000071"}],"upiId":"meena@okaxis"}""")
            }
        }

        val papers = api.partnerPapers("pro-meena")
        assertEquals("/api/v1/admin/partners/pro-meena/papers", sent[0].url.encodedPath)
        assertEquals(7, papers.idPhoto?.sizeBytes)
        assertEquals("Kavya Rao", papers.references.single().name)
        assertEquals("meena@okaxis", papers.upiId)

        assertContentEquals(photo, api.partnerIdPhoto("pro-meena"))
        assertEquals("/api/v1/admin/partners/pro-meena/papers/id-photo", sent[1].url.encodedPath)
        assertEquals("Bearer tok-admin", sent[1].headers["Authorization"])
    }

    @Test
    fun aScheduleChangeGoesWithItsReason() = httpTest {
        val api = api { json(DETAIL) }
        val schedule = WorkSchedule(
            days = setOf(DayOfWeek.TUESDAY, DayOfWeek.MONDAY),
            fromHour = 8,
            toHour = 24,
            prices = mapOf(ServiceType.CLEANING to 499),
            openToBoosts = true,
        )

        val detail = api.setPartnerSchedule("pro-asha", schedule, " They asked by phone ")

        assertEquals(HttpMethod.Put, sent.single().method)
        assertEquals("/api/v1/admin/partners/pro-asha/schedule", sent.single().url.encodedPath)
        assertEquals(
            """{"days":["MONDAY","TUESDAY"],"from":"08:00","to":"23:59","services":{"CLEANING":499.0},"openToBoosts":true,"reason":"They asked by phone"}""",
            bodies.single(),
        )
        assertEquals("pro-asha", detail.row.maidId)
        assertEquals("reason", assertFailsWith<ApiError.Invalid> { api.setPartnerSchedule("pro-asha", schedule, " ") }.field)
        assertEquals("schedule", assertFailsWith<ApiError.Invalid> { api.setPartnerSchedule("pro-asha", schedule.copy(days = emptySet()), "x") }.field)
        assertEquals(1, sent.size)
    }

    private companion object {
        const val OWNER = """{"accountId":"acc-owner","mobile":"9000000099","name":"Operations","role":"OWNER","roleLabel":"Owner",
            "since":"2026-12-01T00:00:00Z","you":true}"""
        const val FINANCE = """{"accountId":"acc-fin","mobile":"9000000082","name":"Priya","role":"FINANCE","roleLabel":"Finance",
            "since":"2026-12-02T00:00:00Z","you":false}"""
        const val DETAIL = """{"summary":{"maidId":"pro-asha","name":"Asha Kumari","locality":"Indiranagar","skills":["CLEANING"],
            "status":"APPROVED"},"profile":{"id":"pro-asha","name":"Asha Kumari","locality":"Indiranagar","skills":["CLEANING"],
            "serviceRates":{"CLEANING":499},"rating":4.8,"availability":[{"type":"WEEKLY","days":["MONDAY","TUESDAY"],
            "from":"08:00","to":"23:59"}],"openToBoosts":true},"jobs":[]}"""
    }
}
