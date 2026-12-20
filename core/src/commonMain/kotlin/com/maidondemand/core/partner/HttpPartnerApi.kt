package com.maidondemand.core.partner

import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.identifyDevice
import com.maidondemand.core.device.DeviceAttestation
import com.maidondemand.core.device.SensitiveAction
import com.maidondemand.core.device.sensitive
import com.maidondemand.core.release.AppRelease
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.ReleaseApi
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.http.CodeRequestDto
import com.maidondemand.core.http.CodeResponseDto
import com.maidondemand.core.http.SignedInDto
import com.maidondemand.core.http.VerifyDto
import com.maidondemand.core.http.parseInstant
import com.maidondemand.core.http.sentence
import com.maidondemand.core.http.BookingDto
import com.maidondemand.core.http.MaidDto
import com.maidondemand.core.http.ProblemDto
import com.maidondemand.core.http.defaultHttpEngine
import com.maidondemand.core.http.serviceOf
import com.maidondemand.core.http.toProfessional
import com.maidondemand.core.http.DeletionDto
import com.maidondemand.core.http.paise
import com.maidondemand.core.http.toCheck
import com.maidondemand.core.model.DELETE_CONFIRM_WORD
import com.maidondemand.core.model.DeletionCheck
import io.ktor.client.request.parameter
import io.ktor.client.request.delete
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.http.VisitPhotosDto
import com.maidondemand.core.http.toPhotos
import com.maidondemand.core.input.Validation
import com.maidondemand.core.store.LatLng
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * [PartnerApi] over HTTP against the maid-booking service. The partner app has no built-in backend:
 * jobs exist only because customers booked them on the server.
 *
 * Sign-in is by SMS code; the token then goes on every call as `Authorization: Bearer`, and the server
 * only lets a professional see and act on their own jobs and schedule.
 *
 * @param baseUrl read on every call, so a changed address applies at once
 * @param token the signed-in professional's token, read per call
 * @param onSessionEnded called when the server answers 401: the session was ended elsewhere
 */
