package com.maidondemand.core.admin

import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.identifyDevice
import com.maidondemand.core.http.cityOf
import com.maidondemand.core.http.DeletionDto
import com.maidondemand.core.http.toCheck
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.http.BookingDto
import com.maidondemand.core.http.CodeRequestDto
import com.maidondemand.core.http.CodeResponseDto
import com.maidondemand.core.http.MaidDto
import com.maidondemand.core.http.ProblemDto
import com.maidondemand.core.http.SignedInDto
import com.maidondemand.core.http.VerifyDto
import com.maidondemand.core.http.WalletDto
import com.maidondemand.core.http.defaultHttpEngine
import com.maidondemand.core.http.paise
import com.maidondemand.core.http.parseInstant
import com.maidondemand.core.http.rupees
import com.maidondemand.core.http.sentence
import com.maidondemand.core.http.serviceOf
import com.maidondemand.core.http.toBooking
import com.maidondemand.core.http.toProfessional
import com.maidondemand.core.http.toWallet
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.input.Validation
import com.maidondemand.core.partner.IdPhotoInfo
import com.maidondemand.core.partner.PartnerReference
import com.maidondemand.core.partner.WorkSchedule
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * [AdminApi] over HTTP. The portal is served by the same server, so [baseUrl] is usually the page's own
 * origin. Sign-in is by SMS code with the ADMIN role; the token goes on every call, and the server refuses
 * admin routes without it.
 *
 * @param onSessionEnded called when the server answers 401: the session ended or was signed out elsewhere
 */
