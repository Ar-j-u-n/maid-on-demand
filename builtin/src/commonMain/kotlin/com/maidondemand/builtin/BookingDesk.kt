package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.input.Validation
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PaymentStatus
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.simulation.Failure
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.store.BookingDisplay
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime

/**
 * Holding a visit for a customer, unpaid, until they pay or the hold lapses: one professional's slot
 * ([createBooking]) or a priced cart visit with the first professional free for it ([bookCart]). Each hold is
 * idempotent per key and comes with the start code the customer gives the professional at the door.
 *
 * Also how bookings move on with time alone ([expireHolds]): a bank-pending payment is answered, an unpaid hold
 * lapses, and a friend's referral reward falls due.
 *
 * Not locked itself: [BuiltInServer] calls it with its lock held.
 */
internal class BookingDesk(
    private val records: ServerRecords,
    private val diary: Diary,
    private val money: MoneyDesk,
    private val rules: SlotRules,
    private val clock: AppClock,
    private val ids: IdGenerator,
    private val simulation: SimulationController,
    private val professionals: List<Professional>,
    private val business: BusinessRules,
    private val holdDuration: Duration,
) {
    private val state get() = records.state

    fun createBooking(request: CreateBookingRequest, key: String): Booking {
        val fingerprint = "create|${request.customerId}|${request.professionalId}|${request.service}|" +
            "${request.startAt.toEpochMilliseconds()}|${request.customer}|${request.tip}"
        records.idempotent(key, fingerprint)?.let { return records.out(records.bookingById(it.bookingId)) }

        val customer = validate(request.customer)
        val pro = professionals.find { it.id == request.professionalId } ?: throw ApiError.NotFound("Professional")
        val price = pro.priceFor(request.service)
            ?: throw ApiError.Invalid("service", "${pro.name} doesn't offer ${request.service.label}.")
        business.tipProblem(request.tip)?.let { throw ApiError.Invalid("tip", it) }
        val now = clock.now()
        rules.problemWith(request.startAt, now)?.let { throw ApiError.Invalid("slot", it.message) }
        val date = request.startAt.toLocalDateTime(clock.zone).date
        if (rules.candidateStarts(pro, date).none { it == request.startAt }) {
            throw ApiError.Invalid("slot", "${pro.name} isn't working at that time.")
        }
        if (simulation.shouldFail(Failure.SLOT_CONFLICT)) {
            // Someone else books it first: really take the slot, so it also disappears from listings.
            records.save(state.copy(bookings = state.bookings + ghostBooking(pro, request.service, request.startAt, 60, now, price * 100L)))
        }
        if (diary.isTaken(pro.id, request.startAt)) throw ApiError.SlotUnavailable()
        val surcharge = business.surchargeFor(request.startAt, clock.zone)?.amount ?: 0

        val booking = Booking(
            id = ids.bookingId(),
            customerId = request.customerId,
            professionalId = pro.id,
            professionalName = pro.name,
            area = pro.area,
            cityId = pro.cityId,
            service = request.service,
            startAt = request.startAt,
            pricePaise = (price + surcharge + request.tip) * 100L,
            surchargePaise = surcharge * 100L,
            tipPaise = request.tip * 100L,
            ruleVersion = business.version,
            customer = customer,
            status = BookingStatus.PENDING_PAYMENT,
            createdAt = now,
            holdExpiresAt = now + holdDuration,
            startCode = newStartCode(),
        )
        records.save(
            state.copy(
                bookings = state.bookings + booking,
                idempotency = state.idempotency + (key to IdempotencyRecord(fingerprint, booking.id)),
            ),
        )
        return records.out(booking)
    }

    /**
     * Holds a cart visit for the customer, unpaid, with the first of [BuiltInServer.CartVisit.candidates] who is free
     * for all of it (no one free: [ApiError.SlotUnavailable]). Idempotent per [key], like [createBooking].
     */
    fun bookCart(visit: BuiltInServer.CartVisit, fingerprint: String, key: String): Booking {
        records.idempotent(key, fingerprint)?.let { return records.out(records.bookingById(it.bookingId)) }
        val now = clock.now()
        val end = visit.start + visit.minutes.minutes
        val free = { pro: Professional -> diary.isFree(pro, visit.freeFrom, visit.start, end) }
        if (simulation.shouldFail(Failure.SLOT_CONFLICT)) {
            // Someone else books the first free professional just before: really take them, as with createBooking.
            visit.candidates.firstOrNull(free)?.let { taken ->
                records.save(state.copy(bookings = state.bookings + ghostBooking(taken, visit.service, visit.start, visit.minutes, now)))
            }
        }
        val pro = visit.candidates.firstOrNull(free) ?: throw ApiError.SlotUnavailable()
        val id = ids.bookingId()
        val booking = Booking(
            id = id,
            customerId = visit.customerId,
            professionalId = pro.id,
            professionalName = pro.name,
            area = pro.area,
            cityId = pro.cityId,
            service = visit.service,
            startAt = visit.start,
            pricePaise = visit.pricePaise,
            surchargePaise = visit.surchargePaise,
            tipPaise = visit.tipPaise,
            ruleVersion = business.version,
            customer = visit.customer,
            status = BookingStatus.PENDING_PAYMENT,
            createdAt = now,
            holdExpiresAt = now + holdDuration,
            startCode = newStartCode(),
            tasks = visit.tasks,
            display = BookingDisplay(title = visit.title, image = visit.image, reference = Labels.reference(id)),
            minutes = visit.minutes,
            discountPaise = visit.discountPaise,
            discountLabel = visit.discountLabel,
        )
        records.save(
            state.copy(
                bookings = state.bookings + booking,
                idempotency = state.idempotency + (key to IdempotencyRecord(fingerprint, booking.id)),
            ),
        )
        return records.out(booking)
    }

    fun booking(customerId: String, bookingId: String): Booking = records.out(records.ownBooking(customerId, bookingId))

    /** The customer's bookings, earliest visit first. */
    fun bookings(customerId: String): List<Booking> =
        state.bookings.filter { it.customerId == customerId }.sortedBy { it.startAt }.map(records::out)

    /** Resolves bank-pending payments whose time has come, expires holds that ran out unpaid, then settles referrals. */
    fun expireHolds() {
        val now = clock.now()
        var changed = false
        var pending = state.pendingPayments
        val bookings = state.bookings.map { booking ->
            var b = booking
            val payment = b.payment
            if (payment != null && payment.status == PaymentStatus.PENDING) {
                val resolveAt = pending[payment.id]?.let(Instant::fromEpochMilliseconds)
                if (resolveAt == null || now >= resolveAt) {
                    b = BookingTransitions.apply(b.copy(payment = payment.copy(status = PaymentStatus.SUCCEEDED)), BookingEvent.PAYMENT_SUCCEEDED)
                    pending = pending - payment.id
                    changed = true
                }
            }
            if (b.status == BookingStatus.PENDING_PAYMENT && !b.holdsSlot(now)) {
                b = BookingTransitions.apply(b, BookingEvent.HOLD_EXPIRED)
                changed = true
            }
            b
        }
        val settled = money.settleReferrals(bookings, now)
        if (changed || settled != null) {
            records.save(
                state.copy(
                    bookings = bookings,
                    pendingPayments = pending,
                    referrals = settled?.first ?: state.referrals,
                    ledger = settled?.second ?: state.ledger,
                ),
            )
        }
    }

    private fun validate(details: CustomerDetails): CustomerDetails {
        Validation.nameError(details.name)?.let { throw ApiError.Invalid("name", it) }
        Validation.addressError(details.address)?.let { throw ApiError.Invalid("address", it) }
        val mobile = Validation.normalizeMobile(details.mobile)
            ?: throw ApiError.Invalid("mobile", "Enter a valid 10-digit Indian mobile number.")
        return CustomerDetails(details.name.trim(), mobile, details.address.trim())
    }

    /** The four digits the customer reads out at the door, so the professional can start the visit. */
    private fun newStartCode(): String = (1000 + kotlin.random.Random.nextInt(9000)).toString()

    /** Another customer's paid visit with [pro], for the developer menu's slot conflict. */
    private fun ghostBooking(pro: Professional, service: ServiceType, start: Instant, minutes: Int, now: Instant, pricePaise: Long = 0) = Booking(
        id = ids.bookingId(),
        customerId = "someone-else",
        professionalId = pro.id,
        professionalName = pro.name,
        area = pro.area,
        cityId = pro.cityId,
        service = service,
        startAt = start,
        minutes = minutes,
        pricePaise = pricePaise,
        customer = CustomerDetails("Another customer", "9000000000", "Elsewhere in ${pro.city.name}"),
        status = BookingStatus.CONFIRMED,
        createdAt = now,
        holdExpiresAt = now,
    )
}
