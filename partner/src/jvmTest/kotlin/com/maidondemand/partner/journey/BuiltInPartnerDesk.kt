package com.maidondemand.partner.journey

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.VisitChangesApi
import com.maidondemand.core.changes.VisitProgress
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.VisitPhoto
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.partner.Handover
import com.maidondemand.core.partner.Job
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.core.partner.PartnerHome
import com.maidondemand.core.partner.PartnerSession
import com.maidondemand.core.partner.PartnerSignIn
import com.maidondemand.core.partner.PartnerStage
import com.maidondemand.core.time.AppClock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * The partner side of the built-in backend, for the partner app's journey tests only. The built-in backend ships just
 * the customer API (the real partner app always talks to the maid-booking server), so this desk stands in for the
 * server's partner endpoints: one approved [professional], signed in with any number and the demo code, and the visits
 * customers booked with them on the built-in backend ([offer]). The booking itself (who, when, what it pays, its start
 * code) is read from [customers] every time; only what the professional did is kept here.
 *
 * It follows the server's rules for the steps the journey takes (accept, on my way, arrived, the before photos, the
 * start code) and its errors, as `HttpPartnerApi` maps them: at least [MIN_PHOTOS] before photo, taken between
 * "I've arrived" and the start code, at most [MAX_PHOTOS]. Anything else the partner API offers is not part of a
 * journey test and fails.
 */