class HttpAdminApi(
    private val baseUrl: () -> String,
    engine: HttpClientEngine = defaultHttpEngine(),
    private val requestTimeout: Duration = 10.seconds,
    private val token: () -> String? = { null },
    private val onSessionEnded: () -> Unit = {},
    /** What every request says about the app and the phone ([DeviceContext]); null: nothing (tests). */
    device: DeviceContext? = null,
) : AdminApi, AdminRelationshipApi {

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

    override suspend fun requestCode(mobile: String): CodeChallenge = send {
        val normalized = Validation.normalizeMobile(mobile)
            ?: throw ApiError.Invalid("mobile", "Enter a valid 10-digit Indian mobile number.")
        val sent: CodeResponseDto = try {
            call(auth = true) { post(url("/api/v1/auth/code")) { jsonBody(CodeRequestDto("ADMIN", normalized)) } }
        } catch (e: ApiError.NotFound) {
            throw ApiError.Invalid("mobile", "+91 $normalized isn't an admin's number.")
        }
        CodeChallenge(sent.challengeId, normalized, parseInstant(sent.resendAt) ?: throw ApiError.Server(502))
    }

    override suspend fun verifyCode(challenge: CodeChallenge, code: String): AdminSignIn = send {
        val signedIn: SignedInDto = call(auth = true) {
            post(url("/api/v1/auth/verify")) { jsonBody(VerifyDto(challenge.id, code.trim())) }
        }
        if (signedIn.account.role != "ADMIN") throw ApiError.Forbidden("This number isn't an admin's.")
        AdminSignIn(signedIn.token, signedIn.account.id, signedIn.account.mobile ?: challenge.mobile, signedIn.account.name)
    }

    override suspend fun signOut(token: String) {
        runCatching {
            withTimeout(requestTimeout) {
                client.post(url("/api/v1/auth/sign-out")) { header("Authorization", "Bearer $token") }
            }
        }
    }

    override suspend fun dashboard(): AdminDashboard = send {
        val dto: DashboardDto = call { get(url("/api/v1/admin/dashboard")) }
        AdminDashboard(
            day = LocalDate.parse(dto.day),
            partnersWaiting = dto.partnersWaiting,
            partnersApproved = dto.partnersApproved,
            partnersSuspended = dto.partnersSuspended,
            customers = dto.customers,
            visitsUpcoming = dto.visitsToday.upcoming,
            visitsInProgress = dto.visitsToday.inProgress,
            visitsCompleted = dto.visitsToday.completed,
            visitsCancelled = dto.visitsToday.cancelled,
            visitsUnpaid = dto.visitsToday.unpaid,
            awaitingAcceptance = dto.awaitingAcceptance,
            collectedPaise = paise(dto.collectedToday),
            refundedPaise = paise(dto.refundedToday),
            walletLiabilityPaise = paise(dto.walletLiability),
            applications = dto.applications.map { it.toRow() },
            waitlist = dto.waitlist.map { WaitlistCount(it.cityId, it.city, it.count) },
        )
    }

    override suspend fun partners(status: PartnerStatus?, query: String): List<PartnerRow> = send {
        call<List<PartnerRowDto>> {
            get(url("/api/v1/admin/partners")) {
                status?.let { parameter("status", it.name) }
                if (query.isNotBlank()) parameter("q", query.trim())
            }
        }.map { it.toRow() }
    }

    override suspend fun partner(maidId: String): PartnerDetail = send {
        call<PartnerDetailDto> { get(url("/api/v1/admin/partners/$maidId")) }.toDetail()
    }

    override suspend fun setPartnerStatus(maidId: String, status: PartnerStatus, reason: String?): PartnerDetail = send {
        call<PartnerDetailDto> {
            post(url("/api/v1/admin/partners/$maidId/status")) { jsonBody(StatusDto(status.name, reason?.trim())) }
        }.toDetail()
    }

    override suspend fun editPartner(maidId: String, edit: PartnerEdit): PartnerDetail = send {
        val body = PartnerEditDto(edit.name, edit.area, edit.cityId, edit.bio, edit.languages, edit.experienceYears)
        call<PartnerDetailDto> { patch(url("/api/v1/admin/partners/$maidId")) { jsonBody(body) } }.toDetail()
    }

    override suspend fun partnerDeletion(maidId: String): DeletionCheck = send {
        call<DeletionDto> { get(url("/api/v1/admin/partners/$maidId/deletion")) }.toCheck()
    }

    override suspend fun deletePartner(maidId: String, reason: String): PartnerDetail = send {
        call<PartnerDetailDto> {
            delete(url("/api/v1/admin/partners/$maidId")) { jsonBody(DeleteDto("DELETE", reason.trim())) }
        }.toDetail()
    }

    override suspend fun customers(query: String): List<CustomerRow> = send {
        call<List<CustomerRowDto>> {
            get(url("/api/v1/admin/customers")) { if (query.isNotBlank()) parameter("q", query.trim()) }
        }.mapNotNull { it.toRow() }
    }

    override suspend fun customer(accountId: String): CustomerDetail = send {
        call<CustomerDetailDto> { get(url("/api/v1/admin/customers/$accountId")) }.toDetail()
    }

    override suspend fun editCustomer(accountId: String, name: String?, email: String?): CustomerDetail = send {
        call<CustomerDetailDto> {
            patch(url("/api/v1/admin/customers/$accountId")) { jsonBody(CustomerEditDto(name, email)) }
        }.toDetail()
    }

    override suspend fun setAccountState(accountId: String, state: AccountState, reason: String?) = send {
        call<JsonObject> {
            post(url("/api/v1/admin/accounts/$accountId/status")) { jsonBody(StatusDto(state.name, reason?.trim())) }
        }
        Unit
    }

    override suspend fun accountDeletion(accountId: String): DeletionCheck = send {
        call<DeletionDto> { get(url("/api/v1/admin/accounts/$accountId/deletion")) }.toCheck()
    }

    override suspend fun deleteAccount(accountId: String, reason: String) = send {
        call<JsonObject> {
            delete(url("/api/v1/admin/accounts/$accountId")) { jsonBody(DeleteDto("DELETE", reason.trim())) }
        }
        Unit
    }

    override suspend fun devices(accountId: String): List<SignedInDevice> = send {
        call<List<DeviceDto>> { get(url("/api/v1/admin/accounts/$accountId/devices")) }.map { it.toDevice() }
    }

    override suspend fun signOutDevice(accountId: String, deviceId: String): List<SignedInDevice> = send {
        call<List<DeviceDto>> { post(url("/api/v1/admin/accounts/$accountId/devices/$deviceId/sign-out")) }
            .map { it.toDevice() }
    }

    override suspend fun adjustWallet(accountId: String, rupees: Int, bonus: Boolean, note: String) = send {
        call<JsonObject> {
            post(url("/api/v1/admin/wallets/$accountId/adjustments")) {
                jsonBody(AdjustmentDto(if (bonus) "BONUS" else "CASH", rupees, note.trim()))
            }
        }
        Unit
    }

    override suspend fun bookings(query: String, day: LocalDate?, status: BookingStatus?): List<BookingRow> = send {
        call<List<BookingRowDto>> {
            get(url("/api/v1/admin/bookings")) {
                if (query.isNotBlank()) parameter("q", query.trim())
                day?.let { parameter("day", it.toString()) }
                status?.let { parameter("status", it.name) }
            }
        }.mapNotNull { it.toRow() }
    }

    override suspend fun booking(bookingId: String): BookingDetail = send {
        call<BookingDetailDto> { get(url("/api/v1/admin/bookings/$bookingId")) }.toDetail()
    }

    override suspend fun addNote(bookingId: String, note: String): BookingDetail = send {
        call<BookingDetailDto> {
            post(url("/api/v1/admin/bookings/$bookingId/notes")) { jsonBody(NoteDto(note.trim())) }
        }.toDetail()
    }

    override suspend fun cancelBooking(bookingId: String, reason: String, refundToMoney: Boolean): BookingDetail = send {
        call<JsonObject> {
            post(url("/api/v1/admin/bookings/$bookingId/cancellations")) {
                jsonBody(AdminCancelDto(refundTo = if (refundToMoney) "BALANCE" else "ORIGINAL", reason = reason.trim()))
            }
        }
        call<BookingDetailDto> { get(url("/api/v1/admin/bookings/$bookingId")) }.toDetail()
    }

    override suspend fun reassign(bookingId: String, maidId: String, reason: String): BookingDetail = send {
        call<BookingDetailDto> {
            post(url("/api/v1/admin/bookings/$bookingId/reassignment")) { jsonBody(ReassignDto(maidId, reason.trim())) }
        }.toDetail()
    }

    override suspend fun cancelForCompany(bookingId: String, reason: String): BookingDetail = send {
        call<JsonObject> {
            post(url("/api/v1/admin/bookings/$bookingId/company-cancellation")) { jsonBody(CompanyCancelDto(reason.trim())) }
        }
        call<BookingDetailDto> { get(url("/api/v1/admin/bookings/$bookingId")) }.toDetail()
    }

    override suspend fun activity(limit: Int): List<AuditLine> = send {
        call<List<AuditDto>> { get(url("/api/v1/admin/audit")) { parameter("limit", limit) } }.mapNotNull { it.toLine() }
    }

    // ---------- Mapping ----------

    override suspend fun me(): AdminMe = send {
        val dto = call<AdminMeDto> { get(url("/api/v1/admin/me")) }
        AdminMe(
            accountId = dto.accountId,
            mobile = dto.mobile.orEmpty(),
            name = dto.name?.takeIf { it.isNotBlank() },
            role = AdminRole.entries.firstOrNull { it.name == dto.role } ?: throw ApiError.Server(502),
            roleLabel = dto.roleLabel,
            areas = dto.areas.mapNotNull { (area, can) ->
                val known = AdminArea.entries.firstOrNull { it.name == area } ?: return@mapNotNull null
                known to (AreaAccess.entries.firstOrNull { it.name == can } ?: AreaAccess.NONE)
            }.toMap(),
        )
    }

    override suspend fun admins(): AdminTeam = send {
        val dto = call<AdminTeamDto> { get(url("/api/v1/admin/admins")) }
        AdminTeam(
            members = dto.admins.mapNotNull { it.toMember() },
            roles = dto.roles.mapNotNull { option ->
                AdminRole.entries.firstOrNull { it.name == option.role }?.let { AdminRoleOption(it, option.label, option.description) }
            },
        )
    }

    override suspend fun addAdmin(mobile: String, name: String, role: AdminRole): AdminMember = send {
        val normalized = Validation.normalizeMobile(mobile)
            ?: throw ApiError.Invalid("mobile", "Enter a valid 10-digit Indian mobile number.")
        call<AdminMemberDto> {
            post(url("/api/v1/admin/admins")) { jsonBody(AddAdminDto(normalized, name.trim(), role.name)) }
        }.toMember() ?: throw ApiError.Server(502)
    }

    override suspend fun changeAdminRole(accountId: String, role: AdminRole): AdminMember = send {
        call<AdminMemberDto> {
            put(url("/api/v1/admin/admins/${accountId.encodeURLPathPart()}/role")) { jsonBody(RoleDto(role.name)) }
        }.toMember() ?: throw ApiError.Server(502)
    }

    override suspend fun removeAdmin(accountId: String) = send {
        call<Unit> { delete(url("/api/v1/admin/admins/${accountId.encodeURLPathPart()}")) }
    }

    override suspend fun partnerPapers(maidId: String): PartnerPapers = send {
        val dto = call<PartnerPapersDto> { get(url("/api/v1/admin/partners/${maidId.encodeURLPathPart()}/papers")) }
        PartnerPapers(
            idPhoto = dto.idPhoto?.let { photo ->
                IdPhotoInfo(photo.contentType, photo.size, parseInstant(photo.uploadedAt) ?: return@let null)
            },
            references = dto.references.map { PartnerReference(it.name, it.mobile) },
            upiId = dto.upiId?.takeIf { it.isNotBlank() },
        )
    }

    override suspend fun partnerIdPhoto(maidId: String): ByteArray = send {
        call<ByteArray> { get(url("/api/v1/admin/partners/${maidId.encodeURLPathPart()}/papers/id-photo")) }
    }

    override suspend fun setPartnerSchedule(maidId: String, schedule: WorkSchedule, reason: String): PartnerDetail = send {
        schedule.problem()?.let { throw ApiError.Invalid("schedule", it) }
        if (reason.isBlank()) throw ApiError.Invalid("reason", "Say why you're changing their schedule.")
        val body = AdminScheduleDto(
            days = schedule.days.sortedBy { it.ordinal }.map { it.name },
            from = hhmm(schedule.fromHour),
            to = if (schedule.toHour >= 24) "23:59" else hhmm(schedule.toHour),
            services = schedule.prices.mapKeys { it.key.name }.mapValues { it.value.toDouble() },
            openToBoosts = schedule.openToBoosts,
            reason = reason.trim(),
        )
        call<PartnerDetailDto> { put(url("/api/v1/admin/partners/${maidId.encodeURLPathPart()}/schedule")) { jsonBody(body) } }.toDetail()
    }

    private fun hhmm(hour: Int) = (if (hour < 10) "0$hour" else "$hour") + ":00"

    private fun AdminMemberDto.toMember(): AdminMember? = AdminMember(
        accountId = accountId,
        mobile = mobile.orEmpty(),
        name = name?.takeIf { it.isNotBlank() },
        role = AdminRole.entries.firstOrNull { it.name == role } ?: return null,
        roleLabel = roleLabel,
        since = parseInstant(since) ?: return null,
        you = you,
    )

    private fun PartnerRowDto.toRow() = PartnerRow(
        maidId = maidId,
        accountId = accountId,
        name = name,
        mobile = mobile,
        area = locality,
        services = skills.mapNotNull(::serviceOf).sortedBy { it.ordinal },
        rating = rating,
        reviewCount = reviewCount,
        status = PartnerStatus.entries.firstOrNull { it.name == status } ?: PartnerStatus.APPROVED,
        upcomingJobs = upcomingJobs,
        cityId = cityOf(city),
    )

    private fun PartnerDetailDto.toDetail() = PartnerDetail(
        row = summary.toRow(),
        profile = profile.toProfessional(),
        bio = profile.bio,
        languages = profile.languages,
        experienceYears = profile.experienceYears,
        jobs = jobs.mapNotNull { it.toRow() },
    )

    private fun CustomerRowDto.toRow(): CustomerRow? = CustomerRow(
        accountId = accountId,
        name = name,
        mobile = mobile,
        state = AccountState.entries.firstOrNull { it.name == status } ?: AccountState.ACTIVE,
        joinedAt = parseInstant(joinedAt) ?: return null,
        bookings = bookings,
        upcomingVisits = upcomingVisits,
        balancePaise = paise(balance),
    )

    private fun CustomerDetailDto.toDetail() = CustomerDetail(
        row = summary.toRow() ?: throw ApiError.Server(502),
        email = account.email,
        wallet = wallet.toWallet(),
        bookings = bookings.mapNotNull { it.toRow() },
    )

    override suspend fun ruleVersions(): List<RuleVersion> = send {
        call<List<RuleSetDto>> { get(url("/api/v1/admin/rules")) }.mapNotNull { it.toVersion() }
    }

    override suspend fun publishRules(baseVersion: Int, effectiveFrom: Instant?, note: String, rules: Rules): RuleVersion = send {
        val saved: RuleSetDto = call { post(url("/api/v1/admin/rules")) { jsonBody(rules.toDraft(baseVersion, effectiveFrom, note)) } }
        saved.toVersion() ?: throw ApiError.Server(502)
    }

    override suspend fun catalogue(): AdminCatalogue = send {
        call<AdminCatalogueDto> { get(url("/api/v1/admin/catalogue")) }.toCatalogue() ?: throw ApiError.Server(502)
    }

    override suspend fun catalogueVersions(): List<CatalogueVersionLine> = send {
        call<List<CatalogueVersionDto>> { get(url("/api/v1/admin/catalogue/versions")) }.mapNotNull { it.toLine() }
    }

    override suspend fun saveService(baseVersion: Int, note: String, service: CatalogueEntry): AdminCatalogue = send {
        val id = service.id.encodeURLPathPart()
        call<AdminCatalogueDto> {
            put(url("/api/v1/admin/catalogue/services/$id")) { jsonBody(service.toRequest(baseVersion, note)) }
        }.toCatalogue() ?: throw ApiError.Server(502)
    }

    override suspend fun savePriceFactors(baseVersion: Int, note: String, defaultFactor: Double, factors: Map<String, Double>): AdminCatalogue = send {
        call<AdminCatalogueDto> {
            put(url("/api/v1/admin/catalogue/prices")) { jsonBody(PriceFactorsRequestDto(baseVersion, note.trim(), defaultFactor, factors)) }
        }.toCatalogue() ?: throw ApiError.Server(502)
    }

    override suspend fun giftCards(): List<AdminGiftCard> = send {
        call<List<AdminGiftCardDto>> { get(url("/api/v1/admin/gift-cards")) }.map { it.toCard() }
    }

    override suspend fun householdRatings(accountId: String): HouseholdRatings = send {
        call<HouseholdRatingsDto> { get(url("/api/v1/admin/customers/$accountId/household-ratings")) }.toRatings()
    }

    override suspend fun coupons(): List<AdminCoupon> = send {
        call<List<CouponViewDto>> { get(url("/api/v1/admin/coupons")) }.mapNotNull { it.toCoupon() }
    }

    override suspend fun saveCoupon(coupon: AdminCoupon): AdminCoupon = send {
        val code = coupon.code.trim().uppercase().encodeURLPathPart()
        call<CouponViewDto> {
            put(url("/api/v1/admin/coupons/$code")) { jsonBody(coupon.toRequest()) }
        }.toCoupon() ?: throw ApiError.Server(502)
    }

    override suspend fun supportCases(status: com.maidondemand.core.support.CaseStatus?): List<AdminSupportCase> = send {
        call<List<AdminCaseDto>> {
            get(url("/api/v1/admin/support")) { status?.let { parameter("status", it.name) } }
        }.mapNotNull { it.toAdminCase(::url) }
    }

    override suspend fun decideSupport(caseId: String, decision: SupportDecision): AdminSupportCase = send {
        call<AdminCaseDto> {
            post(url("/api/v1/admin/support/${caseId.encodeURLPathPart()}/decision")) { jsonBody(decision.toDto()) }
        }.toAdminCase(::url) ?: throw ApiError.Server(502)
    }

    private fun BookingRowDto.toRow(): BookingRow? = BookingRow(
        id = id,
        reference = reference,
        service = serviceOf(service) ?: return null,
        status = BookingStatus.entries.firstOrNull { it.name == status } ?: return null,
        start = parseInstant(start) ?: return null,
        maidId = maidId,
        maidName = maidName,
        customerId = customerId,
        customerName = customerName,
        area = locality,
        totalRupees = rupees(total),
        decision = PartnerDecision.entries.firstOrNull { it.name == decision } ?: PartnerDecision.PENDING,
        visit = VisitStatus.entries.firstOrNull { it.name == visit } ?: VisitStatus.SCHEDULED,
    )

    private fun BookingDetailDto.toDetail() = BookingDetail(
        booking = booking.toBooking()?.let { it.copy(photos = it.photos.resolved(::url)) }
            ?: throw ApiError.Invalid("booking", "This booking has several visits: open it in the API."),
        customerName = customerName,
        customerMobile = customerMobile,
        history = history.mapNotNull { it.toLine() },
    )

    private fun AuditDto.toLine(): AuditLine? = AuditLine(
        at = parseInstant(at) ?: return null,
        actorId = actorId,
        actorRole = actorRole,
        action = action,
        targetType = targetType,
        targetId = targetId,
        detail = detail,
        reference = reference,
    )


    // ---------- Internals ----------

    private fun url(path: String) = baseUrl().trimEnd('/') + path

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
        } catch (e: Exception) {
            throw ApiError.Unreachable(baseUrl())
        }
        if (!response.status.isSuccess()) {
            val problem = runCatching { response.body<ProblemDto>() }.getOrNull() ?: ProblemDto()
            val error = AdminErrors.map(response.status.value, problem.code, problem.detail, auth, problem.retryAfterSeconds, problem.errors)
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

/** The server's refusals, in the server's own words: they are already written for the operations team. */
internal object AdminErrors {
    fun map(
        status: Int,
        code: String?,
        detail: String?,
        auth: Boolean,
        retryAfterSeconds: Long?,
        fields: Map<String, String>? = null,
    ): ApiError = when {
        auth && status == 409 -> ApiError.Invalid("code", sentence(detail ?: "That code didn't work. Ask for a new one."))
        auth && status == 404 -> ApiError.NotFound("Admin")
        auth && status == 403 -> ApiError.Forbidden(sentence(detail ?: "This account can't sign in."))
        // A form's refusal names the field, so the sheet can show the sentence under it.
        status == 400 && !fields.isNullOrEmpty() -> fields.entries.first().let { (field, message) ->
            ApiError.Invalid(field, sentence(message), fields.mapValues { sentence(it.value) })
        }
        status == 400 || status == 409 -> ApiError.Invalid(code ?: "request", sentence(detail ?: "The server refused this (error $status)."))
        status == 401 -> ApiError.Unauthorized()
        status == 403 -> ApiError.Forbidden(
            when (code) {
                "WRONG_ROLE" -> "Sign in with an admin's number."
                "NO_ADMIN_ROLE" -> "Your number has no admin role. Ask an owner to give you one."
                else -> sentence(detail ?: "This isn't allowed.")
            },
        )
        status == 404 -> ApiError.NotFound("That record")
        status == 429 -> ApiError.RateLimited(retryAfterSeconds ?: 30, sentence(detail ?: "Too many tries. Wait a little."))
        else -> ApiError.Server(status)
    }
}

// ---------- Wire format (/api/v1/admin) ----------

/** What the app said about the phone (the server's ClientInfo). */
@Serializable
internal data class ClientDto(
    val app: String? = null,
    val version: String? = null,
    val build: Int? = null,
    val platform: String? = null,
    val os: String? = null,
    val device: String? = null,
    val locale: String? = null,
    val timeZone: String? = null,
    val installId: String? = null,
)

@Serializable
internal data class DeviceDto(
    val id: String,
    val client: ClientDto = ClientDto(),
    val signedInAt: String,
    val lastSeenAt: String? = null,
) {
    fun toDevice() = SignedInDevice(
        id = id,
        app = client.app,
        version = client.version,
        build = client.build,
        platform = client.platform,
        osVersion = client.os,
        device = client.device,
        locale = client.locale,
        timeZone = client.timeZone,
        installId = client.installId,
        signedInAt = parseInstant(signedInAt) ?: throw ApiError.Server(502),
        lastSeenAt = lastSeenAt?.let { parseInstant(it) },
    )
}

@Serializable
internal data class PartnerRowDto(
    val maidId: String,
    val accountId: String? = null,
    val name: String,
    val mobile: String? = null,
    val locality: String,
    val city: String? = null,
    val skills: List<String> = emptyList(),
    val rating: Double = 0.0,
    val reviewCount: Int = 0,
    val status: String,
    val upcomingJobs: Int = 0,
)

@Serializable
internal data class VisitCountsDto(val upcoming: Int, val inProgress: Int, val completed: Int, val cancelled: Int, val unpaid: Int)

@Serializable
internal data class DashboardDto(
    val day: String,
    val partnersWaiting: Int,
    val partnersApproved: Int,
    val partnersSuspended: Int,
    val customers: Int,
    val visitsToday: VisitCountsDto,
    val awaitingAcceptance: Int,
    val collectedToday: Double,
    val refundedToday: Double,
    val walletLiability: Double,
    val applications: List<PartnerRowDto> = emptyList(),
    val waitlist: List<WaitlistDto> = emptyList(),
)

@Serializable
internal data class WaitlistDto(val cityId: String? = null, val city: String, val count: Int)

@Serializable
internal data class BookingRowDto(
    val id: String,
    val reference: String? = null,
    val service: String,
    val status: String,
    val start: String,
    val maidId: String,
    val maidName: String? = null,
    val customerId: String,
    val customerName: String? = null,
    val locality: String? = null,
    val total: Double = 0.0,
    val decision: String? = null,
    val visit: String? = null,
)

@Serializable
internal data class PartnerDetailDto(
    val summary: PartnerRowDto,
    val profile: MaidDto,
    val jobs: List<BookingRowDto> = emptyList(),
)

@Serializable
internal data class CustomerRowDto(
    val accountId: String,
    val name: String? = null,
    val mobile: String? = null,
    val status: String,
    val joinedAt: String,
    val bookings: Int = 0,
    val upcomingVisits: Int = 0,
    val balance: Double = 0.0,
)

@Serializable
internal data class AdminAccountDto(val id: String, val email: String? = null)

@Serializable
internal data class CustomerDetailDto(
    val summary: CustomerRowDto,
    val account: AdminAccountDto,
    val wallet: WalletDto,
    val bookings: List<BookingRowDto> = emptyList(),
)

@Serializable
internal data class AuditDto(
    val at: String,
    val actorId: String? = null,
    val actorRole: String? = null,
    val action: String,
    val targetType: String? = null,
    val targetId: String? = null,
    val detail: Map<String, String> = emptyMap(),
    val reference: String? = null,
)

@Serializable
internal data class BookingDetailDto(
    val booking: BookingDto,
    val customerName: String? = null,
    val customerMobile: String? = null,
    val history: List<AuditDto> = emptyList(),
)


@Serializable
internal data class StatusDto(val status: String, val reason: String?)

@Serializable
internal data class AdminMeDto(
    val accountId: String,
    val mobile: String? = null,
    val name: String? = null,
    val role: String,
    val roleLabel: String,
    val areas: Map<String, String> = emptyMap(),
)

@Serializable
internal data class AdminMemberDto(
    val accountId: String,
    val mobile: String? = null,
    val name: String? = null,
    val role: String,
    val roleLabel: String,
    val since: String,
    val you: Boolean = false,
)

@Serializable
internal data class RoleOptionDto(val role: String, val label: String, val description: String = "")

@Serializable
internal data class AdminTeamDto(val admins: List<AdminMemberDto> = emptyList(), val roles: List<RoleOptionDto> = emptyList())

@Serializable
internal data class AddAdminDto(val mobile: String, val name: String, val role: String)

@Serializable
internal data class RoleDto(val role: String)

@Serializable
internal data class AdminIdPhotoDto(val contentType: String, val size: Long, val uploadedAt: String)

@Serializable
internal data class AdminReferenceDto(val name: String, val mobile: String)

@Serializable
internal data class PartnerPapersDto(
    val idPhoto: AdminIdPhotoDto? = null,
    val references: List<AdminReferenceDto> = emptyList(),
    val upiId: String? = null,
)

@Serializable
internal data class AdminScheduleDto(
    val days: List<String>,
    val from: String,
    val to: String,
    val services: Map<String, Double>,
    val openToBoosts: Boolean,
    val reason: String,
)

@Serializable
internal data class DeleteDto(val confirm: String, val reason: String)

@Serializable
internal data class PartnerEditDto(
    val name: String?,
    val locality: String?,
    val city: String?,
    val bio: String?,
    val languages: List<String>?,
    val experienceYears: Int?,
)

@Serializable
internal data class CustomerEditDto(val name: String?, val email: String?)

@Serializable
internal data class AdjustmentDto(val bucket: String, val amount: Int, val note: String)

@Serializable
internal data class NoteDto(val note: String)

@Serializable
internal data class AdminCancelDto(val scope: String = "SINGLE_OCCURRENCE", val refundTo: String, val reason: String)

@Serializable
internal data class ReassignDto(val maidId: String, val reason: String)

@Serializable
internal data class CompanyCancelDto(val reason: String)
