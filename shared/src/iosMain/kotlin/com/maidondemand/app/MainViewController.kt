package com.maidondemand.app

import androidx.compose.ui.window.ComposeUIViewController
import com.maidondemand.core.config.builtInServerUrl
import com.maidondemand.core.device.AppAttestAttestation
import com.maidondemand.core.device.iosDeviceContext
import com.maidondemand.core.push.PushPlatform
import com.maidondemand.core.push.SimulatedPushTokens
import com.maidondemand.core.release.AppKind
import com.maidondemand.core.release.IosAppUpdater
import com.maidondemand.core.storage.IosKeyValueStore
import com.maidondemand.core.storage.IosSecretStore
import com.maidondemand.core.storage.scoped
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform

/** One graph per process, as on Android. */
// The server address is built in (Config.xcconfig's SERVER_URL); debug builds default to the Mac, which the
// simulator shares its network with.
@OptIn(ExperimentalNativeApi::class)
private val graph: AppGraph by lazy {
    val store = IosKeyValueStore()
    val updater = IosAppUpdater(AppKind.CUSTOMER)
    // Debug builds only: a release build never shows the developer menu or simulates the network, and always
    // talks to the server.
    AppGraph(
        store,
        IosSecretStore(),
        defaultServerUrl = builtInServerUrl(debugBuild = Platform.isDebugBinary),
        developerTools = Platform.isDebugBinary,
        // Debug builds start on the backend the build chose (Gradle property maid.backend, built-in by default).
        defaultBackend = BuildBackend.DEFAULT,
        // Simulated until APNs is set up (the Push Notifications capability): then a source reading APNs' token.
        pushTokens = SimulatedPushTokens(IosKeyValueStore().scoped("push."), PushPlatform.IOS),
        // This build's version, and the App Store for "Update".
        updater = updater,
        // The app and phone, on every request; App Attest once the app is signed for the App Store.
        device = iosDeviceContext(updater.installed, store),
        attestation = AppAttestAttestation(),
    )
}

@Suppress("FunctionName", "unused") // called from Swift
fun MainViewController() = ComposeUIViewController { App(graph, places) }

private val places by lazy { IosPlaceFinder() }
