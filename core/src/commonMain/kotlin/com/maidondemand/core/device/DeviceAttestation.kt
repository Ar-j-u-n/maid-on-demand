package com.maidondemand.core.device

/**
 * A request the server may ask the phone to prove itself on: the actions of the server's `IntegrityPolicy`
 * (`integrity.actions` in its application.yml), by the same names. A client marks such a request with
 * `sensitive(action)` ([DeviceHeaders]), which asks [DeviceAttestation] for a token to send with it.
 */
enum class SensitiveAction(val wire: String) {
    PARTNER_SIGN_IN("partner-sign-in"),
    PARTNER_ARRIVED("partner-arrived"),
    PARTNER_START("partner-start"),
    WALLET_TOP_UP("wallet-top-up"),
    GIFT_CARD_BUY("gift-card-buy"),
    REFERRAL("referral"),
}

/** What the platform could say about this phone for one request. */
sealed interface Attestation {
    /** A fresh, single-use token from the platform, sent as `X-Device-Attestation` for the server to verify. */
    data class Token(val value: String) : Attestation {
        override fun toString() = "Token(…)" // a credential: never in a log
    }

    /** No token: not set up, not supported, or the platform's service failed. The request is sent without one. */
    data class Unavailable(val reason: String) : Attestation
}

/**
 * Asks the platform to vouch that this is a real phone running our unmodified app, for one [SensitiveAction]. The
 * server decides what a missing or failed proof means (its integrity policy: off, record or block), so a client never
 * refuses to send a request for want of one.
 *
 * Today every implementation answers [Attestation.Unavailable]: Google Play Integrity and Apple App Attest only work
 * for an app published and signed through Play and the App Store. When they are:
 * - **Android** (`PlayIntegrityAttestation`): add `com.google.android.play:integrity`, prepare a
 *   `StandardIntegrityTokenProvider` once with the Cloud project number, and per call `request(...)` a token with
 *   `requestHash` = SHA-256 of the action's wire name and the request's idempotency key or body. The server's verifier
 *   decodes it with Google's `decodeIntegrityToken` and checks the package, certificate digest, app and device
 *   verdicts and the hash.
 * - **iOS** (`AppAttestAttestation`): with `DCAppAttestService`, generate a key once, attest it against a server
 *   challenge (the server keeps the key's public part), then per call `generateAssertion` over the same request hash.
 *   The server's verifier checks the assertion's signature and counter.
 * Nothing else in the apps changes: the clients already send whatever token this returns.
 */
fun interface DeviceAttestation {
    suspend fun attest(action: SensitiveAction): Attestation

    companion object {
        /** No attestation at all: the web portal, tests and previews. */
        val NONE = DeviceAttestation { Attestation.Unavailable("no attestation on this platform") }
    }
}
