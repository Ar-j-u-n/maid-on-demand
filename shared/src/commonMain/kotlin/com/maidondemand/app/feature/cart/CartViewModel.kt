package com.maidondemand.app.feature.cart

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maidondemand.app.feature.place.PlacePreference
import com.maidondemand.app.store.Cart
import com.maidondemand.app.store.Storefront
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.checkout.CheckoutEngine
import com.maidondemand.core.checkout.CheckoutFailure
import com.maidondemand.core.checkout.CheckoutSnapshot
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.data.BookingRepository
import com.maidondemand.core.data.ConnectivityMonitor
import com.maidondemand.core.data.RetryPolicy
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.payment.PaymentInstrument
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.CartMode
import com.maidondemand.core.store.CartQuote
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.store.CartSlots
import com.maidondemand.core.store.CouponOffer
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.store.StoreService
import com.maidondemand.core.store.StoreSlot
import com.maidondemand.core.ui.Load
import com.maidondemand.core.util.IdGenerator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** When the visit is: now, or a slot the customer picked (with its day's label, "Tomorrow"). */
data class When(val mode: CartMode = CartMode.INSTANT, val slot: StoreSlot? = null, val dayLabel: String? = null)

data class CartUiState(
    val items: List<CartItem> = emptyList(),
    val address: Address? = null,
    /** The server's bill and words for this cart; null while empty. Kept while a new one loads. */
    val quote: CartQuote? = null,
    val quoting: Boolean = false,
    val quoteError: String? = null,
    val visit: When = When(),
    val tip: Int = 0,
    val slots: Load<CartSlots>? = null,
    val checkout: CheckoutSnapshot,
    val promo: PromoChoice = PromoChoice(),
    /** Coupons the customer can pick from, loaded when they open the list. */
    val offers: Load<List<CouponOffer>>? = null,
) {
    val isEmpty: Boolean get() = items.isEmpty()

    /** Weekly visits need a set time: Instant can't repeat. */
    val needsTimeToRepeat: Boolean get() = promo.repeat > 1 && visit.mode == CartMode.INSTANT

    /** The cart can be paid for: priced, nothing wrong with it, an address saved, not already paying. */
    val canPay: Boolean
        get() = items.isNotEmpty() && quote != null && quote.problem == null && !quoting &&
            address?.id?.isNotBlank() == true && checkout.canPay && !needsTimeToRepeat &&
            (visit.mode == CartMode.INSTANT || visit.slot != null)
}

/**
 * What the customer asked for on top of the tasks: a coupon to try, their Pass, how many weekly visits, and a
 * professional to ask first ([preferredMaidId], from "Book them again"; the bill says whether they're free).
 */
data class PromoChoice(
    val coupon: String? = null,
    val usePass: Boolean = false,
    val repeat: Int = 1,
    val preferredMaidId: String? = null,
)

/**
 * The cart, shared by Home, every service page and the cart page. The server prices it as it changes, lists
 * the times someone can come, picks the professional and takes the booking; payment then goes through the
 * same safe steps as any booking ([CheckoutEngine]).
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class CartViewModel(
    private val cart: Cart,
    private val storefront: Storefront,
    private val store: StoreApi,
    private val place: PlacePreference,
    private val bookings: BookingRepository,
    private val ids: IdGenerator,
    private val connectivity: ConnectivityMonitor,
    private val retry: RetryPolicy = RetryPolicy(),
) : ViewModel() {
    private val visit = MutableStateFlow(When())
    private val tip = MutableStateFlow(0)
    private val quote = MutableStateFlow<CartQuote?>(null)
    private val quoting = MutableStateFlow(false)
    private val quoteError = MutableStateFlow<String?>(null)
    private val slots = MutableStateFlow<Load<CartSlots>?>(null)
    private val promo = MutableStateFlow(PromoChoice())
    private val offers = MutableStateFlow<Load<List<CouponOffer>>?>(null)
    private val engine = MutableStateFlow(newEngine())

    private val checkout = engine.flatMapLatest { it.state }
        .stateIn(viewModelScope, SharingStarted.Eagerly, engine.value.snapshot)

    private val pricing = combine(cart.items, place.current, visit, tip, promo) { items, address, w, t, p ->
        Pricing(items, address, w, t, p)
    }

    val state: StateFlow<CartUiState> = combine(
        pricing,
        combine(quote, quoting, quoteError) { q, busy, error -> Triple(q, busy, error) },
        slots,
        checkout,
        offers,
    ) { p, (q, busy, error), s, c, o ->
        CartUiState(p.items, p.address, q.takeIf { p.items.isNotEmpty() }, busy, error, p.visit, p.tip, s, c, p.promo, o)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, CartUiState(checkout = engine.value.snapshot))

    init {
        viewModelScope.launch {
            pricing.distinctUntilChanged().debounce(QUOTE_DELAY_MS).collect { p -> requote(p) }
        }
        // Nobody is free then without a boost any more: price it again, so the bill shows the boost before the
        // customer pays again (which agrees to it).
        viewModelScope.launch {
            checkout.collect { c ->
                if (c.failure == CheckoutFailure.BOOST_NEEDED) {
                    val s = state.value
                    requote(Pricing(s.items, s.address, s.visit, s.tip, s.promo))
                }
            }
        }
    }

    // ---- What's in it ----

    fun minutes(serviceId: String): Int? = state.value.items.firstOrNull { it.serviceId == serviceId }?.minutes

    fun add(service: StoreService, minutes: Int = service.defaultMinutes) = change { cart.put(service, minutes) }

    fun longer(service: StoreService) = change { cart.longer(service) }

    fun shorter(service: StoreService) = change { cart.shorter(service) }

    fun canLengthen(service: StoreService) = cart.canLengthen(service)

    fun remove(serviceId: String) = change { cart.remove(serviceId) }

    /** The cart page's steppers: the server's item, looked up in the catalogue for its lengths. */
    fun longer(serviceId: String) = serviceOf(serviceId)?.let(::longer)

    fun shorter(serviceId: String) = serviceOf(serviceId)?.let(::shorter) ?: change { cart.remove(serviceId) }

    /** Book again: the same tasks, in the cart, replacing what's there. */
    fun replaceWith(items: List<CartItem>) = change { cart.replace(items) }

    private fun serviceOf(id: String) = storefront.service(place.cityId, id)

    // ---- When ----

    fun chooseInstant() = change { visit.value = When(CartMode.INSTANT) }

    fun chooseSlot(slot: StoreSlot, dayLabel: String) = change { visit.value = When(CartMode.SCHEDULED, slot, dayLabel) }

    /** The times someone who can do everything in the cart is free. */
    fun loadSlots() {
        val items = cart.items.value
        if (items.isEmpty()) return
        slots.value = Load.Loading
        viewModelScope.launch {
            slots.value = try {
                Load.Ready(store.slots(request(items, place.current.value, When(), 0)))
            } catch (e: ApiError) {
                Load.Failed(e)
            }
        }
    }

    // ---- Coupons, the Pass, weekly ----

    /** The coupons on offer, for the coupon sheet. */
    fun loadOffers() {
        offers.value = Load.Loading
        viewModelScope.launch {
            offers.value = try {
                Load.Ready(store.coupons())
            } catch (e: ApiError) {
                Load.Failed(e)
            }
        }
    }

    /** Tries [code]: the bill then says what it took off, or why it can't be used. A coupon replaces the Pass. */
    fun applyCoupon(code: String) {
        val clean = code.filter(Char::isLetterOrDigit).uppercase().take(MAX_CODE)
        if (clean.isEmpty()) return
        change { promo.value = promo.value.copy(coupon = clean, usePass = false) }
    }

    fun removeCoupon() = change { promo.value = promo.value.copy(coupon = null) }

    /** Takes the services off the customer's Pass; it replaces a coupon. */
    fun usePass(use: Boolean) = change { promo.value = promo.value.copy(usePass = use, coupon = if (use) null else promo.value.coupon) }

    fun chooseRepeat(visits: Int) = change { promo.value = promo.value.copy(repeat = visits) }

    /** Ask this professional first (null: whoever is best, as usual). */
    fun preferProfessional(maidId: String?) = change { promo.value = promo.value.copy(preferredMaidId = maidId) }

    // ---- Paying ----

    fun selectTip(amount: Int) = change { tip.value = if (tip.value == amount) 0 else amount }

    fun selectMethod(method: PaymentMethod) = engine.value.selectMethod(method)

    /** Pays with the chosen method's default (the balance, or on the server's behalf in tests). */
    fun pay() {
        begin(null)
    }

    /**
     * Pays with the demo card or UPI id from the payment page. False when the cart can't be paid for now (nothing
     * is sent then).
     */
    fun payWith(instrument: PaymentInstrument): Boolean = begin(instrument)

    /** The payment page opens only when Pay would work: priced, an address, a time, nothing in doubt. */
    fun readyToPay(): Boolean = state.value.canPay

    private fun begin(instrument: PaymentInstrument?): Boolean {
        val s = state.value
        val address = s.address ?: return false
        if (!s.canPay) return false
        if (instrument != null && !engine.value.use(instrument)) return false
        val body = CartBookingRequest(
            addressId = address.id,
            city = address.cityId,
            items = s.items,
            mode = s.visit.mode,
            start = s.visit.slot?.start,
            tip = s.tip,
            boost = s.quote?.boostPaise != null,
            // Only what the bill took: a coupon it refused, or a Pass it couldn't use, isn't sent.
            coupon = s.quote?.promo?.coupon,
            usePass = s.quote?.promo?.pass?.applied == true,
            repeat = s.quote?.repeat?.visits ?: 1,
            preferredMaidId = s.promo.preferredMaidId,
        )
        return engine.value.payWith { key, onRetry ->
            retry.run(onRetry) { store.book(body, key) }.also(bookings::remember)
        }
    }

    fun checkStatus() = engine.value.checkStatus()

    /** After the confirmation page has opened: empty the cart and start fresh. */
    fun finished() {
        if (engine.value.snapshot.step != CheckoutStep.CONFIRMED) return
        cart.clear()
        visit.value = When()
        tip.value = 0
        promo.value = PromoChoice()
        slots.value = null
        engine.value = newEngine()
    }

    /** Any change to what's being bought is a new booking, unless a payment is under way. */
    private fun change(edit: () -> Unit) {
        val now = engine.value.snapshot
        if (now.isBusy) return
        edit()
        if (now.holdRequested && now.step != CheckoutStep.CONFIRMED) engine.value = newEngine(now.method)
    }

    private fun newEngine(method: PaymentMethod? = null) = CheckoutEngine(bookings, ids, connectivity, viewModelScope).also { e ->
        method?.let(e::selectMethod)
    }

    private suspend fun requote(p: Pricing) {
        if (p.items.isEmpty()) {
            quote.value = null
            quoteError.value = null
            return
        }
        quoting.value = true
        try {
            quote.value = store.quote(request(p.items, p.address, p.visit, p.tip, p.promo))
            quoteError.value = null
        } catch (e: ApiError) {
            quoteError.value = e.message
        } finally {
            quoting.value = false
        }
    }

    private fun request(items: List<CartItem>, address: Address?, w: When, tip: Int, p: PromoChoice = PromoChoice()) =
        CartRequest(
            city = address?.cityId ?: place.cityId,
            items = items,
            mode = w.mode,
            start = w.slot?.start,
            tip = tip,
            area = address?.area,
            addressId = address?.id?.takeIf { it.isNotBlank() },
            coupon = p.coupon,
            usePass = p.usePass,
            repeat = p.repeat,
            preferredMaidId = p.preferredMaidId,
        )

    private data class Pricing(val items: List<CartItem>, val address: Address?, val visit: When, val tip: Int, val promo: PromoChoice)

    private companion object {
        const val QUOTE_DELAY_MS = 200L
        const val MAX_CODE = 20
    }
}
