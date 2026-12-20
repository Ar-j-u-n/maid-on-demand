package com.maidondemand.partner.location

import com.maidondemand.core.model.LocationReading

/**
 * Where the phone is, from one location fix; [accuracyMeters] when the platform says how sure it is. [mocked]: the
 * platform says the fix is simulated (a fake-location app on Android, a simulated location on iOS).
 */
data class Position(val lat: Double, val lng: Double, val accuracyMeters: Double? = null, val mocked: Boolean = false) {
    /** As the server takes it with "I'm on my way", "I've arrived" and a visit photo. */
    fun reading(): LocationReading = LocationReading(lat, lng, accuracyMeters, mocked)
}

/** What asking the phone for its position came to. */
sealed interface PositionFix {
    data class Found(val position: Position) : PositionFix

    /** Location access was refused, or taken back in the phone's settings. */
    data object Denied : PositionFix

    /** Location is switched off on the phone. */
    data object Off : PositionFix

    /** No fix in time: try again later. */
    data object Failed : PositionFix
}

/**
 * The professional's position while they are on their way to a visit, so the customer can follow them on a map.
 * Each platform supplies its own (Android: the activity's permission prompt and LocationManager; iOS: Core Location,
 * "while using the app"). Only while the app is open: sharing with the app in the background needs an Android
 * foreground service and the iOS location background mode, which the app doesn't have yet.
 *
 * Unlike the customer app's PlaceFinder this never looks up an address, prompts only through [ask], and wants a
 * fresh fix (seconds old, not minutes), because the customer is watching it move.
 */
interface PositionSource {
    /** False on a platform without location (desktop tests): the page doesn't ask, and the visit goes on without a map. */
    val available: Boolean get() = true

    /** Location access is granted now. Never prompts. */
    fun allowed(): Boolean

    /** Shows the phone's own permission prompt when it still can; true if access is granted afterwards. */
    suspend fun ask(): Boolean

    /** A fresh fix, without prompting. */
    suspend fun current(): PositionFix

    companion object {
        /** For platforms (and tests) without location: nothing is ever shared. */
        val Unavailable: PositionSource = object : PositionSource {
            override val available = false
            override fun allowed() = false
            override suspend fun ask() = false
            override suspend fun current(): PositionFix = PositionFix.Failed
        }
    }
}
