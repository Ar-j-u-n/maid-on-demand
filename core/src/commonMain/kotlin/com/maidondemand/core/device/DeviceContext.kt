package com.maidondemand.core.device

import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.storage.KeyValueStore
import kotlin.uuid.Uuid

/**
 * What every request tells the maid-booking server about the app and the phone it runs on, as compact headers
 * ([headers]). The server logs it with each request and keeps it with the signed-in session, so support and the admin
 * portal can tell which app, build and phone something came from (the server's `ClientInfoFilter`).
 *
 * Only what helps support and is not a hardware identifier: no IMEI, serial number, MAC address, Android ID or
 * advertising id. [installId] is a random UUID this install made on its first launch ([InstallId]); reinstalling the
 * app makes a new one. Every value is a claim, not a proof; the proof of a genuine phone is [DeviceAttestation].
 *
 * Built once per process by the platform: `androidDeviceContext` and `iosDeviceContext` in core, `browserDevice` in the
 * admin portal.
 *
 * @property app which app: `customer`, `partner` or `admin`
 * @property platform `android`, `ios` or `web`
 * @property version the version people read (1.0); null where there is none (the portal)
 * @property build the store's build number; null where there is none
 * @property osVersion the operating system's version (15, 18.2)
 * @property manufacturer who made the phone (samsung, Apple)
 * @property model the model (SM-S911B, iPhone15,3)
 * @property locale the phone's language and region as a BCP 47 tag (en-IN)
 * @property timeZone the phone's time zone id (Asia/Kolkata); for support only, never for showing times (IST is)
 */
data class DeviceContext(
    val app: String,
    val platform: String,
    val version: String? = null,
    val build: Int? = null,
    val osVersion: String? = null,
    val manufacturer: String? = null,
    val model: String? = null,
    val locale: String? = null,
    val timeZone: String? = null,
    val installId: String,
) {
    /**
     * The request headers, each value cleaned as the server cleans it (letters, digits, spaces and `. _ - + : / ( ) ,`
     * only, at most [MAX_LENGTH] characters), so a strange model name can't break a request; empty values are left out.
     */
    fun headers(): Map<String, String> = listOf(
        ClientHeaders.APP to app,
        ClientHeaders.VERSION to version,
        ClientHeaders.BUILD to build?.toString(),
        ClientHeaders.PLATFORM to platform,
        ClientHeaders.OS to osVersion,
        ClientHeaders.DEVICE to listOfNotNull(manufacturer, model).joinToString(" "),
        ClientHeaders.LOCALE to locale,
        ClientHeaders.TIME_ZONE to timeZone,
        ClientHeaders.INSTALL_ID to installId,
    ).mapNotNull { (name, value) -> clean(value)?.let { name to it } }.toMap()

    companion object {
        /** The longest header value the server keeps. */
        const val MAX_LENGTH = 64

        private val NOT_ALLOWED = Regex("[^A-Za-z0-9 ._+:/(),-]")
        private val SPACES = Regex(" {2,}")

        /** One of the two phone apps, from what the update checker already knows about the build ([InstalledApp]). */
        fun of(
            installed: InstalledApp,
            osVersion: String?,
            manufacturer: String?,
            model: String?,
            locale: String?,
            timeZone: String?,
            installId: String,
        ) = DeviceContext(
            app = installed.app.wire,
            platform = installed.platform.wire,
            version = installed.version,
            build = installed.build,
            osVersion = osVersion,
            manufacturer = manufacturer,
            model = model,
            locale = locale,
            timeZone = timeZone,
            installId = installId,
        )

        internal fun clean(raw: String?): String? =
            raw?.replace(NOT_ALLOWED, "")?.replace(SPACES, " ")?.trim()?.take(MAX_LENGTH)?.trim()?.ifEmpty { null }
    }
}

/** The header names, as the server reads them (`ClientInfoFilter`). */
object ClientHeaders {
    const val APP = "X-Client-App"
    const val VERSION = "X-Client-Version"
    const val BUILD = "X-Client-Build"
    const val PLATFORM = "X-Client-Platform"
    const val OS = "X-Client-OS"
    const val DEVICE = "X-Client-Device"
    const val LOCALE = "X-Client-Locale"
    const val TIME_ZONE = "X-Client-TimeZone"
    const val INSTALL_ID = "X-Install-Id"

    /** The platform's attestation token, on sensitive calls only ([SensitiveAction]). */
    const val ATTESTATION = "X-Device-Attestation"
}

/**
 * This install's random id: a UUID made on the first launch and kept in the app's own storage, so it survives
 * sign-out and updates but not a reinstall or "clear data". It names an install, not a person or a phone.
 */
object InstallId {
    private const val KEY = "device.installId"
    private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    /** The id kept in [store], made and kept now if there is none (or what is there isn't one). */
    fun of(store: KeyValueStore): String =
        store.getString(KEY)?.takeIf { UUID.matches(it) } ?: Uuid.random().toString().also { store.putString(KEY, it) }
}
