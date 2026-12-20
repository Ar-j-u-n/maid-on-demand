package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.Session
import com.maidondemand.core.input.Validation
import com.maidondemand.core.time.AppClock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * The built-in server's sign-in, by the server's rules: a code lasts [CODE_VALID], allows [CODE_ATTEMPTS] tries, and
 * another may be asked for after [RESEND_AFTER]. No SMS is sent: the code is always [DEMO_SIGN_IN_CODE]. Codes live in
 * memory only; a restart simply means asking for a new one.
 *
 * Not locked itself: [BuiltInServer] calls it with its lock held.
 */
internal class SignInCodes(private val clock: AppClock) {
    private val challenges = mutableMapOf<String, PendingCode>()
    private var codesIssued = 0

    fun request(mobile: String): CodeChallenge {
        val normalized = Validation.normalizeMobile(mobile)
            ?: throw ApiError.Invalid("mobile", "Enter a valid 10-digit Indian mobile number.")
        val now = clock.now()
        challenges.values.filter { it.mobile == normalized }.maxByOrNull { it.issuedAt }?.let { last ->
            val wait = (last.issuedAt + RESEND_AFTER) - now
            if (wait.isPositive()) {
                throw ApiError.RateLimited(wait.inWholeSeconds + 1, "Wait a little before asking for another code.")
            }
        }
        val challenge = PendingCode(id = "otp-${++codesIssued}", mobile = normalized, issuedAt = now)
        challenges[challenge.id] = challenge
        return CodeChallenge(challenge.id, normalized, resendAt = now + RESEND_AFTER)
    }

    fun verify(challengeId: String, code: String): Session {
        val pending = challenges[challengeId]
            ?: throw ApiError.Invalid("code", "This code has expired. Ask for a new one.")
        when {
            pending.used -> throw ApiError.Invalid("code", "This code was already used. Ask for a new one.")
            clock.now() > pending.issuedAt + CODE_VALID ->
                throw ApiError.Invalid("code", "This code has expired. Ask for a new one.")
            pending.attempts >= CODE_ATTEMPTS ->
                throw ApiError.Invalid("code", "Too many wrong codes. Ask for a new one.")
        }
        if (code.trim() != DEMO_SIGN_IN_CODE) {
            val updated = pending.copy(attempts = pending.attempts + 1)
            challenges[challengeId] = updated
            val left = CODE_ATTEMPTS - updated.attempts
            throw ApiError.Invalid("code", if (left > 0) "Wrong code: $left tries left." else "Too many wrong codes. Ask for a new one.")
        }
        challenges[challengeId] = pending.copy(used = true)
        return Session(customerId = "cust-${pending.mobile}", mobile = pending.mobile)
    }

    private data class PendingCode(
        val id: String,
        val mobile: String,
        val issuedAt: Instant,
        val attempts: Int = 0,
        val used: Boolean = false,
    )

    private companion object {
        val CODE_VALID = 5.minutes
        val RESEND_AFTER = 30.seconds
        const val CODE_ATTEMPTS = 5
    }
}
