package com.maidondemand.core.release

import platform.Foundation.NSBundle
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

/**
 * This app's build as iOS knows it (CFBundleShortVersionString and CFBundleVersion from Info.plist), and updates
 * through the App Store link the server gives ([AppRelease.storeUrl]).
 */
class IosAppUpdater(app: AppKind) : AppUpdater {

    override val installed: InstalledApp = run {
        val info = NSBundle.mainBundle.infoDictionary
        val version = info?.get("CFBundleShortVersionString") as? String ?: "0"
        val build = (info?.get("CFBundleVersion") as? String)?.toIntOrNull() ?: 0
        InstalledApp(app, AppPlatform.IOS, version, build)
    }

    override fun startUpdate(release: AppRelease) {
        val url = NSURL.URLWithString(release.storeUrl) ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }
}
