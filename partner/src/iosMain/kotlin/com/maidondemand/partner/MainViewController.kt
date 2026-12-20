package com.maidondemand.partner

import androidx.compose.runtime.remember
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
import com.maidondemand.partner.camera.IosVisitCamera
import com.maidondemand.partner.location.IosPositionSource
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform

// One graph per process. The server address is built in (the host app's Info.plist ServerURL); debug builds default
// to the Mac, which the simulator shares its network with.
@OptIn(ExperimentalNativeApi::class)
private val graph: PartnerGraph by lazy {
    val store = IosKeyValueStore()
    val updater = IosAppUpdater(AppKind.PARTNER)
    // Debug builds only: a release build never offers the server switch or the catalogue.
    PartnerGraph(
        store,
        IosSecretStore(),
        defaultServerUrl = builtInServerUrl(debugBuild = Platform.isDebugBinary),
        developerTools = Platform.isDebugBinary,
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
fun MainViewController() = ComposeUIViewController {
    val positions = remember { IosPositionSource() }
    @OptIn(ExperimentalNativeApi::class)
    val camera = remember { IosVisitCamera(debugBuild = Platform.isDebugBinary) }
    PartnerApp(graph, positions, camera)
}
