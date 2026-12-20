package com.maidondemand.core.admin

import com.maidondemand.core.http.VisitPhotosDto
import com.maidondemand.core.http.paise
import com.maidondemand.core.http.toPhotos
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.VisitPhotos
import com.maidondemand.core.support.CaseDto
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.SupportCase
import com.maidondemand.core.support.toCase
import kotlinx.serialization.Serializable

/**
 * A customer's report as the support team sees it, with what they need to decide: what was paid for the visit and
 * can still be refunded (0 once refunded), the visit's full value (a repeat visit) and what is left of the booking's
 * damage cover. Amounts in paise.
 */
data class AdminSupportCase(
    val case: SupportCase,
    val customerName: String?,
    val customerMobile: String?,
    val professionalName: String?,
    val paidPaise: Long,
    val refundablePaise: Long,
    val visitValuePaise: Long,
    val damageLeftPaise: Long,
    /** The visit's before and after photos, with what the server stamped on each: what was there, how it was left. */
    val photos: VisitPhotos = VisitPhotos.NONE,
)

/**
 * How the support team settles a report. [amountRupees] null: a full refund, or the claim within the cover; a repeat
 * visit is always the visit's value. [refundTo] for a REFUND (null: where the customer asked). [note] is shown to the
 * customer; required to turn a report down.
 */
data class SupportDecision(
    val outcome: CaseOutcome,
    val amountRupees: Int? = null,
    val refundTo: RefundTo? = null,
    val note: String = "",
)

/* On the wire (/api/v1/admin/support). */

@Serializable
internal data class AdminCaseDto(
    val report: CaseDto,
    val customerName: String? = null,
    val customerMobile: String? = null,
    val professionalName: String? = null,
    val paid: Double = 0.0,
    val refundable: Double = 0.0,
    val visitValue: Double = 0.0,
    val damageLeft: Double = 0.0,
    val photos: VisitPhotosDto? = null,
)

@Serializable
internal data class DecisionDto(val outcome: String, val amount: Int? = null, val refundTo: String? = null, val note: String? = null)

/** The admin's view of a report; [resolve] makes photo links full addresses. */
internal fun AdminCaseDto.toAdminCase(resolve: (String) -> String = { it }): AdminSupportCase? = AdminSupportCase(
    case = report.toCase() ?: return null,
    customerName = customerName,
    customerMobile = customerMobile,
    professionalName = professionalName,
    paidPaise = paise(paid),
    refundablePaise = paise(refundable),
    visitValuePaise = paise(visitValue),
    damageLeftPaise = paise(damageLeft),
    photos = photos?.toPhotos()?.resolved(resolve) ?: VisitPhotos.NONE,
)

internal fun SupportDecision.toDto() = DecisionDto(outcome.name, amountRupees, refundTo?.name, note.trim().ifEmpty { null })
