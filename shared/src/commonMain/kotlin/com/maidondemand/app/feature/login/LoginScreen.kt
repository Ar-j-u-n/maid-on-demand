package com.maidondemand.app.feature.login

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maidondemand.app.resources.Res
import com.maidondemand.app.ui.words
import com.maidondemand.core.api.DEMO_SIGN_IN_CODE
import com.maidondemand.core.api.SIGN_IN_CODE_LENGTH
import com.maidondemand.design.components.AppButton
import com.maidondemand.design.components.MobileNumberField
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.CodeEntryWords
import com.maidondemand.design.components.SignInCodeEntry
import com.maidondemand.design.motion.MotionLogin
import org.jetbrains.compose.resources.ExperimentalResourceApi

/** Where the login reel lives. Drop a clip there and it plays instead of the drawn scene. */
@OptIn(ExperimentalResourceApi::class)
internal fun loginVideoUri(): String? = runCatching { Res.getUri("files/login_background.mp4") }.getOrNull()

@Composable
fun LoginScreen(viewModel: LoginViewModel, onLoggedIn: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.signedIn) { if (state.signedIn) onLoggedIn() }
    val video = remember { loginVideoUri() }
    val t = words()

    MotionLogin(
        videoUri = video,
        brand = t["app.name"],
        title = t["login.title"],
        subtitle = t["login.subtitle"],
    ) {
        val challenge = state.challenge
        if (challenge != null) {
            SignInCodeEntry(
                sentTo = t("login.sentTo", "mobile" to challenge.mobile),
                code = state.code,
                onCodeChange = viewModel::onCodeChange,
                onVerify = viewModel::verifyCode,
                onResend = viewModel::resend,
                onChangeNumber = viewModel::changeNumber,
                length = SIGN_IN_CODE_LENGTH,
                error = state.codeError,
                busy = state.busy,
                resendIn = state.resendIn,
                hint = t("login.code.demoHint", "code" to DEMO_SIGN_IN_CODE),
                words = CodeEntryWords(
                    prompt = { length, sentTo -> t("login.code.prompt", "length" to "$length", "sentTo" to sentTo) },
                    field = t["login.code.field"],
                    verify = t["login.code.verify"],
                    resend = t["login.code.resend"],
                    resendIn = { t("login.code.resendIn", "seconds" to "$it") },
                    changeNumber = t["login.code.changeNumber"],
                ),
            )
        } else {
            MobileNumberField(
                value = state.mobile,
                onValueChange = viewModel::onMobileChange,
                label = t["login.mobile.label"],
                prefix = t["login.mobile.prefix"],
                error = state.mobileError,
                help = t["login.mobile.help"],
                enabled = !state.busy,
                onDone = viewModel::sendCode,
            )
            AppButton(t["login.sendCode"], onClick = viewModel::sendCode, busy = state.busy)
            BodyText(t("login.mobile.demoHint", "code" to DEMO_SIGN_IN_CODE), small = true)
        }
    }
}
