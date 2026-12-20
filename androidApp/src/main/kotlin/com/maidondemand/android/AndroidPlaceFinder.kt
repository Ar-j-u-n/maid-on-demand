package com.maidondemand.android

import android.Manifest
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.maidondemand.core.location.Located
import com.maidondemand.core.location.PlaceFinder
import com.maidondemand.core.model.FoundPlace
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android's [PlaceFinder]: the runtime permission prompt, one fix from the best enabled provider and the
 * platform [Geocoder]. Built in the activity's onCreate, because the permission launcher must be
 * registered before the activity starts.
 */
class AndroidPlaceFinder(private val activity: ComponentActivity) : PlaceFinder {
    private var answer: CompletableDeferred<Boolean>? = null
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        answer?.complete(granted.values.any { it })
        answer = null
    }

    override suspend fun locate(): Located {
        if (!allowed()) {
            val asked = CompletableDeferred<Boolean>().also { answer = it }
            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            if (!asked.await()) return Located.Denied
        }
        val manager = activity.getSystemService(LocationManager::class.java) ?: return Located.Failed
        if (!LocationManagerCompat.isLocationEnabled(manager)) return Located.Off
        // A fix from the last couple of minutes opens the map at once; otherwise wait for a fresh one. The map asks
        // the server what's under the pin, so there's no street lookup here.
        val recent = lastFix(manager)?.takeIf { System.currentTimeMillis() - it.time < RECENT_FIX_MS }
        val fix = recent ?: withTimeoutOrNull(FIX_TIMEOUT_MS) { currentFix(manager) } ?: lastFix(manager) ?: return Located.Failed
        return Located.Found(bare(fix.latitude, fix.longitude))
    }

    private fun allowed() = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED }

    @Suppress("MissingPermission") // checked in locate()
    private suspend fun currentFix(manager: LocationManager): Location? = suspendCancellableCoroutine { cont ->
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || it != LocationManager.FUSED_PROVIDER }
            .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (provider == null) {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val cancel = CancellationSignal()
        cont.invokeOnCancellation { cancel.cancel() }
        LocationManagerCompat.getCurrentLocation(manager, provider, cancel, ContextCompat.getMainExecutor(activity)) { location ->
            if (cont.isActive) cont.resume(location)
        }
    }

    @Suppress("MissingPermission")
    private fun lastFix(manager: LocationManager): Location? = manager.getProviders(true)
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }

    /** The geocoder's best address for the fix; only the coordinates when it has none (offline, no backend). */
    private fun bare(lat: Double, lng: Double) = FoundPlace(area = "", street = "", cityName = "", pincode = "", lat = lat, lng = lng)

    override suspend fun describe(lat: Double, lng: Double): FoundPlace? {
        val bare = bare(lat, lng)
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(activity, Locale.Builder().setLanguage("en").setRegion("IN").build())
        val address = withTimeoutOrNull(GEOCODE_TIMEOUT_MS) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<android.location.Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching { geocoder.getFromLocation(lat, lng, 1)?.firstOrNull() }.getOrNull()
                }
            }
        } ?: return null
        return bare.copy(
            area = address.subLocality ?: address.locality.orEmpty(),
            street = listOfNotNull(address.subThoroughfare, address.thoroughfare).joinToString(" "),
            cityName = address.locality ?: address.subAdminArea.orEmpty(),
            pincode = address.postalCode.orEmpty(),
        )
    }

    private companion object {
        const val FIX_TIMEOUT_MS = 10_000L
        const val RECENT_FIX_MS = 120_000L
        const val GEOCODE_TIMEOUT_MS = 6_000L
    }
}
