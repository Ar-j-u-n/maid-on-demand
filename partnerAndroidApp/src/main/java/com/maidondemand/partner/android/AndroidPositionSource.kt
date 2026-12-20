package com.maidondemand.partner.android

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.maidondemand.partner.location.Position
import com.maidondemand.partner.location.PositionFix
import com.maidondemand.partner.location.PositionSource
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android's [PositionSource]: the runtime permission prompt and one fix at a time from the best enabled provider.
 * Built in the activity's onCreate, because the permission launcher must be registered before the activity starts.
 * Only while the app is open: there's no foreground service yet, so nothing is read with the app in the background.
 *
 * The customer app's AndroidPlaceFinder reads location the same way; this one wants a fix seconds old, not minutes,
 * and no address. Both could move to one shared platform module later.
 */
class AndroidPositionSource(private val activity: ComponentActivity) : PositionSource {
    private var answer: CompletableDeferred<Boolean>? = null
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        answer?.complete(granted.values.any { it })
        answer = null
    }

    override fun allowed() = PERMISSIONS.any { ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED }

    override suspend fun ask(): Boolean {
        if (allowed()) return true
        // Android answers at once, without a prompt, when the professional said "don't ask again".
        val asked = CompletableDeferred<Boolean>().also { answer = it }
        permission.launch(PERMISSIONS)
        return asked.await()
    }

    override suspend fun current(): PositionFix {
        if (!allowed()) return PositionFix.Denied
        val manager = activity.getSystemService(LocationManager::class.java) ?: return PositionFix.Failed
        if (!LocationManagerCompat.isLocationEnabled(manager)) return PositionFix.Off
        val fix = lastFix(manager, RECENT_FIX_MS)
            ?: withTimeoutOrNull(FIX_TIMEOUT_MS) { currentFix(manager) }
            ?: lastFix(manager, STALE_FIX_MS)
            ?: return PositionFix.Failed
        return PositionFix.Found(
            Position(fix.latitude, fix.longitude, fix.accuracy.toDouble().takeIf { fix.hasAccuracy() }, mocked = fix.mocked()),
        )
    }

    @Suppress("MissingPermission") // checked in current()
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

    /** The newest fix any provider kept, if it is younger than [maxAgeMs]. */
    @Suppress("MissingPermission")
    private fun lastFix(manager: LocationManager, maxAgeMs: Long): Location? = manager.getProviders(true)
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.elapsedRealtimeNanos }
        ?.takeIf { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000 < maxAgeMs }

    /** Whether Android says a fake-location app supplied this fix. */
    private fun Location.mocked(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) isMock else @Suppress("DEPRECATION") isFromMockProvider

    private companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        const val FIX_TIMEOUT_MS = 10_000L
        /** Fresh enough to send as is: the customer is watching the dot move. */
        const val RECENT_FIX_MS = 10_000L
        /** When no new fix comes in time, an older one still beats nothing, up to a minute. */
        const val STALE_FIX_MS = 60_000L
    }
}
