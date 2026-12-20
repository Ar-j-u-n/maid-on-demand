package com.maidondemand.core.admin

import com.maidondemand.core.http.parseInstant
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/** PERCENT of the services' price, or a FLAT amount in rupees. */
enum class CouponKind { PERCENT, FLAT }

/**
 * A coupon as the portal shows and edits it. Amounts are whole rupees (or a percent). [conditions] is the server's
 * one line, as customers read it; [used] how many visits have it now (held unpaid or paid).
 */
data class AdminCoupon(
    val code: String,
    val title: String,
    val description: String = "",
    val kind: CouponKind = CouponKind.PERCENT,
    val amount: Int = 0,
    val maxDiscount: Int? = null,
    val minOrder: Int = 0,
    val validFrom: Instant? = null,
    val validUntil: Instant? = null,
    val firstBookingOnly: Boolean = false,
    val perCustomer: Int = 1,
    val active: Boolean = true,
    val conditions: String = "",
    val used: Long = 0,
)

/* On the wire (/api/v1/admin/coupons). */

@Serializable
internal data class CouponViewDto(val coupon: CouponDto, val conditions: String? = null, val used: Long = 0)

@Serializable
internal data class CouponDto(
    val code: String,
    val title: String,
    val description: String? = null,
    val kind: String,
    val amount: Int,
    val maxDiscount: Int? = null,
    val minOrder: Int = 0,
    val validFrom: String? = null,
    val validUntil: String? = null,
    val firstBookingOnly: Boolean = false,
    val perCustomer: Int = 1,
    val active: Boolean = true,
)

@Serializable
internal data class CouponRequestDto(
    val title: String,
    val description: String,
    val kind: String,
    val amount: Int,
    val maxDiscount: Int?,
    val minOrder: Int,
    val validFrom: String?,
    val validUntil: String?,
    val firstBookingOnly: Boolean,
    val perCustomer: Int,
    val active: Boolean,
)

internal fun CouponViewDto.toCoupon(): AdminCoupon? {
    val kind = CouponKind.entries.firstOrNull { it.name == coupon.kind } ?: return null
    return AdminCoupon(
        code = coupon.code,
        title = coupon.title,
        description = coupon.description.orEmpty(),
        kind = kind,
        amount = coupon.amount,
        maxDiscount = coupon.maxDiscount,
        minOrder = coupon.minOrder,
        validFrom = coupon.validFrom?.let(::parseInstant),
        validUntil = coupon.validUntil?.let(::parseInstant),
        firstBookingOnly = coupon.firstBookingOnly,
        perCustomer = coupon.perCustomer,
        active = coupon.active,
        conditions = conditions.orEmpty(),
        used = used,
    )
}

internal fun AdminCoupon.toRequest() = CouponRequestDto(
    title = title.trim(),
    description = description.trim(),
    kind = kind.name,
    amount = amount,
    maxDiscount = maxDiscount.takeIf { kind == CouponKind.PERCENT },
    minOrder = minOrder,
    validFrom = validFrom?.toString(),
    validUntil = validUntil?.toString(),
    firstBookingOnly = firstBookingOnly,
    perCustomer = perCustomer,
    active = active,
)
