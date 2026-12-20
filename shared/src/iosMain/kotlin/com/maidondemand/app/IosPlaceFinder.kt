package com.maidondemand.app

import com.maidondemand.core.location.Located
import com.maidondemand.core.location.PlaceFinder
import com.maidondemand.core.model.FoundPlace
import kotlin.coroutines.resume
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreLocation.CLGeocoder
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.CLPlacemark
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLLocationAccuracyHundredMeters
import platform.Foundation.NSError
import platform.darwin.NSObject

/**
 * iOS's [PlaceFinder]: "while using the app" permission, one fix from Core Location and the reverse
 * geocoder. Everything runs on the main thread, as Core Location expects.
 */
@OptIn(ExperimentalForeignApi::class)
class IosPlaceFinder : PlaceFinder {
    private val manager = CLLocationManager().apply { desiredAccuracy = kCLLocationAccuracyHundredMeters }
    private val listener = Listener()

    init {
        manager.delegate = listener
    }

    override suspend fun locate(): Located = withContext(Dispatchers.Main) {
        if (!CLLocationManager.locationServicesEnabled()) return@withContext Located.Off
        if (manager.authorizationStatus == kCLAuthorizationStatusNotDetermined) {
            suspendCancellableCoroutine { cont ->
                listener.onAuthorization = { if (cont.isActive) cont.resume(Unit) }
                manager.requestWhenInUseAuthorization()
            }
        }
        val status = manager.authorizationStatus
        if (status != kCLAuthorizationStatusAuthorizedWhenInUse && status != kCLAuthorizationStatusAuthorizedAlways) {
            return@withContext Located.Denied
        }
        val fix = withTimeoutOrNull(FIX_TIMEOUT_MS) {
            suspendCancellableCoroutine<CLLocation?> { cont ->
                listener.onFix = { location -> if (cont.isActive) cont.resume(location) }
                manager.requestLocation()
            }
        } ?: manager.location ?: return@withContext Located.Failed
        val (lat, lng) = fix.coordinate.useContents { latitude to longitude }
        Located.Found(lookUp(fix, lat, lng))
    }

    override suspend fun describe(lat: Double, lng: Double): FoundPlace? = withContext(Dispatchers.Main) {
        val found = lookUp(CLLocation(latitude = lat, longitude = lng), lat, lng)
        found.takeIf { it.area.isNotBlank() || it.cityName.isNotBlank() || it.pincode.isNotBlank() }
    }

    private suspend fun lookUp(fix: CLLocation, lat: Double, lng: Double): FoundPlace {
        val bare = FoundPlace(area = "", street = "", cityName = "", pincode = "", lat = lat, lng = lng)
        val mark = withTimeoutOrNull(GEOCODE_TIMEOUT_MS) {
            suspendCancellableCoroutine<CLPlacemark?> { cont: CancellableContinuation<CLPlacemark?> ->
                CLGeocoder().reverseGeocodeLocation(fix) { marks, _ ->
                    if (cont.isActive) cont.resume(marks?.firstOrNull() as? CLPlacemark)
                }
            }
        } ?: return bare
        return bare.copy(
            area = mark.subLocality ?: mark.locality.orEmpty(),
            street = listOfNotNull(mark.subThoroughfare, mark.thoroughfare).joinToString(" "),
            cityName = mark.locality ?: mark.subAdministrativeArea.orEmpty(),
            pincode = mark.postalCode.orEmpty(),
        )
    }

    private class Listener : NSObject(), CLLocationManagerDelegateProtocol {
        var onAuthorization: (() -> Unit)? = null
        var onFix: ((CLLocation?) -> Unit)? = null

        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            if (manager.authorizationStatus != kCLAuthorizationStatusNotDetermined) {
                onAuthorization?.invoke()
                onAuthorization = null
            }
        }

        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            onFix?.invoke(didUpdateLocations.lastOrNull() as? CLLocation)
            onFix = null
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
            onFix?.invoke(null)
            onFix = null
        }
    }

    private companion object {
        const val FIX_TIMEOUT_MS = 12_000L
        const val GEOCODE_TIMEOUT_MS = 6_000L
    }
}
