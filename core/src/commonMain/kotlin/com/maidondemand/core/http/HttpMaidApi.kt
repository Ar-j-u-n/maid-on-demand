package com.maidondemand.core.http

import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.identifyDevice
import com.maidondemand.core.device.DeviceAttestation
import com.maidondemand.core.device.SensitiveAction
import com.maidondemand.core.device.sensitive
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.PaymentResult
import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.api.ProfessionalDetail
import com.maidondemand.core.api.Session
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.api.CancelDenial
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.input.Validation
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.store.Bootstrap
import com.maidondemand.core.release.AppRelease
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.ReleaseApi
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CouponOffer
import com.maidondemand.core.store.PassInfo
import com.maidondemand.core.store.CartQuote
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.store.CartSlots
import com.maidondemand.core.store.Catalogue
import com.maidondemand.core.store.HomeContent
import com.maidondemand.core.store.PlaceQuery
import com.maidondemand.core.store.ResolvedPlace
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.store.GiftCard
import com.maidondemand.core.store.GiftCards
import com.maidondemand.core.store.BookingRatings
import com.maidondemand.core.store.PendingRating
import com.maidondemand.core.store.FavouritePro
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.DELETE_CONFIRM_WORD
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
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json

/**
 * [MaidApi] over HTTP, against the maid-booking Spring Boot service (`/api/v1`).
 *
 * - Every call goes through the same [SimulatedNetwork] as the built-in backend, so the developer menu's
 *   offline switch, injected 500s, lost responses and latency work against the real server too.
 * - Writes send the caller's key as `Idempotency-Key`; the server replays the first result for a repeat.
 * - Sign-in is by SMS code (`/auth/code`, then `/auth/verify`). The server's token goes on every later call
 *   as `Authorization: Bearer`, and the server checks that bookings and payments belong to its owner.
 * - Developer-menu failures the server can't produce itself are staged with real requests: a slot
 *   conflict books the slot as "someone-else" first; a decline pays with an instrument the server's mock
 *   gateway declines. Payments use simulated instruments only (a demo UPI id, a test card token).
 *
 * @param baseUrl read on every call, so a new address in the developer menu applies at once
 */
