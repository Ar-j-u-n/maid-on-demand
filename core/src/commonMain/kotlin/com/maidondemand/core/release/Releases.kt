package com.maidondemand.core.release

import kotlinx.serialization.Serializable

/** Which of the two apps is asking (the server's `app` parameter). */
enum class AppKind(val wire: String) { CUSTOMER("customer"), PARTNER("partner") }

/** Where it runs (the server's `platform` parameter). */
enum class AppPlatform(val wire: String) { ANDROID("android"), IOS("ios") }

/**
 * This installed app: [version] is what people read (1.0), [build] the store's whole number (Android's versionCode,
 * iOS's CFBundleVersion). Only the build decides whether to update.
 */
data class InstalledApp(val app: AppKind, val platform: AppPlatform, val version: String, val build: Int) {
    /** "1.0 (1)", as the Profile and Account pages show it. */
    val label: String get() = "$version ($build)"
}

/** What to do about a newer release: nothing, offer it (the app still works), or require it before the app can be used. */
@Serializable
enum class UpdateKind { NONE, SOFT, HARD }

/**
 * The server's answer to `GET /api/v1/app/version`: the newest release, the lowest supported build, and what this
 * build should do. [title] and [message] are the customer app's words for the prompt (null for the partner app,
 * which has its own, and when there is nothing to say).
 */
@Serializable
data class AppRelease(
    val latestVersion: String = "",
    val latestBuild: Int = 0,
    val minimumBuild: Int = 0,
    val update: UpdateKind = UpdateKind.NONE,
    val storeUrl: String = "",
    val title: String? = null,
    val message: String? = null,
    val releaseNotes: String? = null,
)

/** Public, no sign-in: is [installed] up to date? Both apps' backends answer it. */
interface ReleaseApi {
    suspend fun release(installed: InstalledApp): AppRelease
}

/**
 * The platform's side of updating: which build is installed, read from the real build, and how to get the new one.
 *
 * Today [startUpdate] opens the store page (the Play Store app for this package on Android, else [AppRelease.storeUrl];
 * the App Store link on iOS). The seam for Google Play's in-app updates is here: a `PlayInAppUpdater` (not written
 * yet; it needs the app on Play and the Play Core library) would implement this and run a flexible update for
 * [UpdateKind.SOFT] and an immediate one for [UpdateKind.HARD], falling back to the store page when Play says no
 * update is available to it. Nothing else changes: the checker and the screens only call this interface.
 */
interface AppUpdater {
    val installed: InstalledApp

    /** Takes the person to the update for [release] (its [AppRelease.update] says how pressing it is). */
    fun startUpdate(release: AppRelease)
}

/** For tests and previews: a fixed installed build, and updates that only record that they were asked for. */
class RecordingUpdater(override val installed: InstalledApp) : AppUpdater {
    val started = mutableListOf<AppRelease>()
    override fun startUpdate(release: AppRelease) {
        started += release
    }
}

/**
 * The developer menu's pretend release over the backend's real [answer]: SOFT, a build newer than [installed];
 * HARD, and this build below the lowest supported. Null keeps the real answer.
 */
fun simulatedRelease(answer: AppRelease, installed: InstalledApp, kind: UpdateKind?): AppRelease = when (kind) {
    null, UpdateKind.NONE -> answer
    else -> answer.copy(
        latestVersion = if (answer.latestBuild > installed.build) answer.latestVersion else "${installed.version}.1",
        latestBuild = maxOf(answer.latestBuild, installed.build + 1),
        minimumBuild = if (kind == UpdateKind.HARD) installed.build + 1 else minOf(answer.minimumBuild, installed.build),
        update = kind,
        // The server's words were for its own answer; the app's own words fit the pretend one.
        title = null,
        message = null,
    )
}
