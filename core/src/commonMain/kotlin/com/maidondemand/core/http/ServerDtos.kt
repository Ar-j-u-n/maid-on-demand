package com.maidondemand.core.http

import com.maidondemand.core.model.Address
import com.maidondemand.core.store.BookedTask
import com.maidondemand.core.store.BookingDisplay
import kotlinx.serialization.Serializable

/*
 * The maid-booking server's JSON, as far as the app reads it. Unknown fields are ignored, so the server
 * can grow without breaking the app. Times are ISO-8601 instants ("2027-01-05T01:30:00Z") and money is a
 * JSON number in rupees; both are converted in ServerMapping.kt.
 */

@Serializable
internal data class WeeklyWindowDto(
    val type: String,
    val days: List<String> = emptyList(),
    val from: String? = null,
    val to: String? = null,
)

@Serializable
internal data class MaidDto(
    val id: String,
    val name: String,
    val locality: String,
    /** City id (docs/PAN_INDIA.md); absent from older servers. */
    val city: String? = null,
    val cityName: String? = null,
    val skills: List<String> = emptyList(),
    val serviceRates: Map<String, Double> = emptyMap(),
    val rating: Double,
    val reviewCount: Int = 0,
    val experienceYears: Int = 0,
    val languages: List<String> = emptyList(),
    val bio: String = "",
    val availability: List<WeeklyWindowDto> = emptyList(),
    val mobile: String? = null,
    val gender: String? = null,
    /** Sent to the professional themselves and to admins only. */
    val openToBoosts: Boolean? = null,
)

@Serializable
internal data class SlotDto(val start: String, val end: String, val surcharge: Double = 0.0, val surchargeLabel: String? = null)

@Serializable
internal data class DaySearchResultDto(val maid: MaidDto, val price: Double, val earliestSlot: SlotDto, val matchingSlots: Int)

@Serializable
internal data class DaySlotsDto(val maid: MaidDto, val service: String, val date: String, val price: Double, val slots: List<SlotDto>)

@Serializable
internal data class CustomerDto(val name: String, val mobile: String, val address: String)

@Serializable
internal data class CreateBookingDto(
    val maidId: String,
    val customerId: String,
    val type: String,
    val service: String,
    val start: String,
    val end: String,
    val customer: CustomerDto,
    val tip: Int = 0,
)

@Serializable
internal data class OccurrenceDto(
    val id: String,
    val start: String,
    val end: String,
    val price: Double,
    val status: String,
    val visitStatus: String? = null,
    val startedAt: String? = null,
    val completedAt: String? = null,
    val surcharge: Double = 0.0,
    val tip: Double = 0.0,
    val boost: Double = 0.0,
    /** What a coupon or the Pass already took off [price], and what it was. */
    val discount: Double? = null,
    val discountLabel: String? = null,
    /** The visit's before and after photos; null from a server without them. */
    val photos: VisitPhotosDto? = null,
)

@Serializable
internal data class PhotoStampDto(
    val takenAt: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracyMeters: Double? = null,
    val mocked: Boolean = false,
    val distanceMeters: Int? = null,
    val far: Boolean = false,
    val device: String = "",
)

@Serializable
internal data class VisitPhotoDto(
    val id: String,
    val kind: String,
    val url: String,
    val takenAt: String,
    val width: Int = 0,
    val height: Int = 0,
    /** Admins only. */
    val stamp: PhotoStampDto? = null,
)

@Serializable
internal data class VisitPhotosDto(
    val before: List<VisitPhotoDto> = emptyList(),
    val after: List<VisitPhotoDto> = emptyList(),
    val minBefore: Int = 0,
    val minAfter: Int = 0,
    val maxPerKind: Int = 4,
)

@Serializable
internal data class PaymentDto(
    val id: String,
    val method: String,
    val amount: Double,
    val status: String,
    val failureReason: String? = null,
    val createdAt: String,
    /** ORIGINAL or BALANCE, once refunded. */
    val refundedTo: String? = null,
)

@Serializable
internal data class BookingDto(
    val id: String,
    val maidId: String,
    val maidName: String? = null,
    val locality: String? = null,
    val city: String? = null,
    val customerId: String,
    val service: String,
    val status: String,
    val createdAt: String,
    val holdExpiresAt: String? = null,
    val customer: CustomerDto? = null,
    val occurrences: List<OccurrenceDto>,
    val latestPayment: PaymentDto? = null,
    val totalRefunded: Double = 0.0,
    val partnerDecision: String? = null,
    val startCode: String? = null,
    val ruleVersion: Int = 0,
    val tasks: List<BookedTask> = emptyList(),
    val display: BookingDisplay? = null,
    val cancel: CancelStateDto? = null,
)

@Serializable
internal data class PayDto(val method: String, val details: Map<String, String>)

@Serializable
/** No scope: the server cancels the booking's one visit, or what's left of a weekly booking. */
internal data class CancelDto(val scope: String? = null, val refundTo: String = "ORIGINAL")

@Serializable
internal data class CancellationDto(val booking: BookingDto, val totalRefunded: Double)

