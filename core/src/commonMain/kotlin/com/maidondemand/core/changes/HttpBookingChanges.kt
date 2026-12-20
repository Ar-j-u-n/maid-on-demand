package com.maidondemand.core.changes

import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.identifyDevice
import com.maidondemand.core.device.DeviceAttestation
import com.maidondemand.core.device.SensitiveAction
import com.maidondemand.core.device.sensitive
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.http.BookingDto
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.http.ProblemDto
import com.maidondemand.core.http.defaultHttpEngine
import com.maidondemand.core.http.paise
import com.maidondemand.core.http.parseInstant
import com.maidondemand.core.http.sentence
import com.maidondemand.core.http.toBooking
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.store.SlotDay
import com.maidondemand.core.model.LocationReading
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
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
 * [BookingChangesApi] and [VisitChangesApi] over HTTP (`/api/v1/bookings/{id}/changes`, `.../tracking`,
 * `/api/v1/me/live-visit` and friends). The customer
 * app and the partner app each build one with their own token; the server lets only the booking's customer, its
 * professional and admins in, and leaves the customer's options out of what a professional sees.
 *
 * Payments use simulated instruments only ([HttpMaidApi.DEMO_UPI_ID], [HttpMaidApi.DEMO_CARD_TOKEN]).
 *
 * @param network the customer app's simulated network, so the developer menu's failures apply here too
 */
