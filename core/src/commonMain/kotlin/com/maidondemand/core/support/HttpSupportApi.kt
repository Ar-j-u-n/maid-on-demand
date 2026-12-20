package com.maidondemand.core.support

import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.identifyDevice
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.http.ProblemDto
import com.maidondemand.core.http.defaultHttpEngine
import com.maidondemand.core.http.paise
import com.maidondemand.core.http.parseInstant
import com.maidondemand.core.http.sentence
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.simulation.SimulatedNetwork
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * [SupportApi] over HTTP. Goes through the same [SimulatedNetwork] as the rest of the app when one is given, so the
 * developer menu's offline switch and lost answers apply here too.
 *
 * @param baseUrl read on every call
 * @param token the signed-in customer's token, read per call
 */
class HttpSupportApi(
    private val baseUrl: () -> String,
    private val network: SimulatedNetwork? = null,
    engine: HttpClientEngine = defaultHttpEngine(),
    private val requestTimeout: Duration = 7.seconds,
    private val token: () -> String? = { null },
    /** What every request says about the app and the phone ([DeviceContext]); null: nothing (tests). */
    device: DeviceContext? = null,
) : SupportApi {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true; explicitNulls = false }

    private val client = HttpClient(engine) {
        identifyDevice(device)
        expectSuccess = false
        install(ContentNegotiation) {
            json(json)
            json(json, ContentType("application", "problem+json"))
        }
        install(HttpTimeout) {
            requestTimeoutMillis = requestTimeout.inWholeMilliseconds
            connectTimeoutMillis = 4_000
        }
    }

    private val authorised by lazy {
        client.config { defaultRequest { token()?.let { header("Authorization", "Bearer $it") } } }
    }

    override suspend fun help(): List<HelpTopic> = send {
        call<HelpDto> { get(url("/api/v1/help")) }.topics.map { t ->
            HelpTopic(t.id, t.title, t.questions.map { HelpQuestion(it.question, it.answer) })
        }
    }

    override suspend fun mine(): MySupport = send {
        val dto: MineDto = call { get(url("/api/v1/support")) }
        MySupport(
            cases = dto.cases.mapNotNull { it.toCase() },
            refunds = dto.refunds.mapNotNull { it.toLine() },
            recent = dto.recent.mapNotNull { it.toVisit() },
            policy = dto.policy.toPolicy(),
            instantRefunds = dto.instantRefunds,
        )
    }

    override suspend fun forBooking(bookingId: String): BookingSupport = send {
        val dto: BookingSupportDto = call { get(url("/api/v1/bookings/$bookingId/support")) }
        BookingSupport(
            cases = dto.cases.mapNotNull { it.toCase() },
            visits = dto.visits.mapNotNull { it.toVisit() },
            instantRefunds = dto.instantRefunds,
            policy = dto.policy.toPolicy(),
        )
    }

    override suspend fun report(bookingId: String, draft: ReportDraft, idempotencyKey: String): SupportCase = send {
        val dto: CaseDto = call {
            post(url("/api/v1/bookings/$bookingId/support")) {
                header("Idempotency-Key", idempotencyKey)
                jsonBody(
                    ReportDto(
                        occurrenceId = draft.occurrenceId,
                        kind = draft.kind.name,
                        description = draft.description.trim().ifEmpty { null },
                        claimAmount = if (draft.kind == SupportKind.DAMAGE) draft.claimRupees else null,
                        refundTo = draft.refundTo.name,
                    ),
                )
            }
        }
        dto.toCase() ?: throw ApiError.Server(502)
    }

    // ---------- Internals ----------

    private fun url(path: String) = baseUrl().trimEnd('/') + path

    private inline fun <reified T> HttpRequestBuilder.jsonBody(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun <T> send(work: suspend () -> T): T = try {
        withTimeout(requestTimeout) { if (network != null) network.call(work) else work() }
    } catch (e: TimeoutCancellationException) {
        throw ApiError.Timeout()
    }

    private suspend inline fun <reified T> call(perform: HttpClient.() -> HttpResponse): T {
        val response = try {
            authorised.perform()
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpRequestTimeoutException) {
            throw ApiError.Timeout()
        } catch (e: Exception) {
            throw ApiError.Unreachable(baseUrl())
        }
        if (!response.status.isSuccess()) {
            val problem = runCatching { response.body<ProblemDto>() }.getOrNull() ?: ProblemDto()
            throw SupportErrors.map(response.status.value, problem)
        }
        return try {
            response.body<T>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiError.Server(502)
        }
    }
}

