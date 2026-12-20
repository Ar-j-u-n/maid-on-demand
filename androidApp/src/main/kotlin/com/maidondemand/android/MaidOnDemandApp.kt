package com.maidondemand.android

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import com.maidondemand.app.AppGraph
import com.maidondemand.app.BuildBackend
import com.maidondemand.core.config.ServerAddress
import com.maidondemand.core.device.PlayIntegrityAttestation
import com.maidondemand.core.device.androidDeviceContext
import com.maidondemand.core.push.PushPlatform
import com.maidondemand.core.push.SimulatedPushTokens
import com.maidondemand.core.release.AndroidAppUpdater
import com.maidondemand.core.release.AppKind
import com.maidondemand.core.storage.AndroidKeyValueStore
import com.maidondemand.core.storage.AndroidSecretStore
import com.maidondemand.core.storage.scoped

/** Owns the app's object graph: one per process, so it outlives activities and configuration changes. */
class MaidOnDemandApp : Application() {
    val graph: AppGraph by lazy {
        val store = AndroidKeyValueStore(this)
        val updater = AndroidAppUpdater(this, AppKind.CUSTOMER)
        // A release build has its server address built in (BuildConfig.SERVER_URL, see build.gradle.kts). A debug
        // build talks to the developer's computer: the emulator reaches it at 10.0.2.2, a phone on USB at localhost
        // after `adb reverse tcp:8080 tcp:8080`.
        AppGraph(
            store,
            AndroidSecretStore(this),
            defaultServerUrl = ServerAddress.choose(
                configured = BuildConfig.SERVER_URL,
                debugBuild = BuildConfig.DEBUG,
                debugDefault = if (isEmulator()) "http://10.0.2.2:8080" else "http://localhost:8080",
            ),
            // Debug builds only: a release build never shows the developer menu or simulates the network, and
            // always talks to the server.
            developerTools = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            // Debug builds start on the backend the build chose (Gradle property maid.backend, built-in by default).
            defaultBackend = BuildBackend.DEFAULT,
            // Simulated until Firebase is set up (google-services.json): then a source reading FCM's token.
            pushTokens = SimulatedPushTokens(AndroidKeyValueStore(this).scoped("push."), PushPlatform.ANDROID),
            // This build's version, and Google Play for "Update".
            updater = updater,
            // The app and phone, on every request; Play Integrity once the app is on Google Play.
            device = androidDeviceContext(updater.installed, store),
            attestation = PlayIntegrityAttestation(),
        )
    }
}

private fun isEmulator(): Boolean =
    Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish") || Build.FINGERPRINT.startsWith("generic") ||
        Build.PRODUCT.contains("sdk")