class HttpBookingChanges(
    private val baseUrl: () -> String,
    private val token: () -> String?,
    engine: HttpClientEngine = defaultHttpEngine(),
    private val network: SimulatedNetwork? = null,
    private val requestTimeout: Duration = 8.seconds,
    private val onSessionEnded: () -> Unit = {},
    /** What every request says about the app and the phone ([DeviceContext]); null: nothing (tests). */
    device: DeviceContext? = null,
    /** Asked for the phone's proof on sensitive calls ([SensitiveAction]). */
    attestation: DeviceAttestation = DeviceAttestation.NONE,
) : BookingChangesApi, VisitChangesApi {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

    private val client = HttpClient(engine) {
        identifyDevice(device, attestation)
        expectSuccess = false
        install(ContentNegotiation) {
            json(json)
            json(json, ContentType("application", "problem+json"))
        }
        install(HttpTimeout) { requestTimeoutMillis = requestTimeout.inWholeMilliseconds }
        // Read per request: sign-in and sign-out apply at once.
        defaultRequest { token()?.let { header(HttpMaidApi.AUTHORIZATION, "Bearer $it") } }
    }

    override suspend fun changes(bookingId: String): BookingChanges =
        call<ChangesDto> { get(url("/bookings/$bookingId/changes")) }.toChanges()

    // ---- The customer ---------------------------------------------------------------------------------------------

    override suspend fun rescheduleTimes(bookingId: String, visitId: String): ChangeTimes =
        call<TimesDto> { get(url("/bookings/$bookingId/occurrences/$visitId/reschedule/times")) }.toTimes()

    override suspend fun rescheduleQuote(bookingId: String, visitId: String, start: String): RescheduleQuote =
        call<QuoteDto> {
            get(url("/bookings/$bookingId/occurrences/$visitId/reschedule/quote")) { parameter("start", start) }
        }.toQuote()

    override suspend fun reschedule(bookingId: String, visitId: String, start: String, method: PaymentMethod?,
                                    key: String): Booking {
        val moved: BookingDto = call {
            post(url("/bookings/$bookingId/occurrences/$visitId/reschedule")) {
                header(HttpMaidApi.IDEMPOTENCY_KEY, key)
                jsonBody(RescheduleDto(start, method?.name, method?.let(::instrument)))
            }
        }
        return moved.toBooking() ?: throw ApiError.Server(502)
    }

    override suspend fun requestExtension(bookingId: String, visitId: String, minutes: Int, method: PaymentMethod,
                                          key: String): BookingChanges =
        call<ChangesDto> {
            post(url("/bookings/$bookingId/occurrences/$visitId/extensions")) {
                header(HttpMaidApi.IDEMPOTENCY_KEY, key)
                jsonBody(ExtensionDto(minutes, method.name, instrument(method)))
            }
        }.toChanges()

    override suspend fun recoveryTimes(bookingId: String): ChangeTimes =
        call<TimesDto> { get(url("/bookings/$bookingId/recovery/times")) }.toTimes()

    override suspend fun chooseRecovery(bookingId: String, choice: RecoveryChoice, start: String?): BookingChanges =
        call<ChangesDto> {
            post(url("/bookings/$bookingId/recovery")) { jsonBody(RecoveryDto(choice.name, start)) }
        }.toChanges()

    override suspend fun liveVisit(): LiveVisit? =
        call<LiveVisitResponseDto> { get(url("/me/live-visit")) }.visit?.toLiveVisit()

    override suspend fun tracking(bookingId: String, visitId: String?): VisitTracking =
        call<TrackingDto> {
            get(url("/bookings/$bookingId/tracking")) { visitId?.let { parameter("occurrenceId", it) } }
        }.toTracking()

    // ---- The professional -----------------------------------------------------------------------------------------

    override suspend fun onTheWay(bookingId: String, visitId: String, at: LocationReading?): BookingChanges =
        call<ChangesDto> {
            post(url("/bookings/$bookingId/occurrences/$visitId/on-the-way")) { at?.let { jsonBody(it.toDto()) } }
        }.toChanges()

    override suspend fun arrived(bookingId: String, visitId: String, at: LocationReading?): BookingChanges =
        call<ChangesDto> {
            post(url("/bookings/$bookingId/occurrences/$visitId/arrived")) {
                sensitive(SensitiveAction.PARTNER_ARRIVED)
                at?.let { jsonBody(it.toDto()) }
            }
        }.toChanges()

    override suspend fun sendLocation(bookingId: String, visitId: String, lat: Double, lng: Double,
                                      accuracyMeters: Double?, mocked: Boolean) =
        call<Unit> {
            post(url("/bookings/$bookingId/occurrences/$visitId/location")) {
                jsonBody(LocationDto(lat, lng, accuracyMeters, mocked))
            }
        }

    override suspend fun acceptExtension(bookingId: String, extensionId: String): BookingChanges =
        call<ChangesDto> { post(url("/bookings/$bookingId/extensions/$extensionId/acceptance")) }.toChanges()

    override suspend fun declineExtension(bookingId: String, extensionId: String): BookingChanges =
        call<ChangesDto> { post(url("/bookings/$bookingId/extensions/$extensionId/decline")) }.toChanges()

    // ---- Plumbing -------------------------------------------------------------------------------------------------

    private fun url(path: String) = baseUrl().trimEnd('/') + "/api/v1" + path

    private fun instrument(method: PaymentMethod): Map<String, String> = when (method) {
        PaymentMethod.UPI -> mapOf("vpa" to HttpMaidApi.DEMO_UPI_ID)
        PaymentMethod.CARD -> mapOf("cardToken" to HttpMaidApi.DEMO_CARD_TOKEN)
        PaymentMethod.BALANCE -> emptyMap()
    }

    private inline fun <reified T> HttpRequestBuilder.jsonBody(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend inline fun <reified T> call(crossinline perform: suspend HttpClient.() -> HttpResponse): T = try {
        withTimeout(requestTimeout) {
            val work: suspend () -> T = { exchange(perform) }
            network?.call(work) ?: work()
        }
    } catch (e: TimeoutCancellationException) {
        throw ApiError.Timeout()
    }

    private suspend inline fun <reified T> exchange(crossinline perform: suspend HttpClient.() -> HttpResponse): T {
        val response = try {
            client.perform()
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpRequestTimeoutException) {
            throw ApiError.Timeout()
        } catch (e: SocketTimeoutException) {
            throw ApiError.Timeout()
        } catch (e: Exception) {
            throw ApiError.Unreachable(baseUrl())
        }
        if (!response.status.isSuccess()) throw problem(response)
        return try {
            response.body<T>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiError.Server(502)
        }
    }

    private suspend fun problem(response: HttpResponse): ApiError {
        val status = response.status.value
        val body = runCatching { response.body<ProblemDto>() }.getOrNull() ?: ProblemDto()
        val fields = body.errors.orEmpty()
        if (status == 401) onSessionEnded()
        return ChangeErrors.map(status, body.code, body.detail, fields, body.retryAfterSeconds)
    }
}

/** The server's status and problem code as the apps' [ApiError]s. Decided by status and code, never by wording. */
internal object ChangeErrors {
    fun map(status: Int, code: String?, detail: String?, fields: Map<String, String> = emptyMap(),
            retryAfterSeconds: Long? = null): ApiError {
        val message = detail?.takeIf { it.isNotBlank() }?.let(::sentence) ?: "The request was refused (error $status)."
        return when (status) {
            400 -> fields.entries.firstOrNull()?.let { (field, text) -> ApiError.Invalid(field, text, fields) }
                ?: ApiError.Invalid("request", message)
            401 -> ApiError.Unauthorized()
            // Someone else's booking: "not found", revealing nothing.
            403 -> if (code == "NOT_YOURS") ApiError.NotFound("Booking") else ApiError.Forbidden(message)
            404 -> ApiError.NotFound("Booking")
            409 -> when (code) {
                // The time was taken, or nobody can come then: pick another.
                "SLOT_TAKEN", "NO_PROFESSIONAL", "SLOT_UNAVAILABLE" -> ApiError.SlotUnavailable()
                "PAYMENT_DECLINED" -> ApiError.PaymentDeclined(message)
                "IDEMPOTENCY_IN_PROGRESS" -> ApiError.Server(409)
                "IDEMPOTENCY_CONFLICT" -> ApiError.IdempotencyMismatch()
                // RESCHEDULE_CLOSED, RESCHEDULE_LIMIT, VISIT_STARTED, TOO_EARLY, EXTENSION_*, RECOVERY_SETTLED,
                // NOT_ON_THE_WAY and the rest: definite refusals, in the server's words.
                else -> ApiError.Invalid(code?.lowercase() ?: "change", message)
            }
            429 -> ApiError.RateLimited(retryAfterSeconds ?: 30, message)
            else -> ApiError.Server(status)
        }
    }
}

// ---- What travels ---------------------------------------------------------------------------------------------------

@Serializable
internal data class RescheduleDto(val start: String, val method: String? = null, val details: Map<String, String>? = null)

@Serializable
internal data class ExtensionDto(val minutes: Int, val method: String, val details: Map<String, String>)

@Serializable
internal data class RecoveryDto(val choice: String, val start: String? = null)

@Serializable
internal data class ChangesDto(
    val progress: List<ProgressDto> = emptyList(),
    val reschedule: RescheduleStateDto? = null,
    val extension: ExtensionStateDto? = null,
    val recovery: RecoveryStateDto? = null,
) {
    fun toChanges() = BookingChanges(
        progress = progress.mapNotNull { it.toProgress() },
        reschedule = reschedule?.let {
            RescheduleState(it.occurrenceId, it.allowed, it.reason, it.deadline?.let(::parseInstant), it.moved)
        },
        extension = extension?.let { e ->
            ExtensionState(e.occurrenceId, e.allowed, e.reason,
                e.options.map { ExtensionOption(it.minutes, paise(it.amount), it.label) },
                e.latest?.toRequest())
        },
        recovery = recovery?.toRecovery(),
    )
}

@Serializable
internal data class ProgressDto(
    val occurrenceId: String,
    val step: String,
    val label: String = "",
    val onTheWayAt: String? = null,
    val arrivedAt: String? = null,
) {
    fun toProgress(): VisitProgress? {
        val known = ProgressStep.entries.firstOrNull { it.name == step } ?: return null
        return VisitProgress(occurrenceId, known, label, onTheWayAt?.let(::parseInstant), arrivedAt?.let(::parseInstant))
    }
}

@Serializable
internal data class RescheduleStateDto(
    val occurrenceId: String,
    val allowed: Boolean = false,
    val reason: String? = null,
    val deadline: String? = null,
    val moved: Int = 0,
)

@Serializable
internal data class OptionDto(val minutes: Int, val amount: Double, val label: String = "")

@Serializable
internal data class RequestDto(
    val id: String,
    val minutes: Int,
    val amount: Double,
    val status: String,
    val requestedAt: String? = null,
    val label: String = "",
) {
    fun toRequest(): ExtensionRequest? {
        val known = ExtensionStatus.entries.firstOrNull { it.name == status } ?: return null
        return ExtensionRequest(id, minutes, paise(amount), known, requestedAt?.let(::parseInstant), label)
    }
}

@Serializable
internal data class ExtensionStateDto(
    val occurrenceId: String,
    val allowed: Boolean = false,
    val reason: String? = null,
    val options: List<OptionDto> = emptyList(),
    val latest: RequestDto? = null,
)

@Serializable
internal data class ChoiceDto(val choice: String, val title: String = "", val detail: String = "")

@Serializable
internal data class RecoveryStateDto(
    val id: String,
    val title: String = "",
    val message: String = "",
    val amount: Double = 0.0,
    val chooseBy: String? = null,
    val choices: List<ChoiceDto> = emptyList(),
    val chosen: String? = null,
    val newBookingId: String? = null,
) {
    fun toRecovery() = RecoveryState(
        id = id,
        title = title,
        message = message,
        amountPaise = paise(amount),
        chooseBy = chooseBy?.let(::parseInstant),
        choices = choices.mapNotNull { c ->
            RecoveryChoice.entries.firstOrNull { it.name == c.choice }?.let { RecoveryOption(it, c.title, c.detail) }
        },
        chosen = chosen?.let { name -> RecoveryChoice.entries.firstOrNull { it.name == name } },
        newBookingId = newBookingId,
    )
}

@Serializable
internal data class TimesDto(val days: List<SlotDay> = emptyList(), val note: String? = null) {
    fun toTimes() = ChangeTimes(days, note)
}

@Serializable
internal data class QuoteDto(
    val start: String,
    val `when`: String = "",
    val price: Double = 0.0,
    val difference: Double = 0.0,
    val differenceLabel: String = "",
    val payNeeded: Boolean = false,
    val sameProfessional: Boolean = true,
    val note: String? = null,
) {
    fun toQuote() = RescheduleQuote(start, `when`, paise(price), paise(difference), differenceLabel, payNeeded,
        sameProfessional, note)
}

@Serializable
internal data class LocationDto(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Double? = null,
    val mocked: Boolean = false,
)

private fun LocationReading.toDto() = LocationDto(lat, lng, accuracyMeters, mocked)

@Serializable
internal data class PointDto(val lat: Double, val lng: Double)

@Serializable
internal data class LivePointDto(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Double? = null,
    val recordedAt: String? = null,
) {
    fun toPoint() = LivePoint(LatLng(lat, lng), accuracyMeters, recordedAt?.let(::parseInstant))
}

@Serializable
internal data class ProfessionalDto(val name: String? = null)

@Serializable
internal data class JourneyStepDto(
    val key: String,
    val label: String = "",
    val done: Boolean = false,
    val current: Boolean = false,
    val at: String? = null,
) {
    fun toStep(): JourneyStep? {
        val known = JourneyKey.entries.firstOrNull { it.name == key } ?: return null
        return JourneyStep(known, label, done, current, at?.let(::parseInstant))
    }
}

/** A step this app doesn't know yet (a newer server) reads as [TrackingStep.WAITING]: the words still show. */
private fun trackingStep(name: String) = TrackingStep.entries.firstOrNull { it.name == name } ?: TrackingStep.WAITING

@Serializable
internal data class TrackingDto(
    val bookingId: String,
    val occurrenceId: String,
    val step: String,
    val title: String = "",
    val subtitle: String = "",
    val steps: List<JourneyStepDto> = emptyList(),
    val home: PointDto? = null,
    val professional: ProfessionalDto? = null,
    val location: LivePointDto? = null,
    val live: Boolean = false,
    val distanceKm: Double? = null,
    val etaMinutes: Int? = null,
    val refreshSeconds: Int = 10,
) {
    fun toTracking() = VisitTracking(
        bookingId = bookingId,
        visitId = occurrenceId,
        step = trackingStep(step),
        title = title,
        subtitle = subtitle,
        steps = steps.mapNotNull { it.toStep() },
        home = home?.let { LatLng(it.lat, it.lng) },
        professionalName = professional?.name,
        location = location?.toPoint(),
        live = live && location != null,
        distanceKm = distanceKm,
        etaMinutes = etaMinutes,
        refreshSeconds = refreshSeconds,
    )
}

@Serializable
internal data class LiveVisitDto(
    val bookingId: String,
    val occurrenceId: String,
    val step: String,
    val title: String = "",
    val subtitle: String = "",
    val professional: ProfessionalDto? = null,
    val startCode: String? = null,
    val start: String? = null,
    val more: Int = 0,
    val refreshSeconds: Int = 10,
) {
    fun toLiveVisit() = LiveVisit(bookingId, occurrenceId, trackingStep(step), title, subtitle, professional?.name,
        startCode, start?.let(::parseInstant), more, refreshSeconds)
}

@Serializable
internal data class LiveVisitResponseDto(val visit: LiveVisitDto? = null)
