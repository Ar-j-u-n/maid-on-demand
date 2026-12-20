package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.partner.HttpPartnerApi
import com.maidondemand.core.partner.IdPhotos
import com.maidondemand.core.partner.MAX_ID_PHOTO_BYTES
import com.maidondemand.core.partner.PartnerReference
import com.maidondemand.core.partner.UpiIds
import com.maidondemand.core.partner.referencesProblem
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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

/** The partner client's review papers and UPI ID against canned answers (shapes from the server's PartnerPapersApiTest). */
class PartnerPapersClientTest {

    private val sent = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<ByteArray>()

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = HttpPartnerApi(
        baseUrl = { "http://server.test:8080/" },
        token = { "tok-meena" },
        engine = MockEngine { request ->
            sent += request
            bodies += (request.body as? OutgoingContent.ByteArrayContent)?.bytes() ?: ByteArray(0)
            handler(request)
        },
    )

    private fun httpTest(block: suspend () -> Unit) = runTest { withContext(Dispatchers.Default) { block() } }

    private fun MockRequestHandleScope.json(body: String) = respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))

    private fun MockRequestHandleScope.problem(status: Int, body: String) =
        respond(body, HttpStatusCode.fromValue(status), headersOf("Content-Type", "application/problem+json"))

    @Test
    fun papersAreReadWithThePhotosDetailsButNeverThePhoto() = httpTest {
        val papers = api { json(PAPERS) }.papers()

        assertEquals("/api/v1/partners/me/papers", sent.single().url.encodedPath)
        assertEquals("Bearer tok-meena", sent.single().headers["Authorization"])
        assertEquals("image/png", papers.idPhoto?.contentType)
        assertEquals(2048, papers.idPhoto?.sizeBytes)
        assertEquals(listOf(PartnerReference("Kavya Rao", "9000000071")), papers.references)
        assertTrue(papers.canChange)
        assertTrue(papers.complete)
    }

    @Test
    fun anIdPhotoIsSentAsItsOwnBytesWithTheTypeItsContentShows() = httpTest {
        val photo = PNG + ByteArray(200)
        val papers = api { json(PAPERS) }.uploadIdPhoto(photo, "image/jpeg")

        val request = sent.single()
        assertEquals(HttpMethod.Put, request.method)
        assertEquals("/api/v1/partners/me/papers/id-photo", request.url.encodedPath)
        assertEquals("image/png", request.body.contentType.toString())
        assertContentEquals(photo, bodies.single())
        assertEquals("image/png", papers.idPhoto?.contentType)
    }

    @Test
    fun aFileThatIsNotAJpegOrPngOrTooBigIsRefusedBeforeSending() = httpTest {
        val api = api { json(PAPERS) }
        val gif = "GIF89a".encodeToByteArray() + ByteArray(200)

        assertEquals("photo", assertFailsWith<ApiError.Invalid> { api.uploadIdPhoto(gif, "image/png") }.field)
        assertEquals("photo", assertFailsWith<ApiError.Invalid> { api.uploadIdPhoto(ByteArray(0), "image/png") }.field)
        val huge = PNG + ByteArray(MAX_ID_PHOTO_BYTES.toInt())
        assertEquals("Choose a photo under 5 MB.", assertFailsWith<ApiError.Invalid> { api.uploadIdPhoto(huge, "image/png") }.message)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun referencesAreSentCleanedAndAFieldRefusalComesBackOnItsField() = httpTest {
        val ok = api { json(PAPERS) }
        ok.setReferences(listOf(PartnerReference(" Kavya Rao ", "+91 90000 00071")))
        assertEquals("""{"references":[{"name":"Kavya Rao","mobile":"9000000071"}]}""", bodies.single().decodeToString())

        val refused = api {
            problem(400, """{"title":"Bad","status":400,"detail":"references: Give two different people as references",
                "errors":{"references":"Give two different people as references"}}""")
        }
        val error = assertFailsWith<ApiError.Invalid> { refused.setReferences(listOf(PartnerReference("Ravi K", "9000000072"))) }
        assertEquals("references", error.field)
        assertEquals("Give two different people as references.", error.message)
    }

    @Test
    fun onceReviewedThePapersAreLocked() = httpTest {
        val api = api { problem(409, """{"title":"Locked","status":409,"detail":"x","code":"PAPERS_LOCKED"}""") }
        val error = assertFailsWith<ApiError.Invalid> { api.setReferences(emptyList()) }
        assertEquals("papers", error.field)
    }

    @Test
    fun theUpiIdIsReadAndSetCleanedUp() = httpTest {
        val api = api { request -> json(if (request.method == HttpMethod.Get) """{"upiId":null}""" else """{"upiId":"asha.k@okbank"}""") }

        assertNull(api.upiId("pro-asha"))
        assertEquals("asha.k@okbank", api.setUpiId("pro-asha", " Asha.K@OKBank "))
        assertEquals("/api/v1/partners/pro-asha/upi", sent.last().url.encodedPath)
        assertEquals("""{"upiId":"asha.k@okbank"}""", bodies.last().decodeToString())
        assertEquals("upiId", assertFailsWith<ApiError.Invalid> { api.setUpiId("pro-asha", "not a upi") }.field)
        assertEquals(2, sent.size)
    }

    @Test
    fun withdrawingWithoutAUpiIdSaysToAddOne() = httpTest {
        val api = api {
            problem(409, """{"title":"No UPI","status":409,"detail":"Add your UPI ID before withdrawing","code":"UPI_ID_MISSING"}""")
        }
        val error = assertFailsWith<ApiError.Invalid> { api.withdraw("pro-asha", 10_000, "key-1") }
        assertEquals("upiId", error.field)
        assertEquals("Add your UPI ID before withdrawing: payouts go to it.", error.message)
    }

    @Test
    fun theStatementSaysWherePayoutsGo() = httpTest {
        val statement = api {
            json("""{"earned":100,"paidOut":0,"available":100,"minimum":100,"commissionPercent":20,"lines":[],"payTo":"asha.k@okbank"}""")
        }.statement("pro-asha")
        assertEquals("asha.k@okbank", statement.payTo)
    }

    @Test
    fun theChecksMatchTheServers() {
        assertEquals("image/jpeg", IdPhotos.typeOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0)))
        assertEquals("image/png", IdPhotos.typeOf(PNG))
        assertNull(IdPhotos.typeOf("%PDF-1.7".encodeToByteArray()))

        assertNull(UpiIds.problem("asha.k@okbank"))
        assertNull(UpiIds.problem(" Ravi-99@YBL "))
        listOf("", "asha", "@okbank", "asha@", "a@okbank", "asha@ok bank", "asha@1bank").forEach {
            assertEquals("Enter a UPI ID like name@bank.", UpiIds.problem(it), it)
        }

        val kavya = PartnerReference("Kavya Rao", "9000000071")
        assertNull(referencesProblem(listOf(kavya), ownMobile = "9000000001"))
        assertEquals("Give each reference's full name, 2 to 60 letters.", referencesProblem(listOf(kavya.copy(name = "K9")), null))
        assertEquals("Give each reference's 10-digit mobile number.", referencesProblem(listOf(kavya.copy(mobile = "123")), null))
        assertEquals("Give two different people as references.", referencesProblem(listOf(kavya, kavya.copy(name = "Kavya R")), null))
        assertEquals("Add at most 2 references.", referencesProblem(listOf(kavya, kavya, kavya), null))
        assertEquals(
            "A reference has to be someone else, not your own number.",
            referencesProblem(listOf(kavya), ownMobile = "+91 90000 00071"),
        )
    }

    private companion object {
        val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        const val PAPERS = """{"idPhoto":{"contentType":"image/png","size":2048,"uploadedAt":"2026-12-20T04:30:00Z"},
            "references":[{"name":"Kavya Rao","mobile":"9000000071"}],"canChange":true,"maxReferences":2}"""
    }
}
