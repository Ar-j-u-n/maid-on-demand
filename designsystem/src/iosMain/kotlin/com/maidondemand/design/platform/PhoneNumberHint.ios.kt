package com.maidondemand.design.platform

import androidx.compose.runtime.Composable

/** No list of the phone's numbers here: the number is typed (or offered by the keyboard). */
@Composable
actual fun rememberPhoneNumberHint(onPicked: (String) -> Unit): (() -> Unit)? = null
