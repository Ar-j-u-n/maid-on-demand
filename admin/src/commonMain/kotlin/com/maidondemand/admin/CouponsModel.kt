package com.maidondemand.admin

import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminCoupon
import com.maidondemand.core.admin.CouponKind
import com.maidondemand.core.time.AppClock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The coupon sheet: one coupon by [code], or a new one (null). */
data class CouponSheet(val code: String?)

/** The coupons page: lists them with how often they're used; sets one up, changes it or switches it off. */
class CouponsModel(private val api: AdminApi, private val clock: AppClock, scope: CoroutineScope) :
    PageModel<List<AdminCoupon>>(scope) {
    private val _sheet = MutableStateFlow(SheetState<CouponSheet>())
    val sheet: StateFlow<SheetState<CouponSheet>> = _sheet.asStateFlow()
    private val _form = MutableStateFlow(CouponForm())
    val form: StateFlow<CouponForm> = _form.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch(): List<AdminCoupon> = api.coupons()

    fun open(code: String?) {
        val coupons = data.value.valueOrNull ?: return
        _form.value = coupons.firstOrNull { it.code == code }?.let(CouponForm::of) ?: CouponForm()
        _sheet.value = SheetState(CouponSheet(code))
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun edit(change: (CouponForm) -> CouponForm) {
        _form.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun confirm() {
        val kind = _sheet.value.kind ?: return
        val coupons = data.value.valueOrNull ?: return
        val before = coupons.firstOrNull { it.code == kind.code }
        val coupon = try {
            val read = _form.value.read(kind.code, clock.now())
            if (before == null && coupons.any { it.code == read.code }) {
                throw FormProblem("There's already a coupon ${read.code}: change that one instead.")
            }
            if (before != null && read == before.copy(conditions = "", used = 0)) throw FormProblem("Nothing has changed yet.")
            read
        } catch (problem: FormProblem) {
            _sheet.update { it.copy(error = problem.message) }
            return
        }
        scope.submit(_sheet, _notice) {
            val saved = api.saveCoupon(coupon)
            show(api.coupons())
            when {
                before == null -> "${saved.code} is set up. Customers can use it now."
                before.active && !saved.active -> "${saved.code} is switched off. Visits already booked keep their discount."
                else -> "${saved.code} is saved. Visits already booked keep the discount they got."
            }
        }
    }
}

/** When a coupon stops working, as picked in the sheet. */
enum class CouponEnd(val label: String, val days: Int?) {
    Keep("As it is", null),
    Never("No end date", null),
    Week("In a week", 7),
    Month("In a month", 30),
    Quarter("In 3 months", 90),
}

/**
 * A coupon as typed. Amounts are whole rupees. A new coupon's [code] is typed; an existing one's can't change.
 * [validFrom] and the end it had ([keptUntil]) are kept as they are unless another end is picked.
 */
data class CouponForm(
    val code: String = "",
    val title: String = "",
    val description: String = "",
    val kind: CouponKind = CouponKind.PERCENT,
    val amount: String = "",
    val maxDiscount: String = "",
    val minOrder: String = "0",
    val perCustomer: String = "1",
    val firstBookingOnly: Boolean = false,
    val active: Boolean = true,
    val end: CouponEnd = CouponEnd.Never,
    val keptUntil: Instant? = null,
    val validFrom: Instant? = null,
) {
    /** The coupon as typed, under [existing]'s code if changing one. Throws [FormProblem]. */
    fun read(existing: String?, now: Instant): AdminCoupon {
        val code = (existing ?: code.trim().uppercase()).ifEmpty { throw FormProblem("Give the coupon a code customers will type.") }
        if (!CODE.matches(code)) throw FormProblem("Use 3 to 20 letters and digits in the code.")
        val title = title.trim().ifEmpty { throw FormProblem("Say what the offer is, like 50% off your first visit.") }
        return AdminCoupon(
            code = code,
            title = title,
            description = description.trim(),
            kind = kind,
            amount = atLeastOne(amount, if (kind == CouponKind.PERCENT) "the percent off" else "the amount off").also {
                if (kind == CouponKind.PERCENT && it > 100) throw FormProblem("A coupon can take off at most 100%.")
            },
            maxDiscount = if (kind == CouponKind.PERCENT && maxDiscount.isNotBlank()) atLeastOne(maxDiscount, "the most it takes off") else null,
            minOrder = whole(minOrder.ifBlank { "0" }, "the smallest order"),
            validFrom = validFrom,
            validUntil = when (end) {
                CouponEnd.Keep -> keptUntil
                CouponEnd.Never -> null
                else -> now + end.days!!.days
            },
            firstBookingOnly = firstBookingOnly,
            perCustomer = if (firstBookingOnly) 1 else atLeastOne(perCustomer, "how many visits each customer can use it on"),
            active = active,
        )
    }

    companion object {
        private val CODE = Regex("[A-Z0-9]{3,20}")

        fun of(c: AdminCoupon) = CouponForm(
            code = c.code,
            title = c.title,
            description = c.description,
            kind = c.kind,
            amount = c.amount.toString(),
            maxDiscount = c.maxDiscount?.toString().orEmpty(),
            minOrder = c.minOrder.toString(),
            perCustomer = c.perCustomer.toString(),
            firstBookingOnly = c.firstBookingOnly,
            active = c.active,
            end = if (c.validUntil == null) CouponEnd.Never else CouponEnd.Keep,
            keptUntil = c.validUntil,
            validFrom = c.validFrom,
        )
    }
}