class BuiltInPartnerDesk(
    private val customers: MaidApi,
    private val professional: Professional,
    private val clock: AppClock,
) : PartnerApi, VisitChangesApi {

    /** What the professional has done about one visit. */
    private class Visit(
        val customerId: String,
        val bookingId: String,
        var decision: PartnerDecision = PartnerDecision.PENDING,
        var onTheWayAt: Instant? = null,
        var arrivedAt: Instant? = null,
        var startedAt: Instant? = null,
        var photos: VisitPhotos = VisitPhotos(minBefore = MIN_PHOTOS, minAfter = MIN_PHOTOS, maxPerKind = MAX_PHOTOS),
    )

    private val visits = mutableListOf<Visit>()
    private var photoIds = 0

    private var signedInMobile: String? = null

    /** A paid booking with [professional] reaches their Jobs as a new request. */
    fun offer(booking: Booking) {
        require(booking.professionalId == professional.id && booking.status == BookingStatus.CONFIRMED) { "Not a paid booking with ${professional.id}: $booking" }
        visits += Visit(booking.customerId, booking.id)
    }

    /** Whether the visit has started, as the server would now say. */
    fun started(bookingId: String): Boolean = visit(bookingId).startedAt != null

    // ---- Sign-in ----

    override suspend fun requestCode(mobile: String): CodeChallenge = CodeChallenge("partner-otp", mobile, clock.now() + 30.seconds)

    override suspend fun verifyCode(challenge: CodeChallenge, code: String): PartnerSignIn {
        if (code != DEMO_SIGN_IN_CODE) throw ApiError.Invalid("code", "Wrong code. Check the SMS and try again.")
        signedInMobile = challenge.mobile
        return PartnerSignIn(token = "partner-token", mobile = challenge.mobile, session = session())
    }

    override suspend fun signOut(token: String) {
        signedInMobile = null
    }

    override suspend fun home(): PartnerHome =
        PartnerHome(PartnerStage.APPROVED, note = null, appliedAt = null, mobile = session().mobile, profile = session(), gender = null)

    override suspend fun profile(maidId: String): PartnerSession = session()

    private fun session() = PartnerSession(professional, checkNotNull(signedInMobile) { "Not signed in" })

    // ---- Jobs ----

    override suspend fun jobs(maidId: String): List<Job> = visits.filter { maidId == professional.id }.map { it.toJob() }

    override suspend fun accept(bookingId: String) {
        visit(bookingId).decision = PartnerDecision.ACCEPTED
    }

    override suspend fun start(bookingId: String, visitId: String, code: String) {
        val visit = visit(bookingId)
        val job = visit.toJob()
        when {
            visit.decision != PartnerDecision.ACCEPTED -> throw ApiError.Invalid("visit", "Accept the visit before starting it.")
            !job.canStart(clock.now(), arrived = visit.arrivedAt != null) ->
                throw ApiError.Invalid("visit", "Tap I've arrived first, or wait until 15 minutes before the visit.")
            code != booking(visit).startCode -> throw ApiError.Invalid("code", WRONG_START_CODE)
            visit.startedAt == null && visit.photos.needed(PhotoKind.BEFORE) > 0 ->
                throw ApiError.Invalid("photos", "Take at least $MIN_PHOTOS before photo, then enter the start code.")
        }
        visit.startedAt = visit.startedAt ?: clock.now()
    }

    // ---- Before photos ----

    override suspend fun uploadVisitPhoto(
        bookingId: String,
        visitId: String,
        kind: PhotoKind,
        picture: ByteArray,
        at: LocationReading?,
    ): VisitPhotos {
        val visit = visit(bookingId)
        val now = when (kind) {
            PhotoKind.BEFORE -> visit.arrivedAt != null && visit.startedAt == null
            PhotoKind.AFTER -> visit.startedAt != null
        }
        if (!now) throw ApiError.Invalid("photos", "Before photos are taken after I've arrived and before the start code.")
        if (!visit.photos.hasRoom(kind)) throw ApiError.Invalid("photos", "You've taken $MAX_PHOTOS. Remove one to take another.")
        val photo = VisitPhoto("photo-${++photoIds}", kind, "https://photos.test/photo-$photoIds.jpg", clock.now())
        visit.photos = visit.photos.with(photo)
        return visit.photos
    }

    override suspend fun deleteVisitPhoto(bookingId: String, visitId: String, photoId: String): VisitPhotos =
        visit(bookingId).run {
            photos = photos.without(photoId)
            photos
        }

    // ---- On my way, arrived ----

    override suspend fun changes(bookingId: String): BookingChanges = visit(bookingId).changes()

    override suspend fun onTheWay(bookingId: String, visitId: String, at: LocationReading?): BookingChanges = visit(bookingId).run {
        onTheWayAt = onTheWayAt ?: clock.now()
        changes()
    }

    override suspend fun arrived(bookingId: String, visitId: String, at: LocationReading?): BookingChanges = visit(bookingId).run {
        arrivedAt = arrivedAt ?: clock.now()
        changes()
    }

    private fun Visit.changes(): BookingChanges {
        val step = when {
            startedAt != null -> return BookingChanges.NONE // the trip is over once the visit starts
            arrivedAt != null -> ProgressStep.ARRIVED
            onTheWayAt != null -> ProgressStep.ON_THE_WAY
            else -> return BookingChanges.NONE
        }
        return BookingChanges(progress = listOf(VisitProgress(bookingId, step, step.name, onTheWayAt, arrivedAt)))
    }

    // ---- Not part of a journey test ----

    override suspend fun decline(bookingId: String): Handover = notInJourney()
    override suspend fun release(bookingId: String): Handover = notInJourney()
    override suspend fun complete(bookingId: String, visitId: String) = notInJourney()
    override suspend fun updateSchedule(maidId: String, schedule: com.maidondemand.core.partner.WorkSchedule) = notInJourney()
    override suspend fun apply(application: com.maidondemand.core.partner.PartnerApplication) = notInJourney()
    override suspend fun statement(maidId: String) = notInJourney()
    override suspend fun withdraw(maidId: String, amountPaise: Long, key: String) = notInJourney()
    override suspend fun deletionCheck() = notInJourney()
    override suspend fun deleteAccount() = notInJourney()
    override suspend fun papers() = notInJourney()
    override suspend fun uploadIdPhoto(bytes: ByteArray, contentType: String) = notInJourney()
    override suspend fun setReferences(references: List<com.maidondemand.core.partner.PartnerReference>) = notInJourney()
    override suspend fun upiId(maidId: String) = notInJourney()
    override suspend fun setUpiId(maidId: String, upiId: String) = notInJourney()
    override suspend fun sendLocation(
        bookingId: String,
        visitId: String,
        lat: Double,
        lng: Double,
        accuracyMeters: Double?,
        mocked: Boolean,
    ) = notInJourney()
    override suspend fun acceptExtension(bookingId: String, extensionId: String) = notInJourney()
    override suspend fun declineExtension(bookingId: String, extensionId: String) = notInJourney()

    private fun notInJourney(): Nothing = throw UnsupportedOperationException("Not part of the partner journey tests")

    // ---- The booking, from the customer side ----

    private fun visit(bookingId: String): Visit = visits.firstOrNull { it.bookingId == bookingId } ?: throw ApiError.NotFound("Job")

    private suspend fun booking(visit: Visit): Booking = customers.booking(visit.customerId, visit.bookingId)

    private suspend fun Visit.toJob(): Job {
        val booking = booking(this)
        return Job(
            bookingId = booking.id,
            visitId = booking.id,
            service = booking.service,
            start = booking.startAt,
            end = booking.endAt,
            pricePaise = booking.pricePaise,
            payoutPaise = booking.pricePaise * (100 - COMMISSION_PERCENT) / 100,
            bookingStatus = booking.status,
            cancelled = booking.status == BookingStatus.CANCELLED,
            decision = decision,
            visit = if (startedAt != null) VisitStatus.IN_PROGRESS else VisitStatus.SCHEDULED,
            startedAt = startedAt,
            completedAt = null,
            customer = booking.customer,
            createdAt = booking.createdAt,
            tasks = booking.tasks,
            photos = photos,
        )
    }

    companion object {
        /** The server's commission: the professional earns the price less this. */
        const val COMMISSION_PERCENT = 20

        /** Before photos needed for the start code, as the server's default `visit-photos.min-before`. */
        const val MIN_PHOTOS = 1

        /** Photos of each kind allowed, as the server's default `visit-photos.max-per-kind`. */
        const val MAX_PHOTOS = 4

        /** What the app says for a wrong start code (the server's WRONG_START_CODE, as `HttpPartnerApi` words it). */
        const val WRONG_START_CODE = "That code doesn't match. Ask the customer to read it again."
    }
}
