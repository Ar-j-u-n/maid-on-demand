package com.maidondemand.builtin

import com.maidondemand.core.simulation.SimulatedNetwork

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
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.datetime.LocalDate

/**
 * The built-in backend's [MaidApi]: what is an HTTP client against the server, here a call through the [Wire] to the
 * [BuiltInServer].
 */
class BuiltInMaidApi(
    private val server: BuiltInServer,
    private val wire: Wire,
) : MaidApi {

    /** As before the [Wire] was shared: the network and the client's timeout. */
    constructor(server: BuiltInServer, network: SimulatedNetwork, requestTimeout: Duration = 7.seconds) :
        this(server, Wire(network, requestTimeout))

    override suspend fun requestCode(mobile: String): CodeChallenge = send { server.requestCode(mobile) }
    override suspend fun verifyCode(challenge: CodeChallenge, code: String): Session =
        send { server.verifyCode(challenge.id, code) }
    override suspend fun signOut(session: Session) = Unit // no server-side session to end
    override suspend fun search(query: SearchQuery): List<SearchResult> = send { server.search(query) }
    override suspend fun professional(id: String, service: ServiceType, date: LocalDate): ProfessionalDetail =
        send { server.professional(id, service, date) }
    override suspend fun quote(request: QuoteRequest): PriceQuote = send { server.quote(request) }
    override suspend fun refundPreview(customerId: String, bookingId: String): Long =
        send { server.refundPreviewPaise(customerId, bookingId) }

    override suspend fun createBooking(request: CreateBookingRequest, idempotencyKey: String): Booking =
        send { server.createBooking(request, idempotencyKey) }

    override suspend fun pay(request: PayRequest, idempotencyKey: String): PaymentResult =
        send { server.pay(request, idempotencyKey) }

    override suspend fun booking(customerId: String, bookingId: String): Booking = send { server.booking(customerId, bookingId) }
    override suspend fun bookings(customerId: String): List<Booking> = send { server.bookings(customerId) }
    override suspend fun cancel(customerId: String, bookingId: String, idempotencyKey: String, refundTo: RefundTo): Booking =
        send { server.cancel(customerId, bookingId, idempotencyKey, refundTo) }

    override suspend fun wallet(customerId: String): Wallet = send { server.wallet(customerId) }
    override suspend fun topUp(customerId: String, amount: Int, method: PaymentMethod, idempotencyKey: String): Wallet =
        send { server.topUp(customerId, amount, method, idempotencyKey) }
    override suspend fun referral(customerId: String): ReferralStatus = send { server.referral(customerId) }
    override suspend fun useReferralCode(customerId: String, code: String): Wallet =
        send { server.useReferralCode(customerId, code) }

    override suspend fun cities(): List<CityStatus> = send { server.cities() }
    override suspend fun addresses(customerId: String): List<Address> = send { server.addresses(customerId) }
    override suspend fun saveAddress(customerId: String, address: Address): Address = send { server.saveAddress(customerId, address) }
    override suspend fun deleteAddress(customerId: String, addressId: String) = send { server.deleteAddress(customerId, addressId) }
    override suspend fun joinWaitlist(cityId: String?, pincode: String, mobile: String?) =
        send { server.joinWaitlist(cityId, pincode, mobile) }

    private suspend fun <T> send(work: suspend () -> T): T = wire.send(work)
}
