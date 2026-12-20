package com.maidondemand.core.config

import platform.Foundation.NSBundle

/**
 * The server address built into the iOS app: Info.plist's `ServerURL`, set from `SERVER_URL` in
 * iosApp/Configuration/Config.xcconfig (see [ServerAddress.choose]).
 */
fun builtInServerUrl(debugBuild: Boolean, debugDefault: String = "http://localhost:8080"): String =
    ServerAddress.choose(NSBundle.mainBundle.objectForInfoDictionaryKey("ServerURL") as? String, debugBuild, debugDefault)
