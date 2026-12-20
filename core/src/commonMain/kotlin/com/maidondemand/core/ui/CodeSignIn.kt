package com.maidondemand.core.ui

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.SIGN_IN_CODE_LENGTH
import com.maidondemand.core.input.Validation
import com.maidondemand.core.time.AppClock
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CodeSignInState(
    val mobile: String = "",
    /** Set once a code was sent: the screen shows the code step. */
    val challenge: CodeChallenge? = null,
    val code: String = "",
    val mobileError: String? = null,
    val codeError: String? = null,
    val busy: Boolean = false,
    /** Seconds until "Resend code" works; 0 when it does. */
    val resendIn: Int = 0,
    val signedIn: Boolean = false,
) {
    val onCodeStep: Boolean get() = challenge != null
}

/**
 * Sign-in by SMS code, shared by the customer and partner apps: number, then code, with a resend
 * countdown. Each app's view model owns one and supplies its own calls and wording.
 *
 * @param request sends a code to the number
 * @param verify checks the code and stores the session
 * @param message the app's words for a failure
 */
class CodeSignIn(
    private val scope: CoroutineScope,
    private val clock: AppClock,
    private val request: suspend (mobile: String) -> CodeChallenge,
    private val verify: suspend (CodeChallenge, code: String) -> Unit,
    private val message: (Throwable) -> String,
    mobile: String = "",
    /** Called with the number as typed, e.g. to keep it across process death. */
    private val onMobileSaved: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(CodeSignInState(mobile = mobile))
    val state: StateFlow<CodeSignInState> = _state.asStateFlow()

    private var countdown: Job? = null

    /**
     * The number as typed, pasted or picked from the phone. A picked or pasted number may carry +91 or a leading 0;
     * typing gives bare digits. The tenth digit completes the number, so the code is sent without the button.
     */
    fun onMobileChange(input: String) {
        val before = _state.value.mobile
        val digits = mobileDigits(input)
        onMobileSaved(digits)
        _state.update { it.copy(mobile = digits, mobileError = null) }
        if (digits.length == 10 && before.length < 10 && !_state.value.onCodeStep) sendCode()
    }

    /** The number's own 10 digits: a leading +91 (or a 0 before 10 digits) is the country code, not part of it. */
    private fun mobileDigits(input: String): String {
        var digits = input.filter { it.isDigit() }
        if (input.trim().startsWith("+91")) digits = digits.drop(2)
        else if (digits.length == 11 && digits.startsWith("0")) digits = digits.drop(1)
        return digits.take(10)
    }

    fun onCodeChange(input: String) {
        _state.update { it.copy(code = input.filter(Char::isDigit).take(SIGN_IN_CODE_LENGTH), codeError = null) }
    }

    /** Step one: send a code. */
    fun sendCode() {
        val s = _state.value
        if (s.busy) return
        Validation.mobileError(s.mobile)?.let { error ->
            _state.update { it.copy(mobileError = error) }
            return
        }
        _state.update { it.copy(busy = true, mobileError = null) }
        scope.launch {
            try {
                val challenge = request(s.mobile)
                _state.update { it.copy(busy = false, challenge = challenge, code = "", codeError = null) }
                startCountdown(challenge)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (e is ApiError.RateLimited) startCountdown(e.retryAfterSeconds.toInt())
                _state.update { it.copy(busy = false, mobileError = message(e)) }
            }
        }
    }

    /** Step two: check the code. Called when the last digit is typed, or from the button. */
    fun verifyCode() {
        val s = _state.value
        val challenge = s.challenge ?: return
        if (s.busy) return
        if (s.code.length < SIGN_IN_CODE_LENGTH) {
            _state.update { it.copy(codeError = "Enter the $SIGN_IN_CODE_LENGTH-digit code.") }
            return
        }
        _state.update { it.copy(busy = true, codeError = null) }
        scope.launch {
            try {
                verify(challenge, s.code)
                countdown?.cancel()
                _state.update { it.copy(busy = false, signedIn = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // A wrong code is cleared so the next try starts from the first box.
                val wrongCode = e is ApiError.Invalid && e.field == "code"
                _state.update { it.copy(busy = false, code = if (wrongCode) "" else it.code, codeError = message(e)) }
            }
        }
    }

    /** Sends a new code to the same number. */
    fun resend() {
        val s = _state.value
        if (s.busy || s.resendIn > 0 || s.challenge == null) return
        _state.update { it.copy(busy = true, codeError = null) }
        scope.launch {
            try {
                val challenge = request(s.mobile)
                _state.update { it.copy(busy = false, challenge = challenge, code = "") }
                startCountdown(challenge)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (e is ApiError.RateLimited) startCountdown(e.retryAfterSeconds.toInt())
                _state.update { it.copy(busy = false, codeError = message(e)) }
            }
        }
    }

    /** Back to the number step, e.g. to fix a typo. */
    fun changeNumber() {
        countdown?.cancel()
        _state.update { it.copy(challenge = null, code = "", codeError = null, resendIn = 0, busy = false) }
    }

    private fun startCountdown(challenge: CodeChallenge) =
        startCountdown((challenge.resendAt - clock.now()).inWholeSeconds.toInt().coerceAtLeast(0))

    /** Counts down whole seconds (not clock readings, so a frozen test clock still ends). */
    private fun startCountdown(seconds: Int) {
        countdown?.cancel()
        _state.update { it.copy(resendIn = seconds) }
        if (seconds <= 0) return
        countdown = scope.launch {
            var left = seconds
            while (left > 0) {
                delay(1.seconds)
                left--
                _state.update { it.copy(resendIn = left) }
            }
        }
    }
}
