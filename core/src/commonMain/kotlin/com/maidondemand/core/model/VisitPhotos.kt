package com.maidondemand.core.model

import kotlin.time.Instant
import kotlinx.serialization.Serializable

/** When a visit photo is taken: at the door before the start code, or after the work before finishing. */
@Serializable
enum class PhotoKind { BEFORE, AFTER }

/**
 * Where the phone was when it sent something: a location fix, and whether the phone itself says the fix is simulated
 * (Android `Location.isMock`, iOS `isSimulatedBySoftware`). [mocked] is a hint from the phone, not proof.
 */
@Serializable
data class LocationReading(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Double? = null,
    val mocked: Boolean = false,
)

/**
 * What the server stamped on a photo, as facts: when (its clock), where the phone said it was, whether that was
 * simulated or far from the address, and which phone. Admins only; null for customers and professionals.
 */
@Serializable
data class PhotoStamp(
    @Serializable(with = InstantMillisSerializer::class) val takenAt: Instant,
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyMeters: Double? = null,
    val mocked: Boolean = false,
    val distanceMeters: Int? = null,
    val far: Boolean = false,
    val device: String = "",
)

/**
 * One visit photo. [url] is a short-lived signed link: a server path until an app puts its server address in front
 * (customer screens through their `image()` helper; the partner app and the admin portal resolve it when they read it).
 */
@Serializable
data class VisitPhoto(
    val id: String,
    val kind: PhotoKind,
    val url: String,
    @Serializable(with = InstantMillisSerializer::class) val takenAt: Instant,
    val width: Int = 0,
    val height: Int = 0,
    val stamp: PhotoStamp? = null,
)

/**
 * A visit's before and after photos, oldest first, with the server's rules: at least [minBefore] before the start
 * code, at least [minAfter] before finishing, at most [maxPerKind] of each.
 */
@Serializable
data class VisitPhotos(
    val before: List<VisitPhoto> = emptyList(),
    val after: List<VisitPhoto> = emptyList(),
    val minBefore: Int = 0,
    val minAfter: Int = 0,
    val maxPerKind: Int = 4,
) {
    val isEmpty: Boolean get() = before.isEmpty() && after.isEmpty()

    fun of(kind: PhotoKind): List<VisitPhoto> = if (kind == PhotoKind.BEFORE) before else after

    fun minimum(kind: PhotoKind): Int = if (kind == PhotoKind.BEFORE) minBefore else minAfter

    /** How many more of [kind] are needed before the visit can move on (0 when there are enough). */
    fun needed(kind: PhotoKind): Int = (minimum(kind) - of(kind).size).coerceAtLeast(0)

    /** Whether another photo of [kind] is allowed. */
    fun hasRoom(kind: PhotoKind): Boolean = of(kind).size < maxPerKind

    /** With [photo] added at the end of its kind (replacing one with the same id). */
    fun with(photo: VisitPhoto): VisitPhotos {
        val kept = of(photo.kind).filter { it.id != photo.id } + photo
        return if (photo.kind == PhotoKind.BEFORE) copy(before = kept) else copy(after = kept)
    }

    /** Without the photo [photoId]. */
    fun without(photoId: String): VisitPhotos =
        copy(before = before.filter { it.id != photoId }, after = after.filter { it.id != photoId })

    /** With every link made a full address by [resolve] (the app's server address in front of a path). */
    fun resolved(resolve: (String) -> String): VisitPhotos = copy(
        before = before.map { it.copy(url = resolve(it.url)) },
        after = after.map { it.copy(url = resolve(it.url)) },
    )

    companion object {
        /** No photos and no rules: the built-in backend, and servers from before visit photos. */
        val NONE = VisitPhotos()
    }
}
