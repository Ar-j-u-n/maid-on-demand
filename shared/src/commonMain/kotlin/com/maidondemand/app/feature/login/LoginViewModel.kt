package com.maidondemand.app.feature.login

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.data.SessionRepository
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.ui.CodeSignIn
import com.maidondemand.core.ui.CodeSignInState
import com.maidondemand.core.ui.userMessage
import kotlinx.coroutines.flow.StateFlow

/**
 * Sign-in by SMS code: number, then the code. The number survives process death; a code step that
 * was interrupted starts again from the number (the code may have expired meanwhile anyway).
 */
class LoginViewModel(
    session: SessionRepository,
    clock: AppClock,
    saved: SavedStateHandle,
) : ViewModel() {
    private val flow = CodeSignIn(
        scope = viewModelScope,
        clock = clock,
        request = session::requestCode,
        verify = { challenge, code -> session.verify(challenge, code) },
        message = { it.userMessage() },
        mobile = saved[KEY_MOBILE] ?: "",
        onMobileSaved = { saved[KEY_MOBILE] = it },
    )
    val state: StateFlow<CodeSignInState> = flow.state

    fun onMobileChange(input: String) = flow.onMobileChange(input)
    fun onCodeChange(input: String) = flow.onCodeChange(input)
    fun sendCode() = flow.sendCode()
    fun verifyCode() = flow.verifyCode()
    fun resend() = flow.resend()
    fun changeNumber() = flow.changeNumber()

    private companion object {
        const val KEY_MOBILE = "mobile"
    }
}
