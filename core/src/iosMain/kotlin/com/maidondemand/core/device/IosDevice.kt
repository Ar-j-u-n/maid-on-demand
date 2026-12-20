package com.maidondemand.core.device

import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.storage.KeyValueStore
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.Foundation.NSLocale
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.localTimeZone
import platform.Foundation.localeIdentifier
import platform.UIKit.UIDevice
import platform.posix.uname
import platform.posix.utsname

/**
 * This phone as iOS describes it, for the headers every request sends ([DeviceContext]): the iOS version, the model
 * identifier (iPhone15,3; the simulator reports the one it pretends to be), the language and time zone the phone is
 * set to, and this install's id kept in [store]. Nothing that identifies the hardware (no identifierForVendor).
 */
fun iosDeviceContext(installed: InstalledApp, store: KeyValueStore): DeviceContext = DeviceContext.of(
    installed = installed,
    osVersion = UIDevice.currentDevice.systemVersion,
    manufacturer = "Apple",
    model = modelIdentifier() ?: UIDevice.currentDevice.model,
    locale = NSLocale.currentLocale.localeIdentifier.replace('_', '-'),
    // Reported for support only; the app shows every time in IST (SystemIstClock).
    timeZone = NSTimeZone.localTimeZone.name,
    installId = InstallId.of(store),
)

/** The hardware model (iPhone15,3), or on the simulator the model it simulates. */
@OptIn(ExperimentalForeignApi::class)
private fun modelIdentifier(): String? {
    val simulated = NSProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] as? String
    if (simulated != null) return simulated
    return memScoped {
        val system = alloc<utsname>()
        if (uname(system.ptr) == 0) system.machine.toKString() else null
    }
}

/**
 * Apple App Attest for [DeviceAttestation]: not set up yet, so it always answers [Attestation.Unavailable]. It needs
 * the App Attest capability on a signed App Store or TestFlight build; [DeviceAttestation] describes the calls, and the
 * server README (*Device integrity*) the server side.
 */
class AppAttestAttestation : DeviceAttestation {
    override suspend fun attest(action: SensitiveAction): Attestation =
        Attestation.Unavailable("App Attest isn't set up: it needs a signed App Store build")
}
