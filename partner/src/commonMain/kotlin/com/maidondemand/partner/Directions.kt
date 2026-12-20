package com.maidondemand.partner

import com.maidondemand.core.store.LatLng

/**
 * Directions to a customer from wherever the professional is, as a maps link both phones open in a maps app (Google
 * Maps when it's installed, the browser otherwise): to the pinned [point] when the customer pinned their address,
 * else to the [address] as written, which already names its city.
 */
fun directionsUrl(point: LatLng?, address: String): String {
    val destination = point?.let { "${it.lat},${it.lng}" } ?: address.encodeForUrl()
    return "https://www.google.com/maps/dir/?api=1&destination=$destination"
}

private fun String.encodeForUrl(): String = buildString {
    this@encodeForUrl.encodeToByteArray().forEach { byte ->
        val c = byte.toInt().toChar()
        when {
            c.isLetterOrDigit() && byte >= 0 -> append(c)
            c == '-' || c == '.' || c == '_' || c == '~' -> append(c)
            c == ' ' -> append('+')
            else -> append('%').append(((byte.toInt() and 0xFF) + 0x100).toString(16).substring(1).uppercase())
        }
    }
}
