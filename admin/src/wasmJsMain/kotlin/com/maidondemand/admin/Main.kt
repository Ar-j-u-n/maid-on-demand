package com.maidondemand.admin

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.maidondemand.core.admin.HttpAdminApi
import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.device.InstallId
import com.maidondemand.core.storage.KeyValueStore
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.sessionStorage
import kotlinx.browser.window

/** js-joda's time-zone database: without it, India time can't be read in the browser. */
@JsModule("@js-joda/timezone")
external object JsJodaTimeZoneModule

/** Starts the portal in the page served at /admin/. The API is on the same origin as the page. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    JsJodaTimeZoneModule // loads the database before any date is shown
    val session = AdminSession(SessionStore)
    val api = HttpAdminApi(
        baseUrl = { window.location.origin },
        token = session::token,
        onSessionEnded = session::clear,
        device = browserDevice(),
    )
    val navigator = Navigator(BrowserLocation)
    ComposeViewport(document.body!!) {
        AdminApp(api, session, navigator, mediaBase = window.location.origin)
    }
}

/**
 * The portal and the browser, for the headers every request sends: the browser's language and time zone and a random
 * install id kept in local storage (one per browser profile, across tabs). The browser sends its own User-Agent, so
 * no operating system or model is added here.
 */
private fun browserDevice() = DeviceContext(
    app = "admin",
    platform = "web",
    locale = window.navigator.language,
    timeZone = browserTimeZone(),
    installId = InstallId.of(BrowserStore),
)

private fun browserTimeZone(): String = js("Intl.DateTimeFormat().resolvedOptions().timeZone")

/** The browser's local storage: kept across tabs and restarts (only the install id lives here). */
private object BrowserStore : KeyValueStore {
    override fun getString(key: String): String? = localStorage.getItem(key)
    override fun putString(key: String, value: String) = localStorage.setItem(key, value)
    override fun remove(key: String) = localStorage.removeItem(key)
}

/** The tab's session storage: the admin stays signed in across reloads, until the tab is closed. */
private object SessionStore : KeyValueStore {
    override fun getString(key: String): String? = sessionStorage.getItem(key)
    override fun putString(key: String, value: String) = sessionStorage.setItem(key, value)
    override fun remove(key: String) = sessionStorage.removeItem(key)
}

/** The address bar's hash: `#/partners/pro-asha`. */
private object BrowserLocation : Location {
    override fun read(): String = window.location.hash
    override fun push(path: String) {
        window.location.hash = path
    }
    override fun back() = window.history.back()
    override fun listen(onChange: (String) -> Unit) {
        window.addEventListener("hashchange") { onChange(window.location.hash) }
    }
}
