package com.maidondemand.admin

import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminSupportCase
import com.maidondemand.core.admin.SupportDecision
import com.maidondemand.core.format.money
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.SupportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The support page: customers' reports, open ones first, filtered by [status] (null: all); settling one in a sheet
 * with a refund, Money credits, a repeat visit, damage cover, or turning it down with a note for the customer.
 */
class SupportModel(private val api: AdminApi, scope: CoroutineScope, status: CaseStatus? = CaseStatus.OPEN) :
    PageModel<List<AdminSupportCase>>(scope) {
    private val _status = MutableStateFlow(status)
    val status: StateFlow<CaseStatus?> = _status.asStateFlow()
    private val _sheet = MutableStateFlow(SheetState<String>())
    /** The sheet's kind is the id of the report being settled. */
    val sheet: StateFlow<SheetState<String>> = _sheet.asStateFlow()
    private val _form = MutableStateFlow(DecisionForm())
    val form: StateFlow<DecisionForm> = _form.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch(): List<AdminSupportCase> = api.supportCases(_status.value)

    fun setStatus(status: CaseStatus?) {
        _status.value = status
        refresh()
    }

    /** The report [caseId], to read and, while open, to settle. */
    fun open(caseId: String) {
        val c = find(caseId) ?: return
        _form.value = DecisionForm.of(c)
        _sheet.value = SheetState(caseId)
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun edit(change: (DecisionForm) -> DecisionForm) {
        _form.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    fun opened(): AdminSupportCase? = _sheet.value.kind?.let(::find)

    fun confirm() {
        val c = opened() ?: return
        if (c.case.status != CaseStatus.OPEN) return
        val decision = try {
            _form.value.read(c)
        } catch (problem: FormProblem) {
            _sheet.update { it.copy(error = problem.message) }
            return
        }
        scope.submit(_sheet, _notice, onFailure = { refresh() }) {
            val settled = api.decideSupport(c.case.id, decision)
            show(api.supportCases(_status.value))
            "Report from ${settled.customerName ?: Labels.mobile(settled.customerMobile)} settled. " +
                SupportText.result(settled)
        }
    }

    private fun find(caseId: String) = data.value.valueOrNull?.firstOrNull { it.case.id == caseId }
}

/**
 * The decision as typed. [amount] in whole rupees: empty for a full refund, or for the claim within what is left of
 * the cover. [refundTo] null: where the customer asked. [note] is shown to the customer.
 */
data class DecisionForm(
    val outcome: CaseOutcome = CaseOutcome.REFUND,
    val amount: String = "",
    val refundTo: RefundTo? = null,
    val note: String = "",
) {
    /** The decision for [c], or a [FormProblem] saying what to fix. */
    fun read(c: AdminSupportCase): SupportDecision {
        if (outcome !in options(c)) throw FormProblem("That can't settle this report: choose another way.")
        val typed = amount.filter(Char::isDigit)
        val rupees = when (outcome) {
            CaseOutcome.REPEAT_VISIT, CaseOutcome.NONE -> null
            CaseOutcome.CREDITS -> atLeastOne(typed, "the credits")
            CaseOutcome.REFUND -> typed.takeIf { it.isNotEmpty() }?.let { atLeastOne(it, "the refund") }?.also {
                if (it * 100L > c.refundablePaise) throw FormProblem("At most ${money(c.refundablePaise)} can be refunded.")
            }
            CaseOutcome.DAMAGE_COVER -> typed.takeIf { it.isNotEmpty() }?.let { atLeastOne(it, "the cover") }?.also {
                if (it * 100L > c.damageLeftPaise) throw FormProblem("At most ${money(c.damageLeftPaise)} of cover is left.")
            }
        }
        val note = note.trim()
        if (outcome == CaseOutcome.NONE && note.length < 10) {
            throw FormProblem("Tell the customer why, in a sentence: they see this note.")
        }
        return SupportDecision(outcome, rupees, if (outcome == CaseOutcome.REFUND) refundTo else null, note)
    }

    companion object {
        /** How [c] can be settled: damage from the cover or credits; anything else refunded (while it can be), credited or redone. */
        fun options(c: AdminSupportCase): List<CaseOutcome> = when {
            c.case.kind == SupportKind.DAMAGE -> listOf(CaseOutcome.DAMAGE_COVER, CaseOutcome.CREDITS, CaseOutcome.NONE)
            c.refundablePaise > 0 -> listOf(CaseOutcome.REFUND, CaseOutcome.CREDITS, CaseOutcome.REPEAT_VISIT, CaseOutcome.NONE)
            else -> listOf(CaseOutcome.CREDITS, CaseOutcome.REPEAT_VISIT, CaseOutcome.NONE)
        }

        /** The usual answer first: damage from the cover, else a full refund while one can be made, else a repeat visit. */
        fun of(c: AdminSupportCase) = DecisionForm(outcome = options(c).first())
    }
}

/** Reports in the support team's words, for the page, its sheet and the activity log. */
internal object SupportText {
    fun kind(kind: SupportKind): String = when (kind) {
        SupportKind.NO_SHOW -> "Professional didn't arrive"
        SupportKind.DIFFERENT_WORK -> "Different work done"
        SupportKind.NOT_FINISHED -> "Work not finished"
        SupportKind.QUALITY -> "Quality complaint"
        SupportKind.DAMAGE -> "Damage claim"
    }

    fun kind(code: String?): String = SupportKind.entries.firstOrNull { it.name == code }?.let(::kind) ?: "a problem"

    fun outcome(outcome: CaseOutcome): String = when (outcome) {
        CaseOutcome.REFUND -> "Refund"
        CaseOutcome.CREDITS -> "Money credits"
        CaseOutcome.REPEAT_VISIT -> "Repeat visit"
        CaseOutcome.DAMAGE_COVER -> "Damage cover"
        CaseOutcome.NONE -> "Turn down"
    }

    fun outcome(code: String?): String =
        CaseOutcome.entries.firstOrNull { it.name == code }?.let { if (it == CaseOutcome.NONE) "turned down" else outcome(it).lowercase() }
            ?: "settled"

    fun status(status: CaseStatus?): String = when (status) {
        CaseStatus.OPEN -> "Open"
        CaseStatus.RESOLVED -> "Settled"
        CaseStatus.REJECTED -> "Turned down"
        null -> "All"
    }

    /** What happened to a settled report, as the support team would say it. */
    fun result(c: AdminSupportCase): String {
        val r = c.case.resolution ?: return "Waiting for a decision."
        val amount = money(r.amountPaise)
        val how = when (r.outcome) {
            CaseOutcome.REFUND -> "$amount refunded " + if (r.refundTo == RefundTo.BALANCE) "to Money." else "to how they paid."
            CaseOutcome.CREDITS -> "$amount added to their Money."
            CaseOutcome.REPEAT_VISIT -> "$amount added to their Money for a repeat visit."
            CaseOutcome.DAMAGE_COVER -> "$amount of damage cover paid into their Money."
            CaseOutcome.NONE -> "Turned down."
        }
        return if (r.automatic) "$how Refunded at once when reported." else how
    }
}
