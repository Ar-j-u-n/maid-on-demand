package com.maidondemand.core.release

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * This app's build as Android knows it (versionName and versionCode from the package manager, so the numbers in
 * build.gradle.kts are the only place they're set), and updates through the Play Store: its app if there is one,
 * else the store page in the browser. Google Play's in-app update would replace [startUpdate]; see [AppUpdater].
 */
class AndroidAppUpdater(private val context: Context, app: AppKind) : AppUpdater {

    override val installed: InstalledApp = run {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val build = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
        InstalledApp(app, AppPlatform.ANDROID, info.versionName ?: "0", build)
    }

    override fun startUpdate(release: AppRelease) {
        val store = Uri.parse("market://details?id=${context.packageName}")
        val web = Uri.parse(release.storeUrl.ifBlank { "https://play.google.com/store/apps/details?id=${context.packageName}" })
        if (!open(store)) open(web)
    }

    private fun open(uri: Uri): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