/** The server's refusals as [ApiError]s. Its sentences are written for customers and shown as they are. */
internal object SupportErrors {
    fun map(status: Int, problem: ProblemDto): ApiError {
        val message = problem.detail?.takeIf { it.isNotBlank() } ?: "The request was refused (error $status)."
        val fields = problem.errors.orEmpty()
        return when {
            status == 400 && fields.isNotEmpty() -> fields.entries.first().let { (field, text) ->
                ApiError.Invalid(field, sentence(text), fields.mapValues { sentence(it.value) })
            }
            status == 400 -> ApiError.Invalid("report", sentence(message))
            status == 401 -> ApiError.Unauthorized()
            status == 403 && problem.code == "NOT_YOURS" -> ApiError.NotFound("Booking")
            status == 403 -> ApiError.Forbidden(sentence(message))
            status == 404 -> ApiError.NotFound("Booking")
            status == 409 && problem.code == "IDEMPOTENCY_CONFLICT" -> ApiError.IdempotencyMismatch()
            status == 409 && problem.code == "IDEMPOTENCY_IN_PROGRESS" -> ApiError.Server(409)
            status == 409 -> ApiError.Invalid("report", sentence(message))
            status == 429 -> ApiError.RateLimited(problem.retryAfterSeconds ?: 30, sentence(message))
            else -> ApiError.Server(status)
        }
    }
}

// ---------- On the wire ----------

@Serializable
internal data class HelpDto(val topics: List<TopicDto> = emptyList())

@Serializable
internal data class TopicDto(val id: String, val title: String, val questions: List<QuestionDto> = emptyList())

@Serializable
internal data class QuestionDto(val question: String, val answer: String)

@Serializable
internal data class ResolutionDto(
    val outcome: String,
    val amount: Double = 0.0,
    val refundTo: String? = null,
    val note: String? = null,
    val resolvedAt: String,
    val automatic: Boolean = false,
)

@Serializable
internal data class CaseDto(
    val id: String,
    val bookingId: String,
    val occurrenceId: String,
    val title: String = "",
    val visitStart: String? = null,
    val kind: String,
    val status: String,
    val description: String = "",
    val claimAmount: Double? = null,
    val refundTo: String? = null,
    val openedAt: String,
    val resolution: ResolutionDto? = null,
)

@Serializable
internal data class VisitDto(
    val bookingId: String,
    val occurrenceId: String,
    val title: String = "",
    val start: String,
    val options: List<String> = emptyList(),
)

@Serializable
internal data class RefundDto(
    val bookingId: String,
    val title: String = "",
    val amount: Double,
    val to: String,
    val method: String? = null,
    val at: String,
    val expectedBy: String,
    val arrived: Boolean,
    val reason: String,
    val kind: String? = null,
)

@Serializable
internal data class PolicyDto(val reportHours: Int = 24, val damageCover: Double = 0.0, val refundDays: Int = 7)

@Serializable
internal data class MineDto(
    val cases: List<CaseDto> = emptyList(),
    val refunds: List<RefundDto> = emptyList(),
    val recent: List<VisitDto> = emptyList(),
    val policy: PolicyDto = PolicyDto(),
    val instantRefunds: Boolean = true,
)

@Serializable
internal data class BookingSupportDto(
    val cases: List<CaseDto> = emptyList(),
    val visits: List<VisitDto> = emptyList(),
    val instantRefunds: Boolean = true,
    val policy: PolicyDto = PolicyDto(),
)

@Serializable
internal data class ReportDto(
    val occurrenceId: String? = null,
    val kind: String,
    val description: String? = null,
    val claimAmount: Int? = null,
    val refundTo: String,
)

private inline fun <reified E : Enum<E>> enumOf(name: String?): E? = name?.let { n -> enumValues<E>().firstOrNull { it.name == n } }

/** An unknown kind or status (a newer server) leaves the report out rather than show it wrongly. */
internal fun CaseDto.toCase(): SupportCase? = SupportCase(
    id = id,
    bookingId = bookingId,
    occurrenceId = occurrenceId,
    title = title,
    visitStart = visitStart?.let(::parseInstant),
    kind = enumOf<SupportKind>(kind) ?: return null,
    status = enumOf<CaseStatus>(status) ?: return null,
    description = description,
    claimPaise = claimAmount?.let(::paise),
    refundTo = enumOf<RefundTo>(refundTo) ?: RefundTo.ORIGINAL,
    openedAt = parseInstant(openedAt) ?: return null,
    resolution = resolution?.let { r ->
        CaseResolution(
            outcome = enumOf<CaseOutcome>(r.outcome) ?: return null,
            amountPaise = paise(r.amount),
            refundTo = enumOf<RefundTo>(r.refundTo),
            note = r.note?.takeIf { it.isNotBlank() },
            resolvedAt = parseInstant(r.resolvedAt) ?: return null,
            automatic = r.automatic,
        )
    },
)

internal fun VisitDto.toVisit(): ReportableVisit? {
    val kinds = options.mapNotNull { enumOf<SupportKind>(it) }
    if (kinds.isEmpty()) return null
    return ReportableVisit(bookingId, occurrenceId, title, parseInstant(start) ?: return null, kinds)
}

internal fun RefundDto.toLine(): RefundLine? = RefundLine(
    bookingId = bookingId,
    title = title,
    amountPaise = paise(amount),
    to = enumOf<RefundTo>(to) ?: return null,
    method = enumOf<PaymentMethod>(method),
    at = parseInstant(at) ?: return null,
    expectedBy = parseInstant(expectedBy) ?: return null,
    arrived = arrived,
    reason = enumOf<RefundReason>(reason) ?: return null,
    kind = enumOf<SupportKind>(kind),
)

internal fun PolicyDto.toPolicy() = SupportPolicy(reportHours, paise(damageCover), refundDays)