class HttpPartnerApi(
    private val baseUrl: () -> String,
    engine: HttpClientEngine = defaultHttpEngine(),
    private val requestTimeout: Duration = 8.seconds,
    private val token: () -> String? = { null },
    private val onSessionEnded: () -> Unit = {},
    /** What every request says about the app and the phone ([DeviceContext]); null: nothing (tests). */
    device: DeviceContext? = null,
    /** Asked for the phone's proof on sensitive calls ([SensitiveAction]). */
    attestation: DeviceAttestation = DeviceAttestation.NONE,
) : PartnerApi, HouseholdRatingApi, ReleaseApi {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

    private val client = HttpClient(engine) {
        identifyDevice(device, attestation)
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

    override suspend fun requestCode(mobile: String): CodeChallenge = send {
        val normalized = Validation.normalizeMobile(mobile)
            ?: throw ApiError.Invalid("mobile", "Enter a valid 10-digit Indian mobile number.")
        val sent: CodeResponseDto =
            call(auth = true) { post(url("/api/v1/auth/code")) { jsonBody(CodeRequestDto("PARTNER", normalized)) } }
        CodeChallenge(sent.challengeId, normalized, parseInstant(sent.resendAt) ?: throw ApiError.Server(502))
    }

    override suspend fun verifyCode(challenge: CodeChallenge, code: String): PartnerSignIn = send {
        val signedIn: SignedInDto = call(auth = true) {
            post(url("/api/v1/auth/verify")) {
                sensitive(SensitiveAction.PARTNER_SIGN_IN)
                jsonBody(VerifyDto(challenge.id, code.trim()))
            }
        }
        val mobile = signedIn.account.mobile ?: challenge.mobile
        // A number that has only just signed up has no profile yet; it applies next.
        val session = signedIn.account.professional?.toSession()?.let { it.copy(mobile = it.mobile.ifEmpty { mobile }) }
        PartnerSignIn(signedIn.token, mobile, session)
    }

    override suspend fun signOut(token: String) {
        runCatching {
            withTimeout(requestTimeout) {
                client.post(url("/api/v1/auth/sign-out")) { header("Authorization", "Bearer $token") }
            }
        }
    }

    /** Their own view (`/partners/me`): the public `/maids/{id}` leaves out their number and boost choice. */
    override suspend fun profile(maidId: String): PartnerSession = send {
        val home = call<PartnerHomeDto> { get(url("/api/v1/partners/me")) }
        val session = home.professional?.toSession() ?: throw ApiError.NotFound("Professional")
        session.copy(mobile = session.mobile.ifEmpty { home.mobile.orEmpty() })
    }

    override suspend fun jobs(maidId: String): List<Job> = send {
        call<List<JobDto>> { get(url("/api/v1/partners/$maidId/jobs")) }.mapNotNull { it.toJob(::url) }.sortedBy { it.start }
    }

    override suspend fun accept(bookingId: String) = send {
        call<BookingDto> { post(url("/api/v1/bookings/$bookingId/acceptance")) }
        Unit
    }

    override suspend fun decline(bookingId: String): Handover = send {
        call<HandoverDto> { post(url("/api/v1/bookings/$bookingId/decline")) }.toHandover()
    }

    override suspend fun release(bookingId: String): Handover = send {
        call<HandoverDto> { post(url("/api/v1/bookings/$bookingId/release")) }.toHandover()
    }

    override suspend fun start(bookingId: String, visitId: String, code: String) = send {
        call<BookingDto> {
            post(url("/api/v1/bookings/$bookingId/occurrences/$visitId/start")) {
                sensitive(SensitiveAction.PARTNER_START)
                jsonBody(StartDto(code))
            }
        }
        Unit
    }

    override suspend fun complete(bookingId: String, visitId: String) = send {
        call<BookingDto> { post(url("/api/v1/bookings/$bookingId/occurrences/$visitId/complete")) }
        Unit
    }

    override suspend fun uploadVisitPhoto(
        bookingId: String,
        visitId: String,
        kind: PhotoKind,
        picture: ByteArray,
        at: LocationReading?,
    ): VisitPhotos = send {
        val type = IdPhotos.typeOf(picture) ?: throw ApiError.Invalid("photo", "That isn't a photo. Take it again.")
        call<VisitPhotosDto> {
            post(url("/api/v1/bookings/$bookingId/occurrences/$visitId/photos")) {
                parameter("kind", kind.name)
                at?.let {
                    parameter("lat", it.lat)
                    parameter("lng", it.lng)
                    it.accuracyMeters?.let { accuracy -> parameter("accuracyMeters", accuracy) }
                    parameter("mocked", it.mocked)
                }
                setBody(ByteArrayContent(picture, ContentType.parse(type)))
            }
        }.toPhotos().resolved(::url)
    }

    override suspend fun deleteVisitPhoto(bookingId: String, visitId: String, photoId: String): VisitPhotos = send {
        call<VisitPhotosDto> { delete(url("/api/v1/bookings/$bookingId/occurrences/$visitId/photos/$photoId")) }
            .toPhotos().resolved(::url)
    }

    override suspend fun updateSchedule(maidId: String, schedule: WorkSchedule): PartnerSession = send {
        schedule.problem()?.let { throw ApiError.Invalid("schedule", it) }
        val body = ScheduleDto(
            days = schedule.days.map { it.name },
            from = hhmm(schedule.fromHour),
            to = if (schedule.toHour >= 24) "23:59" else hhmm(schedule.toHour),
            services = schedule.prices.mapKeys { it.key.name }.mapValues { it.value.toDouble() },
            openToBoosts = schedule.openToBoosts,
        )
        call<MaidDto> { put(url("/api/v1/maids/$maidId/schedule")) { jsonBody(body) } }.toSession()
    }

    /** Public: whether this build of the partner app is up to date. */
    override suspend fun release(installed: InstalledApp): AppRelease = send {
        call {
            get(url("/api/v1/app/version")) {
                parameter("app", installed.app.wire)
                parameter("platform", installed.platform.wire)
                parameter("version", installed.version)
                parameter("build", installed.build)
            }
        }
    }

    override suspend fun home(): PartnerHome = send {
        call<PartnerHomeDto> { get(url("/api/v1/partners/me")) }.toHome()
    }

    override suspend fun apply(application: PartnerApplication): PartnerHome = send {
        application.problem()?.let { throw ApiError.Invalid("application", it) }
        val schedule = application.schedule
        val body = ApplicationDto(
            name = application.name.trim(),
            gender = application.gender!!.name,
            locality = application.area.trim(),
            city = application.cityId!!,
            experienceYears = application.experienceYears,
            languages = application.languages.map { it.trim() }.filter { it.isNotEmpty() },
            bio = application.bio.trim(),
            days = schedule.days.map { it.name },
            from = hhmm(schedule.fromHour),
            to = if (schedule.toHour >= 24) "23:59" else hhmm(schedule.toHour),
            services = schedule.prices.mapKeys { it.key.name }.mapValues { it.value.toDouble() },
        )
        call<PartnerHomeDto> { post(url("/api/v1/partners/applications")) { jsonBody(body) } }.toHome()
    }

    override suspend fun statement(maidId: String): PayoutStatement = send {
        call<StatementDto> { get(url("/api/v1/partners/$maidId/payouts")) }.toStatement()
    }

    override suspend fun withdraw(maidId: String, amountPaise: Long, key: String): PayoutStatement = send {
        val rupeesText = "${amountPaise / 100}.${(amountPaise % 100).toString().padStart(2, '0')}"
        call<StatementDto> {
            post(url("/api/v1/partners/$maidId/payouts")) {
                header("Idempotency-Key", key)
                jsonBody(PayoutDto(rupeesText.toDouble()))
            }
        }.toStatement()
    }

    override suspend fun deletionCheck(): DeletionCheck = send {
        call<DeletionDto> { get(url("/api/v1/me/deletion")) }.toCheck()
    }

    override suspend fun deleteAccount() = send {
        call<kotlinx.serialization.json.JsonObject> {
            delete(url("/api/v1/me")) { jsonBody(DeleteDto(DELETE_CONFIRM_WORD)) }
        }
        Unit
    }

    override suspend fun householdRated(maidId: String): List<String> = send {
        call<List<String>> { get(url("/api/v1/partners/$maidId/household-ratings")) }
    }

    override suspend fun rateHousehold(bookingId: String, visitId: String, stars: Int, note: String) = send {
        if (stars !in 1..5) throw ApiError.Invalid("stars", "Pick 1 to 5 stars.")
        call<kotlinx.serialization.json.JsonObject> {
            post(url("/api/v1/bookings/$bookingId/occurrences/$visitId/household-rating")) {
                jsonBody(HouseholdRatingDto(stars, note.trim().ifEmpty { null }))
            }
        }
        Unit
    }

    override suspend fun papers(): ReviewPapers = send {
        call<PapersDto> { get(url("/api/v1/partners/me/papers")) }.toPapers()
    }

    override suspend fun uploadIdPhoto(bytes: ByteArray, contentType: String): ReviewPapers = send {
        IdPhotos.problem(bytes)?.let { throw ApiError.Invalid("photo", it) }
        val type = IdPhotos.typeOf(bytes)!!
        call<PapersDto> {
            put(url("/api/v1/partners/me/papers/id-photo")) { setBody(ByteArrayContent(bytes, ContentType.parse(type))) }
        }.toPapers()
    }

    override suspend fun setReferences(references: List<PartnerReference>): ReviewPapers = send {
        referencesProblem(references, ownMobile = null)?.let { throw ApiError.Invalid("references", it) }
        val body = ReferencesDto(references.map { it.cleaned() }.map { ReferenceDto(it.name, it.mobile) })
        call<PapersDto> { put(url("/api/v1/partners/me/papers/references")) { jsonBody(body) } }.toPapers()
    }

    override suspend fun upiId(maidId: String): String? = send {
        call<UpiDto> { get(url("/api/v1/partners/$maidId/upi")) }.upiId?.takeIf { it.isNotBlank() }
    }

    override suspend fun setUpiId(maidId: String, upiId: String): String = send {
        UpiIds.problem(upiId)?.let { throw ApiError.Invalid("upiId", it) }
        call<UpiDto> { put(url("/api/v1/partners/$maidId/upi")) { jsonBody(UpiDto(UpiIds.clean(upiId))) } }.upiId
            ?: throw ApiError.Server(502)
    }

    // ---------- Internals ----------

    private fun PapersDto.toPapers() = ReviewPapers(
        idPhoto = idPhoto?.let { photo ->
            IdPhotoInfo(photo.contentType, photo.size, parseInstant(photo.uploadedAt) ?: return@let null)
        },
        references = references.map { PartnerReference(it.name, it.mobile) },
        canChange = canChange,
        maxReferences = maxReferences,
    )

    private fun PartnerHomeDto.toHome() = PartnerHome(
        stage = PartnerStage.entries.firstOrNull { it.name == stage } ?: PartnerStage.NOT_APPLIED,
        note = note?.takeIf { it.isNotBlank() },
        appliedAt = appliedAt?.let(::parseInstant),
        mobile = mobile.orEmpty(),
        profile = professional?.toSession()?.let { it.copy(mobile = it.mobile.ifEmpty { mobile.orEmpty() }) },
        gender = PartnerGender.entries.firstOrNull { it.name == professional?.gender },
    )

    private fun StatementDto.toStatement() = PayoutStatement(
        earnedPaise = paise(earned),
        paidOutPaise = paise(paidOut),
        availablePaise = paise(available),
        minimumPaise = paise(minimum),
        commissionPercent = commissionPercent,
        lines = lines.mapNotNull { line ->
            StatementLine(
                id = line.id,
                kind = StatementKind.entries.firstOrNull { it.name == line.kind } ?: return@mapNotNull null,
                at = parseInstant(line.at) ?: return@mapNotNull null,
                bookingId = line.bookingId,
                service = line.service?.let(::serviceOf),
                amountPaise = paise(line.amount),
                paidPaise = line.paid?.let(::paise),
                commissionPaise = line.commission?.let(::paise),
                tipPaise = line.tip?.let(::paise),
                note = line.note,
            )
        },
        payTo = payTo?.takeIf { it.isNotBlank() },
    )

    private fun MaidDto.toSession(): PartnerSession {
        val professional = toProfessional() ?: throw ApiError.Server(502)
        return PartnerSession(professional, mobile.orEmpty())
    }

    private fun hhmm(hour: Int) = (if (hour < 10) "0$hour" else "$hour") + ":00"

    private fun url(path: String) = baseUrl().trimEnd('/') + path

    /** The client with the session token on every request. */
    private val authorised by lazy {
        client.config { defaultRequest { token()?.let { header("Authorization", "Bearer $it") } } }
    }

    private inline fun <reified T> HttpRequestBuilder.jsonBody(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun <T> send(work: suspend () -> T): T = try {
        withTimeout(requestTimeout) { work() }
    } catch (e: TimeoutCancellationException) {
        throw ApiError.Timeout()
    }

    private suspend inline fun <reified T> call(auth: Boolean = false, perform: HttpClient.() -> HttpResponse): T {
        val response = try {
            authorised.perform()
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpRequestTimeoutException) {
            throw ApiError.Timeout()
        } catch (e: SocketTimeoutException) {
            throw ApiError.Timeout()
        } catch (e: ConnectTimeoutException) {
            throw ApiError.Unreachable(baseUrl())
        } catch (e: Exception) {
            throw ApiError.Unreachable(baseUrl())
        }
        if (!response.status.isSuccess()) {
            val problem = runCatching { response.body<ProblemDto>() }.getOrNull() ?: ProblemDto()
            val error = PartnerErrors.map(response.status.value, problem.code, problem.detail, auth, problem.retryAfterSeconds, problem.errors)
            if (error is ApiError.Unauthorized && !auth) onSessionEnded()
            throw error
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

/** "amount: you have ₹359.20 to withdraw" → "You have ₹359.20 to withdraw." (the server names the field first). */
internal fun withoutField(detail: String): String {
    val message = Regex("^[A-Za-z]+: (.+)$").find(detail)?.groupValues?.get(1) ?: detail
    return sentence(message)
}

/** The server's refusals, in words a professional can act on. */
internal object PartnerErrors {
    fun map(
        status: Int,
        code: String?,
        detail: String?,
        auth: Boolean = false,
        retryAfterSeconds: Long? = null,
        fields: Map<String, String>? = null,
    ): ApiError = when {
        auth && status == 409 -> ApiError.Invalid("code", sentence(detail ?: "That code didn't work. Ask for a new one."))
        auth && status == 404 -> ApiError.NotFound("Professional")
        // A form's refusal names the field, so the sheet can show the sentence under it.
        status == 400 && !fields.isNullOrEmpty() -> fields.entries.first().let { (field, message) ->
            ApiError.Invalid(field, sentence(message), fields.mapValues { sentence(it.value) })
        }
        else -> byStatus(status, code, detail, retryAfterSeconds)
    }

    private fun byStatus(status: Int, code: String?, detail: String?, retryAfterSeconds: Long?): ApiError = when (status) {
        400 -> ApiError.Invalid("request", detail?.takeIf { it.isNotBlank() }?.let(::withoutField) ?: "The request was refused.")
        401 -> ApiError.Unauthorized()
        403 -> when (code) {
            "NOT_YOURS" -> ApiError.NotFound("Job")
            "PARTNER_SUSPENDED", "ACCOUNT_SUSPENDED" -> ApiError.Forbidden("Your profile is suspended. Contact support.")
            else -> ApiError.Forbidden(sentence(detail ?: "This isn't allowed."))
        }
        404 -> ApiError.NotFound("Job")
        429 -> ApiError.RateLimited(retryAfterSeconds ?: 30, sentence(detail ?: "Too many tries. Wait a little."))
        409 -> when (code) {
            "WRONG_START_CODE" -> ApiError.Invalid("code", "That code doesn't match. Ask the customer to read it again.")
            "TOO_EARLY" -> ApiError.Invalid("visit", "Tap I've arrived first, or wait until 15 minutes before the visit.")
            "ALREADY_ENDED" -> ApiError.Invalid("visit", "This visit's time has passed.")
            "NOT_ACCEPTED" -> ApiError.Invalid("visit", "Accept the visit before starting it.")
            "NOT_STARTED" -> ApiError.Invalid("visit", "Start the visit before marking it done.")
            "NOT_PAID" -> ApiError.Invalid("visit", "The customer hasn't paid for this visit yet.")
            "NOT_ACCEPTABLE" -> ApiError.Invalid("visit", "This visit was cancelled, so it can't be accepted.")
            "ALREADY_ACCEPTED" -> ApiError.Invalid("visit", "You've already accepted this visit. Use \"Can't make it\" to give it up.")
            "VISIT_STARTED" -> ApiError.Invalid("visit", "This visit has started, so it can't be given up now.")
            "ALREADY_CANCELLED" -> ApiError.Invalid("visit", "The customer cancelled this visit.")
            "ALREADY_APPROVED" -> ApiError.Invalid("application", "You're already approved. Change your services and hours in Availability.")
            "DELETION_BLOCKED" -> ApiError.Invalid("account", sentence(detail ?: "Something still needs sorting out first."))
            "UPI_ID_MISSING" -> ApiError.Invalid("upiId", "Add your UPI ID before withdrawing: payouts go to it.")
            "PAPERS_LOCKED" -> ApiError.Invalid("papers", "Your profile is already reviewed, so your ID and references can't change now.")
            "APPLY_FIRST" -> ApiError.Invalid("papers", "Send your application first, then add your ID and references.")
            "ALREADY_RATED" -> ApiError.Invalid("rating", "You've already rated this household for that visit.")
            "RATING_CLOSED" -> ApiError.Invalid("rating", "It's too late to rate this visit.")
            "VISIT_NOT_COMPLETED" -> ApiError.Invalid("rating", "Mark the visit done before rating the household.")
            // The server's sentences say how many photos and which step, from its own rules.
            "BEFORE_PHOTOS_NEEDED", "AFTER_PHOTOS_NEEDED", "PHOTO_LIMIT", "PHOTO_NOT_NOW" ->
                ApiError.Invalid("photos", sentence(detail ?: "Take the visit's photos first."))
            else -> ApiError.Invalid("visit", detail ?: "The server refused this (error 409).")
        }
        else -> ApiError.Server(status)
    }
}

@Serializable
internal data class StartDto(val code: String)

@Serializable
internal data class HandoverDto(val outcome: String? = null) {
    fun toHandover(): Handover = Handover.entries.firstOrNull { it.name == outcome } ?: Handover.UNCHANGED
}

@Serializable
internal data class ScheduleDto(
    val days: List<String>,
    val from: String,
    val to: String,
    val services: Map<String, Double>,
    val openToBoosts: Boolean,
)

@Serializable
internal data class JobCustomerDto(
    val name: String = "",
    val mobile: String = "",
    val address: String = "",
    /** Where the address is on the map, when the customer pinned it: for directions. */
    val lat: Double? = null,
    val lng: Double? = null,
)

@Serializable
internal data class JobDto(
    val bookingId: String,
    val occurrenceId: String,
    val service: String,
    val start: String,
    val end: String,
    val price: Double,
    val payout: Double = 0.0,
    val bookingStatus: String,
    val occurrenceStatus: String,
    val partnerDecision: String? = null,
    val visitStatus: String? = null,
    val startedAt: String? = null,
    val completedAt: String? = null,
    val customer: JobCustomerDto? = null,
    val createdAt: String,
    val tasks: List<com.maidondemand.core.store.BookedTask> = emptyList(),
    val boost: Double = 0.0,
    val photos: VisitPhotosDto? = null,
) {
    /** The job, its photo links made full addresses by [resolve]. */
    fun toJob(resolve: (String) -> String = { it }): Job? {
        val service: ServiceType = serviceOf(service) ?: return null
        return Job(
            bookingId = bookingId,
            visitId = occurrenceId,
            service = service,
            start = Instant.parse(start),
            end = Instant.parse(end),
            pricePaise = paise(price),
            payoutPaise = paise(payout),
            bookingStatus = BookingStatus.entries.firstOrNull { it.name == bookingStatus } ?: BookingStatus.CONFIRMED,
            cancelled = occurrenceStatus == "CANCELLED" || occurrenceStatus == "EXPIRED",
            decision = PartnerDecision.entries.firstOrNull { it.name == partnerDecision } ?: PartnerDecision.PENDING,
            visit = VisitStatus.entries.firstOrNull { it.name == visitStatus } ?: VisitStatus.SCHEDULED,
            startedAt = startedAt?.let(Instant::parse),
            completedAt = completedAt?.let(Instant::parse),
            customer = customer?.let { CustomerDetails(it.name, it.mobile, it.address) } ?: CustomerDetails("Customer", "", ""),
            createdAt = Instant.parse(createdAt),
            tasks = tasks,
            boostPaise = paise(boost),
            customerPoint = customer?.let { c -> if (c.lat != null && c.lng != null) LatLng(c.lat, c.lng) else null },
            photos = photos?.toPhotos()?.resolved(resolve) ?: VisitPhotos.NONE,
        )
    }
}

@Serializable
internal data class PartnerHomeDto(
    val stage: String,
    val note: String? = null,
    val appliedAt: String? = null,
    val accountId: String? = null,
    val mobile: String? = null,
    val professional: MaidDto? = null,
)

@Serializable
internal data class ApplicationDto(
    val name: String,
    val gender: String,
    val locality: String,
    val city: String,
    val experienceYears: Int,
    val languages: List<String>,
    val bio: String,
    val days: List<String>,
    val from: String,
    val to: String,
    val services: Map<String, Double>,
)

@Serializable
internal data class StatementLineDto(
    val id: String,
    val kind: String,
    val at: String,
    val bookingId: String? = null,
    val service: String? = null,
    val amount: Double,
    val paid: Double? = null,
    val commission: Double? = null,
    val tip: Double? = null,
    val note: String? = null,
)

@Serializable
internal data class StatementDto(
    val earned: Double,
    val paidOut: Double,
    val available: Double,
    val minimum: Double,
    val commissionPercent: Int,
    val lines: List<StatementLineDto> = emptyList(),
    val payTo: String? = null,
)

@Serializable
internal data class PayoutDto(val amount: Double)

@Serializable
internal data class IdPhotoDto(val contentType: String, val size: Long, val uploadedAt: String)

@Serializable
internal data class ReferenceDto(val name: String, val mobile: String)

@Serializable
internal data class ReferencesDto(val references: List<ReferenceDto>)

@Serializable
internal data class PapersDto(
    val idPhoto: IdPhotoDto? = null,
    val references: List<ReferenceDto> = emptyList(),
    val canChange: Boolean = false,
    val maxReferences: Int = MAX_REFERENCES,
)

@Serializable
internal data class UpiDto(val upiId: String? = null)

@Serializable
internal data class DeleteDto(val confirm: String)

@Serializable
internal data class HouseholdRatingDto(val stars: Int, val note: String? = null)
