package com.maidondemand.core.partner

import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.LocationReading
import com.maidondemand.core.model.PhotoKind
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.api.CodeChallenge

/**
 * What the partner app asks of the maid-booking server. Every method throws
 * [com.maidondemand.core.api.ApiError] on failure. The actions are idempotent on the server: repeating
 * an accept, decline, start or complete that already happened returns the same result, so a retry
 * after a timeout is always safe.
 */
/** What became of a visit the professional turned down or gave up. */
enum class Handover {
    /** Another professional has been asked to do it. */
    HANDED_ON,

    /** Nobody else could take it, so the customer was refunded in full. */
    WITHDRAWN,

    /** Nothing changed: it had already moved on. */
    UNCHANGED,
}

interface PartnerApi {
    /**
     * Sends a sign-in code by SMS. Any number can sign up; a suspended professional's is
     * [com.maidondemand.core.api.ApiError.Forbidden].
     */
    suspend fun requestCode(mobile: String): CodeChallenge

    /** Checks the code. A wrong or expired one is [com.maidondemand.core.api.ApiError.Invalid] on "code". */
    suspend fun verifyCode(challenge: CodeChallenge, code: String): PartnerSignIn

    /** Ends the session [token] belongs to on the server. Best effort: the app forgets it either way. */
    suspend fun signOut(token: String)

    /** The professional's profile as the server has it now (after a schedule change, for example). */
    suspend fun profile(maidId: String): PartnerSession

    suspend fun jobs(maidId: String): List<Job>
    suspend fun accept(bookingId: String)

    /**
     * Turns down a visit not yet accepted: it goes to another professional who can do it, or, when nobody can, the
     * customer is refunded in full. An accepted visit is given up with [release] instead.
     */
    suspend fun decline(bookingId: String): Handover

    /** Gives up a visit, accepted or not, until it starts: the same as [decline] for the customer. */
    suspend fun release(bookingId: String): Handover

    /** Starts the visit with the customer's 4-digit code. Needs the before photos first (Invalid on "photos"). */
    suspend fun start(bookingId: String, visitId: String, code: String)

    /** Finishes the visit. Needs the after photos first (Invalid on "photos"). */
    suspend fun complete(bookingId: String, visitId: String)

    /**
     * Sends a [kind] photo of a visit: a JPEG or PNG the phone's camera took, with where the phone was ([at], null
     * when location isn't available); the server stamps that and the phone's maker and model (from the device details
     * every request carries) on the picture. Before photos are taken after "I've arrived" and before the start code; after photos while
     * the visit is under way. Refused as Invalid on "photo" (not a picture, too big) or "photos" (not now, or too
     * many). Returns the visit's photos as the server has them now, their links full addresses.
     */
    suspend fun uploadVisitPhoto(
        bookingId: String,
        visitId: String,
        kind: PhotoKind,
        picture: ByteArray,
        at: LocationReading?,
    ): VisitPhotos

    /** Removes a photo, for a retake. Only in its own step (Invalid on "photos" otherwise). The visit's photos after. */
    suspend fun deleteVisitPhoto(bookingId: String, visitId: String, photoId: String): VisitPhotos
    suspend fun updateSchedule(maidId: String, schedule: WorkSchedule): PartnerSession

    /** Where the signed-in professional stands: not applied, waiting for review, approved, rejected, suspended. */
    suspend fun home(): PartnerHome

    /** Sends the application, or a changed one while it waits or after it was turned down. */
    suspend fun apply(application: PartnerApplication): PartnerHome

    /** Earnings by visit, late-cancellation fees and payouts, and what can be withdrawn now. */
    suspend fun statement(maidId: String): PayoutStatement

    /** Sends [amountPaise] to the professional's UPI (simulated). The same [key] again sends nothing more. */
    suspend fun withdraw(maidId: String, amountPaise: Long, key: String): PayoutStatement

    /** What deleting the account would remove and keep, and what has to happen first. */
    suspend fun deletionCheck(): DeletionCheck

    /** Deletes the signed-in account for good. Refused (Invalid) while something blocks it. */
    suspend fun deleteAccount()

    /** The ID photo and references sent for review. */
    suspend fun papers(): ReviewPapers

    /**
     * Sends a photo of an ID document ([contentType] "image/jpeg" or "image/png"), replacing any earlier one. Refused
     * (Invalid on "photo") for another type or over [MAX_ID_PHOTO_BYTES], and (Invalid on "papers") once approved.
     */
    suspend fun uploadIdPhoto(bytes: ByteArray, contentType: String): ReviewPapers

    /** Replaces the references (at most [MAX_REFERENCES]); refused (Invalid on "references") when one is not valid. */
    suspend fun setReferences(references: List<PartnerReference>): ReviewPapers

    /** The UPI ID payouts go to, or null when none was added yet. */
    suspend fun upiId(maidId: String): String?

    /** Sets the UPI ID payouts go to; returns it as the server keeps it (trimmed, lower case). */
    suspend fun setUpiId(maidId: String, upiId: String): String
}
