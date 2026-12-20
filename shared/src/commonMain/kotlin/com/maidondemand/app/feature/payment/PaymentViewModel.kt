package com.maidondemand.app.feature.payment

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.CardCheck
import com.maidondemand.core.payment.CardField
import com.maidondemand.core.payment.CardForm
import com.maidondemand.core.payment.CardProblem
import com.maidondemand.core.payment.DemoPayments
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.payment.TestCard
import com.maidondemand.core.payment.UpiCheck
import com.maidondemand.core.payment.UpiProblem
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.today
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The card page: the form as typed (digits only), what's wrong with it after Pay, and the simulated scan. */
data class CardPageState(
    val form: CardForm = CardForm(),
    val problems: Set<CardProblem> = emptySet(),
    /** A real-looking card was typed and refused: it has been cleared, and the page says why. */
    val refusedRealCard: Boolean = false,
    val scanning: Boolean = false,
    /** Set when a scan has filled the form, so the scan sheet can close; cleared when it has. */
    val scanned: Boolean = false,
) {
    fun problem(field: CardField): CardProblem? = problems.firstOrNull { it.field == field }
}

enum class UpiStage {
    /** Pick a UPI app or type a UPI id. */
    CHOOSE,

    /** The request is "in the UPI app": the countdown runs until it's approved, which the demo does by itself. */
    WAITING,

    /** Approved: the booking is being paid for. */
    APPROVED,
}

data class UpiPageState(
    val id: String = "",
    val problem: UpiProblem? = null,
    val stage: UpiStage = UpiStage.CHOOSE,
    /** Seconds left before the request would expire, while [stage] is WAITING. */
    val secondsLeft: Int = 0,
    val windowSeconds: Int = 0,
    /** The last request ran out before it was approved. */
    val expired: Boolean = false,
) {
    val fraction: Float get() = if (windowSeconds == 0) 0f else secondsLeft.toFloat() / windowSeconds
}

/**
 * The simulated card and UPI pages ([method] says which). Nothing typed here is saved: there is no
 * SavedStateHandle, a card number that isn't a test card is cleared the moment it's refused, and the security code
 * is cleared once used. Only a [PaymentInstrument] (a demo token) ever leaves, through [pay], which hands it to the
 * page that opened this one (the cart, or review and pay) to pay with through its checkout. [pay] returns false when
 * that checkout can't take a payment now.
 *
 * UPI: the request "goes to the UPI app" and the page waits, showing the request's time left ([requestWindow]); the
 * demo approves it after [approveAfter]. Nothing is held or charged until then, so cancelling is always free. There is
 * never a UPI PIN here: that is only ever typed in the UPI app.
 */
