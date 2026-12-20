package com.maidondemand.app.feature.money

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.data.WalletRepository
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import com.maidondemand.core.util.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** What the last top-up did: [amount] rupees added, and [bonusPaise] of bonus lasting [bonusDays] days (0 for none). */
data class TopUpDone(val amount: Int, val bonusPaise: Long, val bonusDays: Int)

/** A friend's code was used: [reward] rupees came with it, or null when the reward is not known. */
data class CodeApplied(val reward: Int?)

/** Why the typed amount can't be added. The screen says it in the server's words. */
enum class AmountProblem {
    /** Not a whole number of rupees. */
    NOT_WHOLE_RUPEES,

    /** Outside the terms' smallest and largest top-up. */
    OUT_OF_RANGE,
}

data class MoneyUiState(
    val wallet: Load<Wallet>,
    val referral: Load<ReferralStatus>? = null,
    /** True while a reload the customer asked for by pulling the page down is in flight. */
    val refreshing: Boolean = false,
    /** The chip picked; ignored while [customAmount] has text. */
    val chosenAmount: Int? = null,
    val customAmount: String = "",
    val method: PaymentMethod = PaymentMethod.UPI,
    val adding: Boolean = false,
    /** What the last top-up did. */
    val added: TopUpDone? = null,
    val topUpError: String? = null,
    /** The last top-up's outcome is unknown (no answer): trying again with the same amount and method is safe. */
    val topUpUncertain: Boolean = false,
    val code: String = "",
    val applying: Boolean = false,
    val codeError: String? = null,
    val codeApplied: CodeApplied? = null,
) {
    private val terms get() = wallet.valueOrNull?.terms

    /** Rupees to add: the typed amount if any, else the chip. */
    val amount: Int?
        get() = if (customAmount.isNotEmpty()) customAmount.toIntOrNull() else chosenAmount ?: terms?.topUpOptions?.getOrNull(1)

    val amountProblem: AmountProblem?
        get() {
            if (customAmount.isEmpty()) return null
            val typed = amount ?: return AmountProblem.NOT_WHOLE_RUPEES
            val limits = terms ?: return null
            return if (typed in limits.minTopUp..limits.maxTopUp) null else AmountProblem.OUT_OF_RANGE
        }

    /** Paise of bonus the amount earns. */
    val bonusPaise: Long get() = amount?.let { terms?.bonusPaiseFor(it) } ?: 0

    val canAdd: Boolean get() = wallet is Load.Ready && amount != null && amountProblem == null && !adding
}

/**
 * Money: the balance, adding to it, and referral codes. A top-up keeps one idempotency key from the tap until a
 * definite answer, saved so a top-up interrupted by process death is resent (safely) on return; a retry can never
 * add the money twice.
 */
class MoneyViewModel(
    private val wallets: WalletRepository,
    private val ids: IdGenerator,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(
        MoneyUiState(
            wallet = wallets.cached()?.let { Load.Ready(it) } ?: Load.Loading,
            chosenAmount = saved[KEY_AMOUNT],
            method = saved.get<String>(KEY_METHOD)?.let { name -> PaymentMethod.entries.firstOrNull { it.name == name } } ?: PaymentMethod.UPI,
        ),
    )
    val state: StateFlow<MoneyUiState> = _state.asStateFlow()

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

    /** The balance and the invite reward, side by side. */
    private suspend fun fetch() = coroutineScope {
        launch {
            val wallet = try {
                Load.Ready(wallets.wallet())
            } catch (e: ApiError) {
                _state.value.wallet.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(wallet = wallet) }
        }
        launch { fetchReferral() }
    }

    private fun loadReferral() {
        viewModelScope.launch { fetchReferral() }
    }

    private suspend fun fetchReferral() {
        val referral = try {
            Load.Ready(wallets.referral())
        } catch (e: ApiError) {
            Load.Failed(e)
        }
        _state.update { it.copy(referral = referral) }
    }

    fun chooseAmount(amount: Int) {
        saved[KEY_AMOUNT] = amount
        _state.update { it.copy(chosenAmount = amount, customAmount = "", added = null, topUpError = null) }
    }

    fun onCustomAmountChange(text: String) =
        _state.update { it.copy(customAmount = text.filter(Char::isDigit).take(5), added = null, topUpError = null) }

    fun chooseMethod(method: PaymentMethod) {
        if (method == PaymentMethod.BALANCE) return
        saved[KEY_METHOD] = method.name
        _state.update { it.copy(method = method) }
    }

    /** Adds the chosen amount. Double-tap safe. */
    fun addMoney() {
        val s = _state.value
        if (!s.canAdd) return
        val amount = s.amount ?: return
        val request = "$amount|${s.method.name}"
        // The same request as an attempt whose answer never came: reuse its key, so it can't be added twice.
        val key = saved.get<String>(KEY_PENDING)?.takeIf { it.substringAfter('#') == request }?.substringBefore('#')
            ?: ids.idempotencyKey()
        resend("$key#$request")
    }

    private fun resend(pending: String) {
        saved[KEY_PENDING] = pending
        val key = pending.substringBefore('#')
        val (amountText, methodName) = pending.substringAfter('#').split('|')
        val amount = amountText.toInt()
        val method = PaymentMethod.valueOf(methodName)
        _state.update { it.copy(adding = true, added = null, topUpError = null) }
        viewModelScope.launch {
            try {
                val wallet = wallets.topUp(amount, method, key)
                saved.remove<String>(KEY_PENDING)
                val done = TopUpDone(amount, wallet.terms.bonusPaiseFor(amount), wallet.terms.bonusExpiryDays)
                _state.update {
                    it.copy(wallet = Load.Ready(wallet), adding = false, added = done, customAmount = "", topUpUncertain = false)
                }
            } catch (e: ApiError) {
                // A refusal or a decline is final: a new attempt gets a new key. No answer keeps the key.
                val definite = e is ApiError.PaymentDeclined || e is ApiError.Invalid || e is ApiError.IdempotencyMismatch
                if (definite) saved.remove<String>(KEY_PENDING)
                _state.update { it.copy(adding = false, topUpError = e.userMessage(), topUpUncertain = !definite) }
                if (!definite) refreshQuietly()
            }
        }
    }

    fun onCodeChange(text: String) =
        _state.update { it.copy(code = text.filter(Char::isLetterOrDigit).take(12).uppercase(), codeError = null) }

    fun applyCode() {
        val s = _state.value
        if (s.applying || s.code.isBlank()) return
        _state.update { it.copy(applying = true, codeError = null) }
        viewModelScope.launch {
            try {
                val wallet = wallets.useReferralCode(s.code)
                val applied = CodeApplied(s.referral?.valueOrNull?.refereeReward)
                _state.update {
                    it.copy(wallet = Load.Ready(wallet), applying = false, code = "", codeApplied = applied)
                }
                loadReferral()
            } catch (e: ApiError) {
                _state.update { it.copy(applying = false, codeError = e.userMessage()) }
            }
        }
    }

    private fun refreshQuietly() {
        viewModelScope.launch {
            try {
                val wallet = wallets.wallet()
                _state.update { it.copy(wallet = Load.Ready(wallet)) }
            } catch (_: ApiError) {
                // Still unknown; the notice already says so.
            }
        }
    }

    private companion object {
        const val KEY_PENDING = "top_up_pending" // "<key>#<amount>|<method>"
        const val KEY_AMOUNT = "top_up_amount"
        const val KEY_METHOD = "top_up_method"
    }
}