class HttpMaidApi(
    private val baseUrl: () -> String,
    private val simulation: SimulationController,
    private val network: SimulatedNetwork = SimulatedNetwork(simulation),
    engine: HttpClientEngine = defaultHttpEngine(),
    private val requestTimeout: Duration = 7.seconds,
    /** The signed-in customer's token, read per call; null before sign-in. */
    private val token: () -> String? = { null },
    /** What every request says about the app and the phone ([DeviceContext]); null: nothing (tests). */
    device: DeviceContext? = null,
    /** Asked for the phone's proof on sensitive calls ([SensitiveAction]). */
    attestation: DeviceAttestation = DeviceAttestation.NONE,
) : MaidApi, StoreApi, RelationshipApi, ReleaseApi {

    // encodeDefaults: the server needs every field, e.g. the cancellation scope that has a default here.
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

    private val client = HttpClient(engine) {
        identifyDevice(device, attestation)
        expectSuccess = false
        install(ContentNegotiation) {
            json(json)
            json(json, PROBLEM_JSON) // error bodies (RFC 7807) carry the code the app branches on
        }
        install(HttpTimeout) {
            requestTimeoutMillis = requestTimeout.inWholeMilliseconds
            connectTimeoutMillis = CONNECT_TIMEOUT.inWholeMilliseconds
        }
    }

    /** The instrument chosen for each payment key, so a retry sends exactly the same request. */
    private val instruments = mutableMapOf<String, Map<String, String>>()
    private val instrumentsLock = Mutex()

    override suspend fun requestCode(mobile: String): CodeChallenge = send {
        val normalized = Validation.normalizeMobile(mobile)
            ?: throw ApiError.Invalid("mobile", "Enter a valid 10-digit Indian mobile number.")
        val sent: CodeResponseDto = call(Op.AUTH) {
            post(url("/api/v1/auth/code")) { jsonBody(CodeRequestDto("CUSTOMER", normalized)) }
        }
        CodeChallenge(sent.challengeId, normalized, parseInstant(sent.resendAt) ?: throw ApiError.Server(502))
    }

    override suspend fun verifyCode(challenge: CodeChallenge, code: String): Session = send {
        val signedIn: SignedInDto = call(Op.AUTH) {
            post(url("/api/v1/auth/verify")) { jsonBody(VerifyDto(challenge.id, code.trim())) }
        }
        Session(
            customerId = signedIn.account.id,
            mobile = signedIn.account.mobile ?: challenge.mobile,
            token = signedIn.token,
        )
    }

    override suspend fun signOut(session: Session) {
        val token = session.token ?: return
        runCatching {
            withTimeout(requestTimeout) {
                client.post(url("/api/v1/auth/sign-out")) { header(AUTHORIZATION, "Bearer $token") }
            }
        }
    }

    override suspend fun search(query: SearchQuery): List<SearchResult> = send {
        val results: List<DaySearchResultDto> = call(Op.SEARCH) {
            get(url("/api/v1/maids/search/day")) {
                parameter("city", query.cityId)
                query.area?.takeIf { it.isNotBlank() }?.let { parameter("locality", it) }
                parameter("service", query.service.name)
                parameter("date", query.date.toString())
                query.timeOfDay?.let { parameter("timeOfDay", it.name) }
                query.minRating?.let { parameter("minRating", it) }
                query.maxPrice?.let { parameter("maxPrice", it) }
            }
        }
        results.mapNotNull { it.toResult() }.filter { it.professional.cityId == query.cityId }
    }

    override suspend fun professional(id: String, service: ServiceType, date: LocalDate): ProfessionalDetail = send {
        val day: DaySlotsDto = call(Op.PROFESSIONAL) {
            get(url("/api/v1/maids/$id/slots")) {
                parameter("service", service.name)
                parameter("date", date.toString())
            }
        }
        val professional = day.maid.toProfessional() ?: throw ApiError.NotFound("Professional")
        ProfessionalDetail(professional, service, rupees(day.price), date, day.slots.map { it.toSlot() })
    }

    override suspend fun quote(request: QuoteRequest): PriceQuote = send {
        val quote: QuoteResponseDto = call(Op.QUOTE) {
            post(url("/api/v1/quotes")) {
                jsonBody(QuoteRequestDto(request.professionalId, request.service.name, request.startAt.toString(), request.tip))
            }
        }
        quote.toQuote() ?: throw ApiError.Server(502)
    }

    override suspend fun refundPreview(customerId: String, bookingId: String): Long = send {
        val preview: CancellationDto = call(Op.CANCEL) {
            // No scope: the booking's one visit, or what's left of a weekly booking (as cancelling does).
            get(url("/api/v1/bookings/$bookingId/cancellations/preview"))
        }
        if (preview.booking.customerId != customerId) throw ApiError.NotFound("Booking") // don't reveal others' bookings
        paise(preview.totalRefunded)
    }

    override suspend fun createBooking(request: CreateBookingRequest, idempotencyKey: String): Booking = send {
        if (simulation.shouldFail(Failure.SLOT_CONFLICT)) takeSlotAsSomeoneElse(request)
        val created: BookingDto = call(Op.CREATE) {
            post(url("/api/v1/bookings")) {
                header(IDEMPOTENCY_KEY, idempotencyKey)
                jsonBody(request.toDto(request.customerId))
            }
        }
        created.toBooking() ?: throw ApiError.Server(502)
    }

    override suspend fun pay(request: PayRequest, idempotencyKey: String): PaymentResult = send {
        val details = instrumentFor(idempotencyKey, request.method, request.instrument)
        val payment: PaymentDto = try {
            call(Op.PAY) {
                post(url("/api/v1/bookings/${request.bookingId}/payments")) {
                    header(IDEMPOTENCY_KEY, idempotencyKey)
                    jsonBody(PayDto(request.method.name, details))
                }
            }
        } catch (alreadyPaid: AlreadyPaid) {
            // Paid by an earlier attempt: answer with that payment, like the built-in backend does.
            val booking = fetchBooking(request.customerId, request.bookingId)
            return@send PaymentResult(booking, booking.payment ?: throw ApiError.Server(502))
        }
        if (payment.status == "FAILED") {
            val reason = payment.failureReason
            throw ApiError.PaymentDeclined(
                when {
                    reason == null -> "Payment declined."
                    request.method == PaymentMethod.BALANCE -> sentence(reason) // "Not enough balance. ₹262.50 available for ₹600.00."
                    else -> "Payment declined: $reason."
                },
            )
        }
        val booking = fetchBooking(request.customerId, request.bookingId)
        PaymentResult(booking, payment.toPayment() ?: throw ApiError.Server(502))
    }

    override suspend fun booking(customerId: String, bookingId: String): Booking = send {
        fetchBooking(customerId, bookingId)
    }

    override suspend fun bookings(customerId: String): List<Booking> = send {
        val all: List<BookingDto> = call(Op.READ) {
            get(url("/api/v1/bookings")) { parameter("customerId", customerId) }
        }
        all.mapNotNull { it.toBooking() }.filter { it.customerId == customerId }.sortedBy { it.startAt }
    }

    override suspend fun cancel(customerId: String, bookingId: String, idempotencyKey: String, refundTo: RefundTo): Booking = send {
        fetchBooking(customerId, bookingId) // the server has no accounts: check ownership here
        val result: CancellationDto = call(Op.CANCEL) {
            post(url("/api/v1/bookings/$bookingId/cancellations")) {
                header(IDEMPOTENCY_KEY, idempotencyKey)
                jsonBody(CancelDto(refundTo = refundTo.name))
            }
        }
        // Its latest payment already says where the refund went (refundedTo).
        result.booking.toBooking() ?: throw ApiError.Server(502)
    }

    // ---------- Money ----------

    override suspend fun wallet(customerId: String): Wallet = send {
        call<WalletDto>(Op.WALLET) { get(url("/api/v1/wallet")) }.toWallet()
    }

    override suspend fun topUp(customerId: String, amount: Int, method: PaymentMethod, idempotencyKey: String): Wallet = send {
        if (method == PaymentMethod.BALANCE) throw ApiError.Invalid("method", "Top up with UPI or a card.")
        val details = instrumentFor(idempotencyKey, method)
        call<WalletDto>(Op.TOP_UP) {
            post(url("/api/v1/wallet/top-ups")) {
                sensitive(SensitiveAction.WALLET_TOP_UP)
                header(IDEMPOTENCY_KEY, idempotencyKey)
                jsonBody(TopUpDto(amount, method.name, details))
            }
        }.toWallet()
    }

    override suspend fun referral(customerId: String): ReferralStatus = send {
        call<ReferralDto>(Op.WALLET) { get(url("/api/v1/wallet/referral")) }.toStatus()
    }

    override suspend fun useReferralCode(customerId: String, code: String): Wallet = send {
        call<WalletDto>(Op.REFERRAL) {
            post(url("/api/v1/wallet/referral")) {
                sensitive(SensitiveAction.REFERRAL)
                jsonBody(ReferralCodeDto(code.trim()))
            }
        }.toWallet()
    }

    /**
     * Developer menu: is the server there? Returns how many of its professionals the app can show.
     * Bypasses the network simulation (it checks the real connection).
     */
    suspend fun checkConnection(): Int = try {
        withTimeout(requestTimeout) {
            call<List<MaidDto>>(Op.READ) { get(url("/api/v1/maids")) }.count { it.toProfessional() != null }
        }
    } catch (e: TimeoutCancellationException) {
        throw ApiError.Timeout()
    }

    // ---------- Internals ----------

    override suspend fun cities(): List<CityStatus> = send {
        call<List<CityStatusDto>>(Op.READ) { get(url("/api/v1/cities")) }.mapNotNull { it.toStatus() }
    }

    override suspend fun addresses(customerId: String): List<Address> = send {
        // The server lists oldest first; the app shows the newest first.
        call<List<AddressDto>>(Op.PLACES) { get(url("/api/v1/me/addresses")) }.mapNotNull { it.toAddress() }.reversed()
    }

    override suspend fun saveAddress(customerId: String, address: Address): Address = send {
        // The server checks the address and says what's wrong with each field.
        val body = AddressDto.of(address)
        val saved: AddressDto = call(Op.PLACES) {
            if (address.id.isBlank()) {
                post(url("/api/v1/me/addresses")) { jsonBody(body) }
            } else {
                put(url("/api/v1/me/addresses/${address.id}")) { jsonBody(body) }
            }
        }
        saved.toAddress() ?: throw ApiError.Server(502)
    }

    override suspend fun deleteAddress(customerId: String, addressId: String) = send {
        call<String>(Op.PLACES) { delete(url("/api/v1/me/addresses/$addressId")) }
        Unit
    }

    override suspend fun joinWaitlist(cityId: String?, pincode: String, mobile: String?) = send {
        call<String>(Op.PLACES) { post(url("/api/v1/waitlist")) { jsonBody(WaitlistDto(cityId, pincode.trim(), mobile)) } }
        Unit
    }

    // ---------- Store: server-driven screens and the cart (docs/SERVER_DRIVEN_API.md) ----------

    override suspend fun bootstrap(): Bootstrap = send {
        call(Op.STORE) { get(url("/api/v1/app/bootstrap")) { parameter("app", "customer") } }
    }

    override suspend fun release(installed: InstalledApp): AppRelease = send {
        call(Op.STORE) {
            get(url("/api/v1/app/version")) {
                parameter("app", installed.app.wire)
                parameter("platform", installed.platform.wire)
                parameter("version", installed.version)
                parameter("build", installed.build)
            }
        }
    }

    override suspend fun catalogue(cityId: String): Catalogue = send {
        call(Op.STORE) { get(url("/api/v1/catalogue")) { parameter("city", cityId) } }
    }

    override suspend fun home(cityId: String, addressId: String?): HomeContent = send {
        call(Op.STORE) {
            get(url("/api/v1/app/home")) {
                parameter("city", cityId)
                addressId?.takeIf { it.isNotBlank() }?.let { parameter("addressId", it) }
            }
        }
    }

    override suspend fun resolvePlace(query: PlaceQuery): ResolvedPlace = send {
        call(Op.PLACES) { post(url("/api/v1/places/resolve")) { jsonBody(query) } }
    }

    override suspend fun quote(request: CartRequest): CartQuote = send {
        call(Op.CART) { post(url("/api/v1/cart/quote")) { jsonBody(request) } }
    }

    override suspend fun slots(request: CartRequest): CartSlots = send {
        call(Op.CART) { post(url("/api/v1/cart/slots")) { jsonBody(request) } }
    }

    override suspend fun book(request: CartBookingRequest, idempotencyKey: String): Booking = send {
        val booked: BookingDto = call(Op.CART) {
            post(url("/api/v1/cart/bookings")) {
                header(IDEMPOTENCY_KEY, idempotencyKey)
                jsonBody(request)
            }
        }
        booked.toBooking() ?: throw ApiError.Server(502)
    }

    override suspend fun coupons(): List<CouponOffer> = send {
        call(Op.STORE) { get(url("/api/v1/coupons")) }
    }

    override suspend fun pass(): PassInfo = send {
        call(Op.PASS) { get(url("/api/v1/pass")) }
    }

    override suspend fun buyPass(method: PaymentMethod, idempotencyKey: String): PassInfo = send {
        val details = instrumentFor(idempotencyKey, method)
        call(Op.PASS) {
            post(url("/api/v1/pass")) {
                header(IDEMPOTENCY_KEY, idempotencyKey)
                jsonBody(PayDto(method.name, details))
            }
        }
    }

    // ---------- Account, gift cards, ratings and favourites ----------

    override suspend fun deletionCheck(): DeletionCheck = send {
        call<DeletionDto>(Op.ACCOUNT) { get(url("/api/v1/me/deletion")) }.toCheck()
    }

    override suspend fun deleteAccount() = send {
        call<kotlinx.serialization.json.JsonObject>(Op.ACCOUNT) {
            delete(url("/api/v1/me")) { jsonBody(ConfirmDto(DELETE_CONFIRM_WORD)) }
        }
        Unit
    }

    override suspend fun giftCards(): GiftCards = send {
        call(Op.GIFT_CARD) { get(url("/api/v1/gift-cards")) }
    }

    override suspend fun buyGiftCard(amount: Int, method: PaymentMethod, idempotencyKey: String): GiftCard = send {
        if (method == PaymentMethod.BALANCE) throw ApiError.Invalid("method", "Pay for a gift card with UPI or a card.")
        val details = instrumentFor(idempotencyKey, method)
        call(Op.GIFT_CARD) {
            post(url("/api/v1/gift-cards")) {
                sensitive(SensitiveAction.GIFT_CARD_BUY)
                header(IDEMPOTENCY_KEY, idempotencyKey)
                jsonBody(GiftCardBuyDto(amount, method.name, details))
            }
        }
    }

    override suspend fun redeemGiftCard(code: String): Wallet = send {
        call<WalletDto>(Op.GIFT_CARD) {
            post(url("/api/v1/gift-cards/redeem")) { jsonBody(ReferralCodeDto(code.trim())) }
        }.toWallet()
    }

    override suspend fun bookingRatings(bookingId: String): BookingRatings = send {
        call(Op.RATING) { get(url("/api/v1/bookings/$bookingId/rating")) }
    }

    override suspend fun pendingRatings(): List<PendingRating> = send {
        call(Op.RATING) { get(url("/api/v1/me/ratings/pending")) }
    }

    override suspend fun rateVisit(bookingId: String, occurrenceId: String, stars: Int, tags: List<String>, comment: String) = send {
        call<kotlinx.serialization.json.JsonObject>(Op.RATING) {
            post(url("/api/v1/bookings/$bookingId/occurrences/$occurrenceId/rating")) {
                jsonBody(RateVisitDto(stars, tags, comment.trim()))
            }
        }
        Unit
    }

    override suspend fun favourites(): List<FavouritePro> = send {
        call(Op.FAVOURITE) { get(url("/api/v1/me/favourites")) }
    }

    override suspend fun setFavourite(maidId: String, favourite: Boolean): List<FavouritePro> = send {
        call(Op.FAVOURITE) {
            if (favourite) put(url("/api/v1/me/favourites/$maidId")) else delete(url("/api/v1/me/favourites/$maidId"))
        }
    }

    override fun imageUrl(path: String?): String? = when {
        path.isNullOrBlank() -> null
        path.startsWith("http://") || path.startsWith("https://") -> path
        else -> url(if (path.startsWith("/")) path else "/$path")
    }

    private suspend fun fetchBooking(customerId: String, bookingId: String): Booking {
        val dto: BookingDto = call(Op.READ) { get(url("/api/v1/bookings/$bookingId")) }
        if (dto.customerId != customerId) throw ApiError.NotFound("Booking") // don't reveal others' bookings
        return dto.toBooking() ?: throw ApiError.NotFound("Booking")
    }

    /** Developer menu "slot conflict": another customer books and pays for the slot first. */
    private suspend fun takeSlotAsSomeoneElse(request: CreateBookingRequest) {
        runCatching {
            val theirs: BookingDto = call(Op.CREATE) {
                post(url("/api/v1/bookings")) {
                    jsonBody(
                        request.copy(customer = request.customer.copy(name = "Another customer", mobile = "9000000000"))
                            .toDto(customerId = SOMEONE_ELSE),
                    )
                }
            }
            call<PaymentDto>(Op.PAY) {
                post(url("/api/v1/bookings/${theirs.id}/payments")) {
                    header(IDEMPOTENCY_KEY, "someone-else-${theirs.id}")
                    jsonBody(PayDto("UPI", mapOf("vpa" to "someone.else@okbank")))
                }
            }
        }
    }

    private suspend fun instrumentFor(key: String, method: PaymentMethod, chosen: PaymentInstrument? = null): Map<String, String> =
        instrumentsLock.withLock {
            instruments.getOrPut(key) {
                // The card or UPI page's choice: only ever a demo token (PaymentInstrument can't hold anything else).
                if (chosen != null && chosen.method == method) return@getOrPut chosen.details
                val decline = simulation.shouldFail(Failure.PAYMENT_DECLINED)
                when (method) {
                    PaymentMethod.UPI -> mapOf("vpa" to if (decline) "decline@okbank" else DEMO_UPI_ID)
                    PaymentMethod.CARD -> mapOf("cardToken" to if (decline) "tok_decline" else DEMO_CARD_TOKEN)
                    PaymentMethod.BALANCE -> emptyMap() // the server pays from the signed-in customer's balance
                }
            }
        }

    private fun CreateBookingRequest.toDto(customerId: String) = CreateBookingDto(
        maidId = professionalId,
        customerId = customerId,
        type = "SCHEDULED",
        service = service.name,
        start = startAt.toString(),
        end = (startAt + Booking.VISIT_LENGTH).toString(),
        customer = CustomerDto(customer.name, customer.mobile, customer.address),
        tip = tip,
    )

    private fun url(path: String) = baseUrl().trimEnd('/') + path

    /** The client with the session token on every request; the same client when signed out. */
    private val authorised by lazy {
        client.config {
            defaultRequest { token()?.let { header(AUTHORIZATION, "Bearer $it") } }
        }
    }

    private fun HttpClient.withToken(): HttpClient = authorised

    private inline fun <reified T> HttpRequestBuilder.jsonBody(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    /** Applies the client timeout to the whole call, simulation included, as the built-in backend does. */
    private suspend fun <T> send(work: suspend () -> T): T = try {
        withTimeout(requestTimeout) { network.call(work) }
    } catch (e: TimeoutCancellationException) {
        throw ApiError.Timeout()
    }

    /** One HTTP exchange: transport failures, error statuses and unreadable bodies all become [ApiError]s. */
    private suspend inline fun <reified T> call(op: Op, perform: HttpClient.() -> HttpResponse): T {
        val response = try {
            client.withToken().perform()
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
        if (!response.status.isSuccess()) throw problem(response, op)
        return try {
            response.body<T>()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiError.Server(502) // something answered, but not the maid-booking server we know
        }
    }

    private suspend fun problem(response: HttpResponse, op: Op): Exception {
        val status = response.status.value
        val body = runCatching { response.body<ProblemDto>() }.getOrNull() ?: ProblemDto()
        // Every 400 names its fields: {field: message}. A booking form's contact fields arrive as "customer.mobile".
        val fields = body.errors.orEmpty().mapKeys { (key, _) -> key.removePrefix("customer.") }
        if (status == 400 && fields.isNotEmpty()) {
            val (field, message) = fields.entries.first()
            return ApiError.Invalid(field, body.detail?.takeIf { it.isNotBlank() } ?: message, fields)
        }
        return ServerErrors.map(status, body.code, body.detail, op, body.retryAfterSeconds)
    }

    companion object {
        const val IDEMPOTENCY_KEY = "Idempotency-Key"
        const val AUTHORIZATION = "Authorization"

        /** Simulated instruments: never real payment details. The server's mock gateway approves these. */
        const val DEMO_UPI_ID = "maidondemand.demo@okbank"
        const val DEMO_CARD_TOKEN = "tok_visa_4242"

        const val SOMEONE_ELSE = "someone-else"
        private val CONNECT_TIMEOUT = 4.seconds
        private val PROBLEM_JSON = ContentType("application", "problem+json")
    }
}

/** Which call failed: the same server answer means different things to different screens. */
internal enum class Op {
    AUTH, SEARCH, PROFESSIONAL, QUOTE, CREATE, PAY, READ, CANCEL, WALLET, TOP_UP, REFERRAL, PLACES, STORE, CART, PASS,
    ACCOUNT, GIFT_CARD, RATING, FAVOURITE,
}

/** The payment was already made by an earlier attempt. Handled inside [HttpMaidApi.pay]. */
internal class AlreadyPaid : Exception()

/** The server's status + problem code, as the app's [ApiError]s. */
internal object ServerErrors {
    fun map(status: Int, code: String?, detail: String?, op: Op, retryAfterSeconds: Long? = null): Exception {
        val message = detail?.takeIf { it.isNotBlank() } ?: "The request was refused (error $status)."
        return when {
            op == Op.AUTH && status == 409 -> ApiError.Invalid("code", sentence(message))
            op == Op.AUTH && status == 404 -> ApiError.Invalid("mobile", "This number has no account here.")
            status == 400 -> ApiError.Invalid(fieldOf(op), message)
            status == 401 -> ApiError.Unauthorized()
            // Someone else's booking: say "not found", as the server's 404 would, and reveal nothing.
            status == 403 && code == "NOT_YOURS" -> ApiError.NotFound(notFoundWhat(op))
            status == 403 -> ApiError.Forbidden(sentence(message))
            status == 404 -> ApiError.NotFound(notFoundWhat(op))
            status == 409 -> conflict(code, message, op)
            status == 429 -> ApiError.RateLimited(retryAfterSeconds ?: 30, sentence(message))
            else -> ApiError.Server(status)
        }
    }

    private fun notFoundWhat(op: Op) = when (op) {
        Op.SEARCH, Op.PROFESSIONAL, Op.QUOTE, Op.FAVOURITE -> "Professional"
        Op.PLACES, Op.STORE -> "Address" // the store's only id is the address the home screen is for
        else -> "Booking"
    }

    private fun conflict(code: String?, message: String, op: Op): Exception = when (code) {
        // Nobody free for this visit (or Instant is closed): the customer picks another time.
        "SLOT_UNAVAILABLE", "NO_PROFESSIONAL", "INSTANT_UNAVAILABLE" -> ApiError.SlotUnavailable()
        "BOOST_NEEDED" -> ApiError.BoostNeeded(sentence(message))
        "HOLD_EXPIRED" -> if (op == Op.CANCEL) ApiError.NotCancellable(CancelDenial.NOT_ACTIVE) else ApiError.HoldExpired()
        "ALREADY_CANCELLED" -> if (op == Op.CANCEL) {
            ApiError.NotCancellable(CancelDenial.ALREADY_CANCELLED)
        } else {
            ApiError.Invalid("booking", "This booking was cancelled.")
        }
        "ALREADY_STARTED", "ALREADY_ENDED", "NOTHING_TO_CANCEL" -> ApiError.NotCancellable(CancelDenial.ALREADY_STARTED)
        // NOTHING_TO_PAY: every visit of a weekly booking was paid by an earlier attempt.
        "ALREADY_PAID", "NOTHING_TO_PAY" -> if (op == Op.PAY) AlreadyPaid() else ApiError.Invalid("booking", message)
        "PASS_ALREADY_ACTIVE", "PASS_UNAVAILABLE" -> ApiError.Invalid("pass", sentence(message))
        "PAYMENT_DECLINED" -> ApiError.PaymentDeclined(sentence(message))
        "ALREADY_REFERRED", "NOT_NEW_CUSTOMER" -> ApiError.Invalid("code", sentence(message))
        "ADDRESS_LIMIT" -> ApiError.Invalid("address", sentence(message))
        "GIFT_CARD_USED", "GIFT_CARD_EXPIRED" -> ApiError.Invalid("code", sentence(message))
        "ALREADY_RATED", "RATING_CLOSED", "VISIT_NOT_COMPLETED" -> ApiError.Invalid("rating", sentence(message))
        "NOT_YOUR_PROFESSIONAL", "FAVOURITES_FULL" -> ApiError.Invalid("favourite", sentence(message))
        "DELETION_BLOCKED" -> ApiError.Invalid("confirm", sentence(message))
        // The first request with this key is still running on the server: worth asking again shortly.
        "IDEMPOTENCY_IN_PROGRESS" -> ApiError.Server(409)
        "IDEMPOTENCY_CONFLICT" -> ApiError.IdempotencyMismatch()
        else -> ApiError.Invalid("booking", message)
    }

    /**
     * Which part of the screen a 400 without field names is about. Decided by the call alone, never by the
     * wording of the message: the server may reword it at any time. A 400 that names its fields doesn't get here.
     */
    private fun fieldOf(op: Op): String = when (op) {
        Op.QUOTE, Op.CREATE -> "slot"
        Op.TOP_UP -> "amount"
        Op.REFERRAL, Op.GIFT_CARD -> "code"
        Op.RATING -> "rating"
        Op.ACCOUNT -> "confirm"
        Op.PLACES -> "address"
        Op.PROFESSIONAL, Op.SEARCH -> "date"
        else -> "request"
    }
}
