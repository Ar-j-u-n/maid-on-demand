package com.maidondemand.app.feature.pros

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.app.feature.place.PlacePreference
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.RefundStep
import com.maidondemand.core.api.ProfessionalDetail
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.checkout.CheckoutEngine
import com.maidondemand.core.checkout.CheckoutSnapshot
import com.maidondemand.core.data.BookingRepository
import com.maidondemand.core.data.CatalogRepository
import com.maidondemand.core.data.ConnectivityMonitor
import com.maidondemand.core.data.SessionRepository
import com.maidondemand.core.input.Validation
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.ui.Load
import com.maidondemand.core.util.IdGenerator
import kotlin.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json

/** Who the professional meets, and where. Checked on Pay; the server checks again. */
data class ContactForm(val name: String = "", val mobile: String = "", val address: String = "") {
    val nameInvalid: Boolean get() = Validation.nameError(name) != null
    val mobileInvalid: Boolean get() = Validation.normalizeMobile(mobile) == null
    val addressInvalid: Boolean get() = Validation.addressError(address) != null
    val isValid: Boolean get() = !nameInvalid && !mobileInvalid && !addressInvalid
}

data class ReviewPayUiState(
    val service: ServiceType,
    val start: Instant,
    /** The professional and the price of one visit. */
    val detail: Load<ProfessionalDetail>,
    /** The server's bill for the visit with the chosen tip; kept while a new one loads. */
    val quote: Load<PriceQuote>,
    val tip: Int,
    /** A new bill is on its way (the tip changed): paying waits for it, so the total shown is the one charged. */
    val quoting: Boolean,
    val contact: ContactForm,
    /** Show what's wrong with the contact details: after the first Pay. */
    val showErrors: Boolean,
    val checkout: CheckoutSnapshot,
) {
    /** Once the slot is being held, the details and tip are part of that hold and can't change. */
    val locked: Boolean get() = checkout.holdRequested

    val canPay: Boolean get() = detail is Load.Ready && quote is Load.Ready && !quoting && checkout.canPay
}

/**
 * Review and pay, step 4 of choosing a professional: one 60-minute visit by [professionalId] at [start]. Holds the
 * slot, then pays, through [CheckoutEngine] (one booking key for the whole checkout, a new payment key only after a
 * definite decline, an unknown outcome checked rather than paid again). The checkout, the details and the tip are
 * kept across process death; a checkout that was paying resumes by checking, never by paying.
 */
