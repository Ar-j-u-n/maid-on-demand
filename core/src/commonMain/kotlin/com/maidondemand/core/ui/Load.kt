package com.maidondemand.core.ui

import com.maidondemand.core.api.ApiError

/** A screen's remote data: loading, loaded, or failed with an error to show. Shared by both apps. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val error: Throwable) : Load<Nothing> {
        val isOffline: Boolean get() = error is ApiError.Offline
        val message: String get() = error.userMessage()
    }

    val valueOrNull: T? get() = (this as? Ready<T>)?.value
}

/** Text safe to show a person: our own errors are written for them; anything else is not. */
fun Throwable.userMessage(): String = (this as? ApiError)?.message ?: "Something went wrong. Please try again."
