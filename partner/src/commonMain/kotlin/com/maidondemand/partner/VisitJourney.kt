package com.maidondemand.partner

import com.maidondemand.core.changes.ProgressStep
import com.maidondemand.core.changes.VisitProgress
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.partner.Job
import kotlin.time.Instant

/** The one thing the professional does next on a visit's page: the big button at the bottom. */
enum class NextStep {
    /** A new request: accept it (or decline). */
    ANSWER,

    /** Accepted: "I'm on my way" when they set off. */
    SET_OFF,

    /** On the way: "I've arrived" at the door. */
    ARRIVE,

    /** At the door, before the start code: the before photos ("Enter start code" waits until there are enough). */
    BEFORE_PHOTOS,

    /** At the door: "Enter start code", the customer's code starts the visit. */
    START,

    /** Under way, work done: the after photos ("Finish visit" waits until there are enough). */
    AFTER_PHOTOS,

    /** Under way: "Finish visit". */
    FINISH,

    /** Done, cancelled or handed on: nothing left to do. */
    NONE,
}

/**
 * What comes next for [job], given how far the professional has told the customer they've got ([progress]) and the
 * photos taken so far ([photos], the job's own unless newer ones were just sent). With no progress known (it couldn't
 * be loaded), an accepted visit offers the start code: the server still says if photos are missing.
 */
fun nextStep(job: Job, progress: ProgressStep?, photos: VisitPhotos = job.photos): NextStep = when {
    job.isNew -> NextStep.ANSWER
    job.isUpcoming && job.visit == VisitStatus.SCHEDULED -> when (progress) {
        ProgressStep.NONE -> NextStep.SET_OFF
        ProgressStep.ON_THE_WAY -> NextStep.ARRIVE
        ProgressStep.ARRIVED -> if (photos.needed(PhotoKind.BEFORE) > 0) NextStep.BEFORE_PHOTOS else NextStep.START
        null -> NextStep.START
    }
    job.isUpcoming && job.visit == VisitStatus.IN_PROGRESS ->
        if (photos.needed(PhotoKind.AFTER) > 0) NextStep.AFTER_PHOTOS else NextStep.FINISH
    else -> NextStep.NONE
}

/**
 * Which photos can be taken on [job] now: before photos once at the door and until the start code, after photos
 * while it is under way; null otherwise (the photos taken stay to look at).
 */
fun photoStep(job: Job, progress: ProgressStep?): PhotoKind? = when {
    !job.isUpcoming -> null
    job.visit == VisitStatus.SCHEDULED && progress == ProgressStep.ARRIVED -> PhotoKind.BEFORE
    job.visit == VisitStatus.IN_PROGRESS -> PhotoKind.AFTER
    else -> null
}

/** Why the step's button waits for photos, or null when there are enough: "Take 1 more before photo first". */
fun photosHint(photos: VisitPhotos, kind: PhotoKind): String? {
    val needed = photos.needed(kind)
    if (needed == 0) return null
    val what = if (kind == PhotoKind.BEFORE) "before" else "after"
    val more = if (photos.of(kind).isEmpty()) "" else " more"
    return "Take $needed$more $what photo${if (needed == 1) "" else "s"} first"
}

/** The steps of an accepted visit, in order, as the professional's journey tracker names them. */
enum class VisitMilestone(val label: String) {
    ACCEPTED("Accepted"),
    ON_THE_WAY("On the way"),
    ARRIVED("Arrived"),
    STARTED("Started"),
    DONE("Done"),
}

/**
 * How far an accepted visit has got: the latest [reached] milestone and when each happened, where the server knows
 * (it doesn't keep when a visit was accepted). Later milestones imply the earlier ones, so a visit started without
 * "I've arrived" shows Arrived as passed, with no time.
 */
data class VisitJourney(val reached: VisitMilestone, val times: Map<VisitMilestone, Instant>)

/** The journey of [job], or null while it isn't one: a request not yet accepted, or a visit cancelled. */
fun journeyOf(job: Job, progress: VisitProgress?): VisitJourney? {
    if (job.decision != PartnerDecision.ACCEPTED || job.cancelled) return null
    val reached = when {
        job.visit == VisitStatus.COMPLETED -> VisitMilestone.DONE
        job.visit == VisitStatus.IN_PROGRESS -> VisitMilestone.STARTED
        progress?.step == ProgressStep.ARRIVED -> VisitMilestone.ARRIVED
        progress?.step == ProgressStep.ON_THE_WAY -> VisitMilestone.ON_THE_WAY
        else -> VisitMilestone.ACCEPTED
    }
    val times = buildMap {
        progress?.onTheWayAt?.let { put(VisitMilestone.ON_THE_WAY, it) }
        progress?.arrivedAt?.let { put(VisitMilestone.ARRIVED, it) }
        job.startedAt?.let { put(VisitMilestone.STARTED, it) }
        job.completedAt?.let { put(VisitMilestone.DONE, it) }
    }
    return VisitJourney(reached, times)
}
