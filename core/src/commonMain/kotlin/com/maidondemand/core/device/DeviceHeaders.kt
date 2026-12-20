package com.maidondemand.core.device

import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.util.AttributeKey

/** Settings for [DeviceHeaders]: install it with [identifyDevice]. */
class DeviceHeadersConfig {
    /** Sent on every request; null sends nothing (tests that don't care). */
    var device: DeviceContext? = null

    /** Asked for a token on requests marked [sensitive]. */
    var attestation: DeviceAttestation = DeviceAttestation.NONE
}

private val SensitiveKey = AttributeKey<SensitiveAction>("SensitiveAction")

/**
 * The one place the apps' HTTP clients describe the phone: every request gets the [DeviceContext] headers, and a
 * request marked [sensitive] also gets the platform's attestation token when there is one. Every client of the
 * maid-booking server installs it ([identifyDevice]), so no call can forget.
 */
val DeviceHeaders = createClientPlugin("DeviceHeaders", ::DeviceHeadersConfig) {
    val headers = pluginConfig.device?.headers().orEmpty()
    val attestation = pluginConfig.attestation
    onRequest { request, _ ->
        headers.forEach { (name, value) -> if (!request.headers.contains(name)) request.headers.append(name, value) }
        val action = request.attributes.getOrNull(SensitiveKey) ?: return@onRequest
        val proof = attestation.attest(action)
        if (proof is Attestation.Token) request.headers[ClientHeaders.ATTESTATION] = proof.value
    }
}

/** Sends [device]'s headers on every request of this client, and [attestation]'s token on [sensitive] ones. */
fun HttpClientConfig<*>.identifyDevice(device: DeviceContext?, attestation: DeviceAttestation = DeviceAttestation.NONE) {
    install(DeviceHeaders) {
        this.device = device
        this.attestation = attestation
    }
}

/** Marks this request as [action]: the phone is asked for an attestation token to send with it. */
fun HttpRequestBuilder.sensitive(action: SensitiveAction) {
    attributes.put(SensitiveKey, action)
}
