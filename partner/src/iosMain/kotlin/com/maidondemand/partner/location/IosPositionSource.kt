package com.maidondemand.partner.location

import kotlin.coroutines.resume
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLLocationAccuracyNearestTenMeters
import platform.Foundation.NSError
import platform.darwin.NSObject

/**
 * iOS's [PositionSource]: "while using the app" permission (NSLocationWhenInUseUsageDescription in the host app's
 * Info.plist) and one fix at a time from Core Location, on the main thread as Core Location expects. Nothing is read
 * with the app in the background: that needs the location background mode, which the app doesn't have yet.
 */
@OptIn(ExperimentalForeignApi::class)
class IosPositionSource : PositionSource {
    private val manager = CLLocationManager().apply { desiredAccuracy = kCLLocationAccuracyNearestTenMeters }
    private val listener = Listener()

    init {
        manager.delegate = listener
    }

    override fun allowed(): Boolean = manager.authorizationStatus.let {
        it == kCLAuthorizationStatusAuthorizedWhenInUse || it == kCLAuthorizationStatusAuthorizedAlways
    }

    override suspend fun ask(): Boolean = withContext(Dispatchers.Main) {
        // iOS prompts once; after that only the Settings app can change the answer.
        if (manager.authorizationStatus == kCLAuthorizationStatusNotDetermined) {
            suspendCancellableCoroutine { cont ->
                listener.onAuthorization = { if (cont.isActive) cont.resume(Unit) }
                manager.requestWhenInUseAuthorization()
            }
        }
        allowed()
    }

    override suspend fun current(): PositionFix = withContext(Dispatchers.Main) {
        if (!CLLocationManager.locationServicesEnabled()) return@withContext PositionFix.Off
        if (!allowed()) return@withContext PositionFix.Denied
        val fix = withTimeoutOrNull(FIX_TIMEOUT_MS) {
            suspendCancellableCoroutine<CLLocation?> { cont ->
                listener.onFix = { location -> if (cont.isActive) cont.resume(location) }
                manager.requestLocation()
            }
        } ?: return@withContext PositionFix.Failed
        val (lat, lng) = fix.coordinate.useContents { latitude to longitude }
        // iOS 15+: says when the location came from a simulator or an accessory that fakes it.
        val mocked = fix.sourceInformation?.isSimulatedBySoftware ?: false
        PositionFix.Found(Position(lat, lng, fix.horizontalAccuracy.takeIf { it >= 0 }, mocked))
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
    }
}
