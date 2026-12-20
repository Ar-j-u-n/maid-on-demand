package com.maidondemand.app.feature.pass

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.store.PassInfo
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import com.maidondemand.core.util.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PassUiState(
    val pass: Load<PassInfo> = Load.Loading,
    val method: PaymentMethod = PaymentMethod.UPI,
    val buying: Boolean = false,
    val bought: Boolean = false,
    val error: String? = null,
    /** No answer came: buying again is safe (the same key), and charges at most once. */
    val uncertain: Boolean = false,
    /** True while a reload the customer asked for by pulling the page down is in flight. */
    val refreshing: Boolean = false,
) {
    val canBuy: Boolean
        get() = !buying && pass.valueOrNull?.let { it.onSale && it.current == null } == true
}

/**
 * The Pass: what it costs and covers, and buying it. Like a top-up, a purchase keeps one idempotency key from the
 * tap until a definite answer (saved, so one interrupted by process death is resent on return): never charged twice.
 */
class PassViewModel(
    private val store: StoreApi,
    private val ids: IdGenerator,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(
        PassUiState(
            method = saved.get<String>(KEY_METHOD)?.let { name -> PaymentMethod.entries.firstOrNull { it.name == name } }
                ?: PaymentMethod.UPI,
        ),
    )
    val state: StateFlow<PassUiState> = _state.asStateFlow()

    init {
        val pending = saved.get<String>(KEY_PENDING)
        if (pending != null) resend(pending) else load()
    }

    fun load() {
        viewModelScope.launch { fetch() }
    }

    /** The customer pulled the page down: load it again and show the spinner until it is back. */
    fun pull() {
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try { fetch() } finally { _state.update { it.copy(refreshing = false) } }
        }
    }

    private suspend fun fetch() {
        val pass = try {
            Load.Ready(store.pass())
        } catch (e: ApiError) {
            _state.value.pass.takeIf { it is Load.Ready } ?: Load.Failed(e)
        }
        _state.update { it.copy(pass = pass) }
    }

    fun chooseMethod(method: PaymentMethod) {
        saved[KEY_METHOD] = method.name
        _state.update { it.copy(method = method, error = null) }
    }

    /** Double-tap safe. */
    fun buy() {
        val s = _state.value
        if (!s.canBuy) return
        // The same method as an attempt whose answer never came: reuse its key, so it can't be charged twice.
        val key = saved.get<String>(KEY_PENDING)?.takeIf { it.substringAfter('#') == s.method.name }?.substringBefore('#')
            ?: ids.idempotencyKey()
        resend("$key#${s.method.name}")
    }

    private fun resend(pending: String) {
        saved[KEY_PENDING] = pending
        val key = pending.substringBefore('#')
        val method = PaymentMethod.valueOf(pending.substringAfter('#'))
        _state.update { it.copy(buying = true, error = null) }
        viewModelScope.launch {
            try {
                val pass = store.buyPass(method, key)
                saved.remove<String>(KEY_PENDING)
                _state.update { it.copy(pass = Load.Ready(pass), buying = false, bought = true, uncertain = false) }
            } catch (e: ApiError) {
                // A refusal or a decline is final: a new attempt gets a new key. No answer keeps the key.
                val definite = e is ApiError.PaymentDeclined || e is ApiError.Invalid || e is ApiError.IdempotencyMismatch
                if (definite) saved.remove<String>(KEY_PENDING)
                _state.update { it.copy(buying = false, error = e.userMessage(), uncertain = !definite) }
                if (!definite) load()
            }
        }
    }

    private companion object {
        const val KEY_PENDING = "pass_pending" // "<key>#<method>"
        const val KEY_METHOD = "pass_method"
    }
}