class PaymentViewModel(
    val method: PaymentMethod,
    private val clock: AppClock,
    private val pay: (PaymentInstrument) -> Boolean,
    private val approveAfter: Duration = 6.seconds,
    private val requestWindow: Duration = 5.minutes,
    private val scanTime: Duration = 2200.milliseconds,
) : ViewModel() {
    private val _card = MutableStateFlow(CardPageState())
    val card: StateFlow<CardPageState> = _card.asStateFlow()

    private val _upi = MutableStateFlow(UpiPageState())
    val upi: StateFlow<UpiPageState> = _upi.asStateFlow()

    private var scanJob: Job? = null
    private var waitJob: Job? = null

    // ---- Card ----

    fun setNumber(input: String) = editCard(CardField.NUMBER) {
        it.copy(number = DemoPayments.digits(input, DemoPayments.CARD_DIGITS))
    }

    fun setExpiry(input: String) = editCard(CardField.EXPIRY) {
        it.copy(expiry = DemoPayments.digits(input, DemoPayments.EXPIRY_DIGITS))
    }

    fun setCvv(input: String) = editCard(CardField.CVV) {
        it.copy(cvv = DemoPayments.digits(input, DemoPayments.CVV_DIGITS))
    }

    fun setName(input: String) = editCard(CardField.NAME) {
        it.copy(name = input.filter { c -> c.isLetter() || c == ' ' || c == '.' || c == '\'' || c == '-' }.take(DemoPayments.MAX_NAME))
    }

    /** Fills the form with a published test card: its number, an expiry three years ahead, a code, and a name if none. */
    fun useTestCard(card: TestCard) {
        _card.update { s ->
            s.copy(
                form = s.form.copy(
                    number = card.number,
                    expiry = demoExpiry(),
                    cvv = DEMO_CVV,
                    name = s.form.name.ifBlank { DemoPayments.SCANNED_NAME },
                ),
                problems = emptySet(),
                refusedRealCard = false,
            )
        }
    }

    /** "Scan card": no camera; after a moment the drawn demo card's details fill the form. */
    fun startScan() {
        if (_card.value.scanning) return
        _card.update { it.copy(scanning = true, scanned = false) }
        scanJob = viewModelScope.launch {
            delay(scanTime)
            useTestCard(DemoPayments.SCANNED_CARD)
            _card.update { it.copy(scanning = false, scanned = true) }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        _card.update { it.copy(scanning = false, scanned = false) }
    }

    /** The scan sheet has closed after a scan. */
    fun scanShown() = _card.update { it.copy(scanned = false) }

    /**
     * Checks the card and, if it is a test card, pays with its token. A real-looking card is refused and cleared:
     * it is never kept or sent. Returns true when the payment has started.
     */
    fun payByCard(): Boolean {
        val s = _card.value
        return when (val check = DemoPayments.check(s.form, clock.today())) {
            is CardCheck.Accepted -> {
                val started = pay(check.instrument)
                // The code has done its job; a retry types it again, as on any card page.
                if (started) _card.update { it.copy(form = it.form.copy(cvv = ""), problems = emptySet()) }
                started
            }
            is CardCheck.Refused -> {
                val real = CardProblem.NOT_A_TEST_CARD in check.problems
                _card.update {
                    it.copy(
                        form = if (real) it.form.copy(number = "", cvv = "") else it.form,
                        problems = check.problems,
                        refusedRealCard = real,
                    )
                }
                false
            }
        }
    }

    // ---- UPI ----

    fun setUpiId(input: String) = _upi.update {
        it.copy(id = input.filterNot(Char::isWhitespace).take(DemoPayments.MAX_UPI_ID), problem = null)
    }

    fun useDemoUpiId() = setUpiId(HttpMaidApi.DEMO_UPI_ID)

    /** "Pay with a UPI app": the request goes to the phone's UPI app (simulated), then the page waits. */
    fun payWithUpiApp() = startWaiting(DemoPayments.UPI)

    /** "Verify and pay" with the typed UPI id: the demo id only. Returns true when the request has gone. */
    fun payWithUpiId(): Boolean = when (val check = DemoPayments.checkUpiId(_upi.value.id)) {
        is UpiCheck.Accepted -> startWaiting(check.instrument)
        is UpiCheck.Refused -> {
            _upi.update { it.copy(problem = check.problem) }
            false
        }
    }

    /** Stops waiting. Nothing was held or charged: the request is only approved at the end of the wait. */
    fun cancelRequest() {
        waitJob?.cancel()
        _upi.update { it.copy(stage = UpiStage.CHOOSE, secondsLeft = 0) }
    }

    /** After a failed payment (declined, slot gone), the page goes back to choosing. */
    fun paymentEnded() {
        if (_upi.value.stage == UpiStage.APPROVED) _upi.update { it.copy(stage = UpiStage.CHOOSE, secondsLeft = 0) }
    }

    private fun startWaiting(instrument: PaymentInstrument): Boolean {
        if (_upi.value.stage != UpiStage.CHOOSE) return false
        val window = requestWindow.inWholeSeconds.toInt()
        _upi.update { it.copy(stage = UpiStage.WAITING, secondsLeft = window, windowSeconds = window, problem = null, expired = false) }
        waitJob = viewModelScope.launch {
            var waited = Duration.ZERO
            while (true) {
                if (waited >= approveAfter) {
                    _upi.update { it.copy(stage = UpiStage.APPROVED) }
                    if (!pay(instrument)) _upi.update { it.copy(stage = UpiStage.CHOOSE, secondsLeft = 0) }
                    return@launch
                }
                if (waited >= requestWindow) {
                    _upi.update { it.copy(stage = UpiStage.CHOOSE, secondsLeft = 0, expired = true) }
                    return@launch
                }
                val step = minOf(1.seconds, approveAfter - waited, requestWindow - waited)
                delay(step)
                waited += step
                _upi.update { it.copy(secondsLeft = (requestWindow - waited).inWholeSeconds.toInt().coerceAtLeast(0)) }
            }
        }
        return true
    }

    private fun editCard(field: CardField, change: (CardForm) -> CardForm) = _card.update { s ->
        s.copy(
            form = change(s.form),
            problems = s.problems.filterTo(mutableSetOf()) { it.field != field },
            refusedRealCard = s.refusedRealCard && field != CardField.NUMBER,
        )
    }

    /** The expiry a scan or a test card fills in ("MMYY"): December, three years ahead. The scan sheet shows it too. */
    fun demoExpiry(): String = "12" + ((clock.today().year + 3) % 100).toString().padStart(2, '0')

    override fun onCleared() {
        // Not strictly needed (the object goes away), but say it: nothing typed outlives the page.
        _card.value = CardPageState()
        _upi.value = UpiPageState()
    }

    private companion object {
        const val DEMO_CVV = "123"
    }
}
