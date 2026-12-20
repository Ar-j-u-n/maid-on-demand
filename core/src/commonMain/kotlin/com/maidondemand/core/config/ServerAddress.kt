package com.maidondemand.core.config

/**
 * The server address an app build uses, from what the build set ([configured]: Android's BuildConfig.SERVER_URL,
 * iOS's Info.plist ServerURL). A debug build falls back to the developer's computer ([debugDefault]). A release build
 * must have an HTTPS address: without one it stops at once, saying what to set, rather than ship talking to nowhere
 * (or to a developer's computer over plain HTTP).
 */
object ServerAddress {
    fun choose(configured: String?, debugBuild: Boolean, debugDefault: String): String {
        val address = configured?.trim().orEmpty()
        if (debugBuild) return address.ifEmpty { debugDefault }
        check(address.startsWith("https://") && address.length > "https://".length) {
            "This release build has no server address. Set SERVER_URL (iOS: iosApp/Configuration/Config.xcconfig) " +
                "or maidondemand.serverUrl (Android) to the server's https:// address."
        }
        return address.trimEnd('/')
    }
}
