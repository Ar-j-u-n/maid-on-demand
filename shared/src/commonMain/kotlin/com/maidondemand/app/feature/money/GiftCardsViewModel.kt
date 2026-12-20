package com.maidondemand.app.feature.money

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.store.GiftCard
import com.maidondemand.core.store.GiftCards
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.ui.Load
import com.maidondemand.core.ui.userMessage
import com.maidondemand.core.util.IdGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Buying a card: the sheet is open while [open]; [bought] is the card to share once it's paid for. */
data class GiftCardBuy(
    val open: Boolean = false,
    val amount: Int? = null,
    val method: PaymentMethod = PaymentMethod.UPI,
    val busy: Boolean = false,
    val error: String? = null,
    /** No answer came: paying again is safe (the same key) and charges at most once. */
    val uncertain: Boolean = false,
    val bought: GiftCard? = null,
) {
    val canPay: Boolean get() = !busy && amount != null && bought == null
}

/** Redeeming a code: [added] is the card's value once it's in Money. */
data class GiftCardRedeem(
    val open: Boolean = false,
    val code: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val added: Boolean = false,
)

data class GiftCardsUiState(
    val cards: Load<GiftCards> = Load.Loading,
    val buy: GiftCardBuy = GiftCardBuy(),
    val redeem: GiftCardRedeem = GiftCardRedeem(),
    /** Counts redemptions, so Money reloads its balance after each. */
    val redemptions: Int = 0,
)

/**
 * Gift cards on Money: buying one to share (simulated UPI or card) and adding a code someone shared into Money as
 * cash. A purchase keeps one idempotency key from the tap until a definite answer, saved so one interrupted by
 * process death is resent on return: a card is never paid for twice.
 */
class GiftCardsViewModel(
    private val api: RelationshipApi,
    private val ids: IdGenerator,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val _state = MutableStateFlow(GiftCardsUiState())
    val state: StateFlow<GiftCardsUiState> = _state.asStateFlow()

    init {
        load()
        saved.get<String>(KEY_PENDING)?.let { pending ->
            val (_, amount, method) = pending.split('#')
            _state.update { it.copy(buy = GiftCardBuy(open = true, amount = amount.toInt(), method = PaymentMethod.valueOf(method))) }
            send(pending)
        }
    }

    fun load() {
        viewModelScope.launch {
            val cards = try {
                Load.Ready(api.giftCards())
            } catch (e: ApiError) {
                _state.value.cards.takeIf { it is Load.Ready } ?: Load.Failed(e)
            }
            _state.update { it.copy(cards = cards) }
        }
    }

    // ---- Buying ----

    fun openBuy() = _state.update { it.copy(buy = GiftCardBuy(open = true, amount = it.cards.valueOrNull?.terms?.amounts?.firstOrNull())) }

    fun chooseAmount(amount: Int) = editBuy { it.copy(amount = amount, error = null) }

    fun chooseMethod(method: PaymentMethod) = editBuy { it.copy(method = method, error = null) }

    fun closeBuy() {
        if (!_state.value.buy.busy) _state.update { it.copy(buy = GiftCardBuy()) }
    }

    /** Double-tap safe. The same amount and method as an attempt whose answer never came reuse its key. */
    fun pay() {
        val buy = _state.value.buy
        val amount = buy.amount ?: return
        if (!buy.canPay) return
        val wanted = "#$amount#${buy.method.name}"
        val key = saved.get<String>(KEY_PENDING)?.takeIf { it.endsWith(wanted) }?.substringBefore('#') ?: ids.idempotencyKey()
        send(key + wanted)
    }

    private fun send(pending: String) {
        saved[KEY_PENDING] = pending
        val (key, amount, method) = pending.split('#')
        editBuy { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val card = api.buyGiftCard(amount.toInt(), PaymentMethod.valueOf(method), key)
                saved.remove<String>(KEY_PENDING)
                editBuy { it.copy(busy = false, uncertain = false, bought = card) }
                load()
            } catch (e: ApiError) {
                // A refusal or a decline is final: a new attempt gets a new key. No answer keeps the key.
                val definite = e is ApiError.PaymentDeclined || e is ApiError.Invalid || e is ApiError.IdempotencyMismatch
                if (definite) saved.remove<String>(KEY_PENDING)
                editBuy { it.copy(busy = false, error = e.userMessage(), uncertain = !definite) }
            }
        }
    }

    private fun editBuy(change: (GiftCardBuy) -> GiftCardBuy) = _state.update { it.copy(buy = change(it.buy)) }

    // ---- Redeeming ----

    fun openRedeem() = _state.update { it.copy(redeem = GiftCardRedeem(open = true)) }

    /** Letters and digits only, upper case, at most 12: a pasted "ABCD-2345-EFGH" loses its dashes. */
    fun onCodeChange(text: String) =
        editRedeem { it.copy(code = text.filter(Char::isLetterOrDigit).take(CODE_LENGTH).uppercase(), error = null) }

    fun closeRedeem() {
        if (!_state.value.redeem.busy) _state.update { it.copy(redeem = GiftCardRedeem()) }
    }

    fun redeem() {
        val r = _state.value.redeem
        if (r.busy || r.added || r.code.length != CODE_LENGTH) return
        editRedeem { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                api.redeemGiftCard(r.code)
                _state.update { it.copy(redeem = it.redeem.copy(busy = false, added = true), redemptions = it.redemptions + 1) }
                load()
            } catch (e: ApiError) {
                editRedeem { it.copy(busy = false, error = e.userMessage()) }
            }
        }
    }

    private fun editRedeem(change: (GiftCardRedeem) -> GiftCardRedeem) = _state.update { it.copy(redeem = change(it.redeem)) }

    companion object {
        const val CODE_LENGTH = 12
        private const val KEY_PENDING = "gift_card_pending" // "<key>#<amount>#<method>"
    }
}
