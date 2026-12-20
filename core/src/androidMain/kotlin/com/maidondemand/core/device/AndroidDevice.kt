package com.maidondemand.core.device

import android.os.Build
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.storage.KeyValueStore
import java.util.Locale
import java.util.TimeZone

/**
 * This phone as Android describes it, for the headers every request sends ([DeviceContext]): the Android version,
 * maker and model from [Build], the language and time zone the phone is set to, and this install's id kept in
 * [store]. Nothing that identifies the hardware (no ANDROID_ID, IMEI or serial).
 */
fun androidDeviceContext(installed: InstalledApp, store: KeyValueStore): DeviceContext = DeviceContext.of(
    installed = installed,
    osVersion = Build.VERSION.RELEASE,
    manufacturer = Build.MANUFACTURER,
    model = Build.MODEL,
    locale = Locale.getDefault().toLanguageTag(),
    // Reported for support only; the app shows every time in IST (SystemIstClock).
    timeZone = TimeZone.getDefault().id,
    installId = InstallId.of(store),
)

/**
 * Google Play Integrity for [DeviceAttestation]: not set up yet, so it always answers [Attestation.Unavailable].
 * It needs the app published on Google Play, linked to a Cloud project, and the `com.google.android.play:integrity`
 * library; [DeviceAttestation] describes the calls, and the server README (*Device integrity*) the server side.
 */
class PlayIntegrityAttestation : DeviceAttestation {
    override suspend fun attest(action: SensitiveAction): Attestation =
        Attestation.Unavailable("Play Integrity isn't set up: it needs the app on Google Play")
}