class ReviewPayViewModel(
    private val professionalId: String,
    private val service: ServiceType,
    private val start: Instant,
    private val catalog: CatalogRepository,
    private val bookings: BookingRepository,
    session: SessionRepository,
    place: PlacePreference,
    ids: IdGenerator,
    connectivity: ConnectivityMonitor,
    private val clock: AppClock,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val json = Json { ignoreUnknownKeys = true }
    private val engine = CheckoutEngine(
        bookings, ids, connectivity, viewModelScope,
        restored = saved.get<String>(KEY_CHECKOUT)?.let { runCatching { json.decodeFromString(CheckoutSnapshot.serializer(), it) }.getOrNull() },
    )

    private val detail = MutableStateFlow<Load<ProfessionalDetail>>(Load.Loading)
    private val quote = MutableStateFlow<Load<PriceQuote>>(Load.Loading)
    private val tip = MutableStateFlow(saved[KEY_TIP] ?: 0)
    private val quoting = MutableStateFlow(false)
    private val contact = MutableStateFlow(
        ContactForm(
            name = saved[KEY_NAME] ?: "",
            mobile = saved[KEY_MOBILE] ?: session.session.value?.mobile.orEmpty(),
            address = saved[KEY_ADDRESS] ?: place.current.value?.line().orEmpty(),
        ),
    )
    private val showErrors = MutableStateFlow(saved[KEY_SHOW_ERRORS] ?: false)
    private var quoteJob: Job? = null
    private var quotesAsked = 0

    val state: StateFlow<ReviewPayUiState> = combine(
        combine(detail, quote, tip, quoting) { d, q, t, busy -> Pricing(d, q, t, busy) },
        contact,
        showErrors,
        engine.state,
    ) { p, c, e, checkout ->
        ReviewPayUiState(service, start, p.detail, p.quote, p.tip, p.quoting, c, e, checkout)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ReviewPayUiState(service, start, Load.Loading, Load.Loading, tip.value, false, contact.value, showErrors.value, engine.snapshot),
    )

    init {
        viewModelScope.launch { engine.state.collect { saved[KEY_CHECKOUT] = json.encodeToString(CheckoutSnapshot.serializer(), it) } }
        load()
        if (contact.value.name.isBlank()) rememberName()
    }

    /** The professional and the bill, again (after a failure). */
    fun load() {
        viewModelScope.launch {
            if (detail.value !is Load.Ready) detail.value = Load.Loading
            detail.value = try {
                Load.Ready(catalog.professional(professionalId, service, start.toLocalDateTime(clock.zone).date))
            } catch (e: ApiError) {
                if (detail.value is Load.Ready) detail.value else Load.Failed(e)
            }
        }
        requote()
    }

    fun setName(name: String) = editContact { it.copy(name = name.take(MAX_NAME)) }
    fun setMobile(mobile: String) = editContact { it.copy(mobile = mobile.take(MAX_MOBILE)) }
    fun setAddress(address: String) = editContact { it.copy(address = address.take(MAX_ADDRESS)) }

    /** Tapping the chosen tip again takes it off. */
    fun selectTip(amount: Int) {
        if (engine.snapshot.holdRequested) return
        tip.value = if (tip.value == amount) 0 else amount
        saved[KEY_TIP] = tip.value
        requote()
    }

    fun selectMethod(method: PaymentMethod) = engine.selectMethod(method)

    /**
     * Whether the card or UPI page may open: the bill is in, nothing is running, and the details are good. Details to
     * fix are shown instead.
     */
    fun readyToPay(): Boolean {
        // From the sources, not [state]: a tap must see the latest typing and tip, not the last frame's.
        if (detail.value !is Load.Ready || quote.value !is Load.Ready || quoting.value || !engine.canPay) return false
        if (!contact.value.isValid) {
            showErrors.value = true
            saved[KEY_SHOW_ERRORS] = true
            return false
        }
        return true
    }

    /** Holds the slot and pays with the method's default demo instrument. Ignored as [readyToPay] says. */
    fun pay(): Boolean = begin(null)

    /** Holds the slot and pays with the card or UPI id chosen on the payment page. */
    fun payWith(instrument: PaymentInstrument): Boolean = begin(instrument)

    private fun begin(instrument: PaymentInstrument?): Boolean {
        if (!readyToPay()) return false
        val c = contact.value
        if (instrument != null && !engine.use(instrument)) return false
        val details = CustomerDetails(
            name = c.name.trim(),
            mobile = Validation.normalizeMobile(c.mobile) ?: return false,
            address = c.address.trim(),
        )
        val chosenTip = tip.value
        return engine.pay { customerId -> CreateBookingRequest(customerId, professionalId, service, start, details, chosenTip) }
    }

    /** "Check payment status" after the bank didn't answer in time. */
    fun checkStatus() = engine.checkStatus()

    private fun editContact(change: (ContactForm) -> ContactForm) {
        if (engine.snapshot.holdRequested) return
        val next = change(contact.value)
        contact.value = next
        saved[KEY_NAME] = next.name
        saved[KEY_MOBILE] = next.mobile
        saved[KEY_ADDRESS] = next.address
    }

    private fun requote() {
        quoteJob?.cancel()
        val asked = ++quotesAsked
        quoting.value = true
        quoteJob = viewModelScope.launch {
            if (quote.value !is Load.Ready) quote.value = Load.Loading
            try {
                quote.value = Load.Ready(catalog.quote(QuoteRequest(professionalId, service, start, tip.value)))
            } catch (e: ApiError) {
                quote.value = Load.Failed(e)
            } finally {
                // Only the latest bill decides: a cancelled one leaves "quoting" to the one that replaced it.
                if (asked == quotesAsked) quoting.value = false
            }
        }
    }

    /** The name from the customer's latest booking, if they haven't typed one. Nothing is lost if this fails. */
    private fun rememberName() {
        viewModelScope.launch {
            val latest = try {
                bookings.bookings().filter { it.customer.name.isNotBlank() }.maxByOrNull { it.createdAt }
            } catch (_: ApiError) {
                null
            }
            val name = latest?.customer?.name ?: return@launch
            if (contact.value.name.isBlank()) setName(name)
        }
    }

    private data class Pricing(val detail: Load<ProfessionalDetail>, val quote: Load<PriceQuote>, val tip: Int, val quoting: Boolean)

    private companion object {
        const val MAX_NAME = 60
        const val MAX_MOBILE = 16
        const val MAX_ADDRESS = 300
        const val KEY_CHECKOUT = "pay.checkout"
        const val KEY_TIP = "pay.tip"
        const val KEY_NAME = "pay.name"
        const val KEY_MOBILE = "pay.mobile"
        const val KEY_ADDRESS = "pay.address"
        const val KEY_SHOW_ERRORS = "pay.showErrors"
    }
}

/** The refund steps still ahead at [now]: a deadline already passed (a visit booked for later today) isn't offered. */
internal fun refundsAhead(quote: PriceQuote, now: Instant): List<RefundStep> = quote.refunds.filter { it.until > now }
