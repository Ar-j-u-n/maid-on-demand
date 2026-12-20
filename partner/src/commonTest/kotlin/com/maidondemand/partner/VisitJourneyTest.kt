package com.maidondemand.partner

import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.VisitProgress
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.VisitPhoto
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.partner.Job
import com.maidondemand.core.store.LatLng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** The visit page's one next step, the journey it shows, and directions to the customer. */
class VisitJourneyTest {

    private val start = Instant.parse("2026-12-22T04:30:00Z")

    private fun job(
        decision: PartnerDecision = PartnerDecision.ACCEPTED,
        visit: VisitStatus = VisitStatus.SCHEDULED,
        cancelled: Boolean = false,
    ) = Job(
        bookingId = "bk-1", visitId = "occ-1", service = ServiceType.CLEANING, start = start, end = start + 1.hours,
        pricePaise = 44_900, payoutPaise = 35_920, bookingStatus = BookingStatus.CONFIRMED, cancelled = cancelled,
        decision = decision, visit = visit,
        startedAt = if (visit != VisitStatus.SCHEDULED) start else null,
        completedAt = if (visit == VisitStatus.COMPLETED) start + 1.hours else null,
        customer = CustomerDetails("Priya Sharma", "9876543210", "12 CMH Road, Indiranagar, Bengaluru"),
        createdAt = start - 1.hours,
    )

    private fun progress(step: ProgressStep) = VisitProgress(
        "occ-1", step, step.name,
        onTheWayAt = (start - 30.minutes).takeIf { step != ProgressStep.NONE },
        arrivedAt = (start - 2.minutes).takeIf { step == ProgressStep.ARRIVED },
    )

    @Test
    fun eachStageHasOneNextStep() {
        assertEquals(NextStep.ANSWER, nextStep(job(decision = PartnerDecision.PENDING), null))
        assertEquals(NextStep.SET_OFF, nextStep(job(), ProgressStep.NONE))
        assertEquals(NextStep.ARRIVE, nextStep(job(), ProgressStep.ON_THE_WAY))
        assertEquals(NextStep.START, nextStep(job(), ProgressStep.ARRIVED))
        assertEquals(NextStep.FINISH, nextStep(job(visit = VisitStatus.IN_PROGRESS), ProgressStep.ARRIVED))
        assertEquals(NextStep.NONE, nextStep(job(visit = VisitStatus.COMPLETED), ProgressStep.ARRIVED))
        assertEquals(NextStep.NONE, nextStep(job(cancelled = true), ProgressStep.NONE))
        assertEquals(NextStep.NONE, nextStep(job(decision = PartnerDecision.DECLINED), null))
    }

    @Test
    fun withTheTripUnknownTheStartCodeStillWorks() {
        assertEquals(NextStep.START, nextStep(job(), null))
    }

    @Test
    fun theStartCodeWaitsForTheBeforePhotosAndFinishingForTheAfterPhotos() {
        val rules = VisitPhotos(minBefore = 1, minAfter = 2)
        val arrived = job()
        assertEquals(NextStep.BEFORE_PHOTOS, nextStep(arrived, ProgressStep.ARRIVED, rules))
        assertEquals(NextStep.START, nextStep(arrived, ProgressStep.ARRIVED, rules.with(photo("b1", PhotoKind.BEFORE))))

        val working = job(visit = VisitStatus.IN_PROGRESS)
        val oneAfter = rules.with(photo("a1", PhotoKind.AFTER))
        assertEquals(NextStep.AFTER_PHOTOS, nextStep(working, ProgressStep.ARRIVED, oneAfter))
        assertEquals(NextStep.FINISH, nextStep(working, ProgressStep.ARRIVED, oneAfter.with(photo("a2", PhotoKind.AFTER))))
        // The job's own photos count when none newer are given.
        assertEquals(NextStep.BEFORE_PHOTOS, nextStep(arrived.copy(photos = rules), ProgressStep.ARRIVED))
    }

    @Test
    fun photosAreTakenAtTheDoorAndWhileUnderWayOnly() {
        assertNull(photoStep(job(), ProgressStep.ON_THE_WAY))
        assertEquals(PhotoKind.BEFORE, photoStep(job(), ProgressStep.ARRIVED))
        assertEquals(PhotoKind.AFTER, photoStep(job(visit = VisitStatus.IN_PROGRESS), ProgressStep.ARRIVED))
        assertNull(photoStep(job(visit = VisitStatus.COMPLETED), ProgressStep.ARRIVED))
        assertNull(photoStep(job(cancelled = true), ProgressStep.ARRIVED))
    }

    @Test
    fun theHintSaysHowManyMorePhotos() {
        val rules = VisitPhotos(minBefore = 2, minAfter = 1)
        assertEquals("Take 2 before photos first", photosHint(rules, PhotoKind.BEFORE))
        assertEquals("Take 1 more before photo first", photosHint(rules.with(photo("b1", PhotoKind.BEFORE)), PhotoKind.BEFORE))
        assertEquals("Take 1 after photo first", photosHint(rules, PhotoKind.AFTER))
        assertNull(photosHint(rules.with(photo("a1", PhotoKind.AFTER)), PhotoKind.AFTER))
    }

    private fun photo(id: String, kind: PhotoKind) = VisitPhoto(id, kind, "https://example.test/$id", start)

    @Test
    fun theJourneyReachesTheLatestStepWithItsTimes() {
        val accepted = journeyOf(job(), progress(ProgressStep.NONE))!!
        assertEquals(VisitMilestone.ACCEPTED, accepted.reached)
        assertEquals(emptyMap(), accepted.times)

        val onTheWay = journeyOf(job(), progress(ProgressStep.ON_THE_WAY))!!
        assertEquals(VisitMilestone.ON_THE_WAY, onTheWay.reached)
        assertEquals(start - 30.minutes, onTheWay.times[VisitMilestone.ON_THE_WAY])

        val arrived = journeyOf(job(), progress(ProgressStep.ARRIVED))!!
        assertEquals(VisitMilestone.ARRIVED, arrived.reached)
        assertEquals(start - 2.minutes, arrived.times[VisitMilestone.ARRIVED])

        val started = journeyOf(job(visit = VisitStatus.IN_PROGRESS), progress(ProgressStep.ARRIVED))!!
        assertEquals(VisitMilestone.STARTED, started.reached)
        assertEquals(start, started.times[VisitMilestone.STARTED])

        val done = journeyOf(job(visit = VisitStatus.COMPLETED), null)!!
        assertEquals(VisitMilestone.DONE, done.reached)
        assertEquals(start + 1.hours, done.times[VisitMilestone.DONE])
        assertNull(done.times[VisitMilestone.ON_THE_WAY]) // started without "On my way": passed, with no time
    }

    @Test
    fun aRequestOrACancelledVisitHasNoJourney() {
        assertNull(journeyOf(job(decision = PartnerDecision.PENDING), null))
        assertNull(journeyOf(job(cancelled = true), progress(ProgressStep.ON_THE_WAY)))
    }

    @Test
    fun directionsGoToThePinOrElseTheAddressAsWritten() {
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=18.52,73.85",
            directionsUrl(LatLng(18.52, 73.85), "5 FC Road, Pune"),
        )
        // No city is added: the address names its own, anywhere in India.
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=5+FC+Road%2C+Pune",
            directionsUrl(null, "5 FC Road, Pune"),
        )
    }
}
