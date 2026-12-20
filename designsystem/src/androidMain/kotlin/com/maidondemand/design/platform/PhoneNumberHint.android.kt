package com.maidondemand.design.platform

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.GetPhoneNumberHintIntentRequest
import com.google.android.gms.auth.api.identity.Identity

@Composable
actual fun rememberPhoneNumberHint(onPicked: (String) -> Unit): (() -> Unit)? {
    val activity = LocalContext.current.activity() ?: return null
    val latest by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            // Throws if the result holds no number; then nothing was picked.
            runCatching { Identity.getSignInClient(activity).getPhoneNumberFromIntent(result.data) }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let(latest)
        }
    }
    return remember(activity, launcher) {
        {
            // Without Google Play services or a number on the phone the request fails; typing still works, so the
            // failure is left alone.
            Identity.getSignInClient(activity)
                .getPhoneNumberHintIntent(GetPhoneNumberHintIntentRequest.builder().build())
                .addOnSuccessListener { pending ->
                    runCatching { launcher.launch(IntentSenderRequest.Builder(pending.intentSender).build()) }
                }
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