/** RFC 7807 problem body. [code] is the server's machine-readable reason (409, 401, 403). */
@Serializable
internal data class ProblemDto(
    val title: String? = null,
    val detail: String? = null,
    val code: String? = null,
    /** Set on 429s. */
    val retryAfterSeconds: Long? = null,
    /** Set on 400s about a form: field name to the sentence to show under it. */
    val errors: Map<String, String>? = null,
)

// ---------- Sign-in (/api/v1/auth) ----------

@Serializable
internal data class CodeRequestDto(val role: String, val mobile: String)

@Serializable
internal data class CodeResponseDto(val challengeId: String, val expiresAt: String, val resendAt: String)

@Serializable
internal data class VerifyDto(val challengeId: String, val code: String)

@Serializable
internal data class AccountDto(
    val id: String,
    val role: String,
    val mobile: String? = null,
    val name: String? = null,
    val professional: MaidDto? = null,
)

@Serializable
internal data class SignedInDto(val token: String, val expiresAt: String, val newAccount: Boolean = false, val account: AccountDto)

// ---------- Prices (/api/v1/quotes) ----------

@Serializable
internal data class QuoteRequestDto(val maidId: String, val service: String, val start: String, val tip: Int)

@Serializable
internal data class QuoteLineDto(val kind: String, val label: String, val amount: Double)

@Serializable
internal data class RefundStepDto(val until: String, val percent: Int, val refund: Double)

@Serializable
internal data class QuoteResponseDto(
    val ruleVersion: Int,
    val arriveBy: String,
    val lines: List<QuoteLineDto>,
    val total: Double,
    val gstPercent: Int,
    val gstIncluded: Double,
    val refunds: List<RefundStepDto> = emptyList(),
    val cancellationPolicy: String = "",
    val tipOptions: List<Int> = emptyList(),
)

// ---------- Money (the server's wallet) ----------

@Serializable
internal data class WalletDto(
    val accountId: String,
    val total: Double,
    val cash: Double,
    val bonus: Double,
    val expired: Double = 0.0,
    val nextExpiry: ExpiryDto? = null,
    val entries: List<WalletEntryDto> = emptyList(),
    val rules: WalletRulesDto? = null,
)

@Serializable
internal data class ExpiryDto(val amount: Double, val at: String)

@Serializable
internal data class WalletEntryDto(
    val id: String,
    val bucket: String,
    val type: String,
    val amount: Double,
    val note: String? = null,
    val createdAt: String,
    val expiresAt: String? = null,
)

@Serializable
internal data class WalletRulesDto(
    val topUpOptions: List<Int>,
    val minTopUp: Int,
    val maxTopUp: Int,
    val topUpBonusPercent: Int,
    val bonusMinTopUp: Int,
    val bonusExpiryDays: Int,
    val bonusMaxSharePercent: Int,
    val referrerReward: Int,
    val refereeReward: Int,
)

@Serializable
internal data class TopUpDto(val amount: Int, val method: String, val details: Map<String, String>)

@Serializable
internal data class ReferralDto(
    val code: String? = null,
    val unlocked: Boolean,
    val referrerReward: Int,
    val refereeReward: Int,
    val friendsJoined: Int = 0,
    val friendsRewarded: Int = 0,
    val earned: Double = 0.0,
    val joinedWith: String? = null,
    val canUseCode: Boolean,
)

@Serializable
internal data class ReferralCodeDto(val code: String)

// ---------- Account deletion (/api/v1/me/deletion, admin deletion checks) ----------

@Serializable
internal data class BlockerDto(val code: String, val message: String, val count: Long = 0)

@Serializable
internal data class DeletionDto(
    val allowed: Boolean,
    val blockers: List<BlockerDto> = emptyList(),
    val removed: List<String> = emptyList(),
    val kept: List<String> = emptyList(),
)

internal fun DeletionDto.toCheck() = com.maidondemand.core.model.DeletionCheck(allowed, blockers.map { it.message }, removed, kept)

@Serializable
internal data class CityStatusDto(
    val id: String,
    val name: String = "",
    val state: String = "",
    val served: Boolean = false,
    val professionals: Int = 0,
)

@Serializable
internal data class AddressDto(
    val id: String? = null,
    val label: String = "HOME",
    val house: String,
    val street: String = "",
    val area: String,
    val landmark: String = "",
    val city: String,
    val pincode: String,
    val lat: Double? = null,
    val lng: Double? = null,
    val title: String? = null,
    val subtitle: String? = null,
) {
    companion object {
        fun of(a: Address) = AddressDto(
            id = a.id.ifBlank { null }, label = a.label.name, house = a.house.trim(), street = a.street.trim(),
            area = a.area.trim(), landmark = a.landmark.trim(), city = a.cityId, pincode = a.pincode.trim(), lat = a.lat, lng = a.lng,
        )
    }
}

@Serializable
internal data class WaitlistDto(val city: String?, val pincode: String, val mobile: String?)

@Serializable
internal data class CancelStateDto(val allowed: Boolean = false, val reason: String? = null)

@Serializable
internal data class ConfirmDto(val confirm: String)

@Serializable
internal data class GiftCardBuyDto(val amount: Int, val method: String, val details: Map<String, String>)

@Serializable
internal data class RateVisitDto(val stars: Int, val tags: List<String>, val comment: String)
