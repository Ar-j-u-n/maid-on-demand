package com.maidondemand.builtin

import com.maidondemand.core.release.AppKind
import com.maidondemand.core.release.AppPlatform
import com.maidondemand.core.release.AppRelease
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.ReleaseApi
import com.maidondemand.core.release.UpdateKind

/**
 * The server's `GET /api/v1/app/version` with its standard settings (`app-versions.*` unset): every app is at
 * version 1.0, build 1, and build 1 is the lowest supported, so no one is asked to update. The developer menu's
 * "App update" pretends otherwise, over this answer, on either backend.
 */
internal class BuiltInReleaseApi(
    private val wire: Wire,
    private val content: suspend () -> ServerContent,
) : ReleaseApi {

    override suspend fun release(installed: InstalledApp): AppRelease = wire.send {
        val update = when {
            installed.build < MINIMUM_BUILD -> UpdateKind.HARD
            installed.build < LATEST_BUILD -> UpdateKind.SOFT
            else -> UpdateKind.NONE
        }
        // As the server: the customer app's words for a prompt; the partner app has its own.
        val words = if (installed.app == AppKind.CUSTOMER && update != UpdateKind.NONE) content().words else null
        AppRelease(
            latestVersion = LATEST_VERSION,
            latestBuild = LATEST_BUILD,
            minimumBuild = MINIMUM_BUILD,
            update = update,
            storeUrl = storeUrl(installed),
            title = words?.let { if (update == UpdateKind.HARD) it.say("update.hard.title") else it.say("update.soft.title") },
            message = words?.let {
                if (update == UpdateKind.HARD) {
                    it.say("update.hard.message", "version" to LATEST_VERSION)
                } else {
                    it.say("update.soft.message", "version" to LATEST_VERSION)
                }
            },
        )
    }

    private fun storeUrl(installed: InstalledApp): String = when (installed.platform) {
        AppPlatform.ANDROID -> PLAY + if (installed.app == AppKind.CUSTOMER) "com.maidondemand.app" else "com.maidondemand.partner"
        AppPlatform.IOS -> APP_STORE
    }

    private companion object {
        const val LATEST_VERSION = "1.0"
        const val LATEST_BUILD = 1
        const val MINIMUM_BUILD = 1
        const val PLAY = "https://play.google.com/store/apps/details?id="
        const val APP_STORE = "https://apps.apple.com/"
    }
}
