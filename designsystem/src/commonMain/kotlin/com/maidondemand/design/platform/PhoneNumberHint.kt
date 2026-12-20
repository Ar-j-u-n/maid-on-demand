package com.maidondemand.design.platform

import androidx.compose.runtime.Composable

/**
 * The phone's own list of its numbers, to pick one instead of typing it. On Android this is Google's Phone Number
 * Hint: a sheet with the numbers of the phone's SIMs, shown by Google Play services without any permission and
 * without signing in to Google; nothing reaches the app unless a number is picked.
 *
 * Returns a function that opens the list, or null where the platform has none (iPhone offers the number above the
 * keyboard instead). [onPicked] gets the number as the phone gives it, such as "+919876543210". A dismissed list, or
 * a phone without Google Play services or a known number, does nothing: the number is typed as usual.
 */
@Composable
expect fun rememberPhoneNumberHint(onPicked: (String) -> Unit): (() -> Unit)?
