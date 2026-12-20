package com.maidondemand.admin

import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.RULES_CHANGED
import com.maidondemand.core.admin.RuleVersion
import com.maidondemand.core.admin.Rules
import com.maidondemand.core.admin.inForce
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.IstFormat
import com.maidondemand.core.time.today
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus

/**
 * The groups of rules, each edited in its own sheet and published as a new version. [title] heads its card;
 * [action] heads its sheet.
 */
enum class RulesSheet(val title: String, val action: String) {
    Prices("Prices", "Change prices"),
    Surcharges("Busy-time charges", "Change busy-time charges"),
    Times("Booking times", "Change booking times"),
    Refunds("Refunds", "Change refunds"),
    Professionals("Professionals", "Change commission and time to accept"),
    Money("Money", "Change Money rules"),
    Pass("Pass", "Change the Pass"),
}

/** Every version, newest first, and the one in force. Edits start from [newest], which may not have started yet. */
data class RulesOverview(val versions: List<RuleVersion>, val inForce: RuleVersion?) {
    val newest: RuleVersion get() = versions.first()

    /** The newest version when it hasn't started yet. */
    val scheduled: RuleVersion? get() = newest.takeIf { it.version != inForce?.version }
}

/** The rules page: shows the rules, publishes a change to one group as the next version. */
class RulesModel(private val api: AdminApi, scope: CoroutineScope, private val clock: AppClock) :
    PageModel<RulesOverview>(scope) {
    private val _sheet = MutableStateFlow(SheetState<RulesSheet>())
    val sheet: StateFlow<SheetState<RulesSheet>> = _sheet.asStateFlow()
    private val _form = MutableStateFlow(RulesForm())
    val form: StateFlow<RulesForm> = _form.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch(): RulesOverview {
        val versions = api.ruleVersions()
        if (versions.isEmpty()) throw ApiError.Server(502) // the server always has version 1
        return RulesOverview(versions, inForce(versions, clock.now()))
    }

    /** The days a change can be scheduled for: it starts at midnight, from tomorrow to two weeks ahead. */
    fun startDays(): List<LocalDate> = (1..14).map { clock.today().plus(it, DateTimeUnit.DAY) }

    fun open(kind: RulesSheet) {
        val newest = data.value.valueOrNull?.newest ?: return
        _form.value = RulesForm.of(newest.rules)
        _sheet.value = SheetState(kind)
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun edit(change: (RulesForm) -> RulesForm) {
        _form.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    /**
     * Publishes the open sheet's group, with the rest as the newest version has them. If someone published in the
     * meantime, the server refuses it; the page then reloads, so closing the sheet shows what they changed.
     */
    fun confirm() {
        val kind = _sheet.value.kind ?: return
        val base = data.value.valueOrNull?.newest ?: return
        val form = _form.value
        val rules = try {
            form.read(kind, base.rules)
        } catch (problem: FormProblem) {
            _sheet.update { it.copy(error = problem.message) }
            return
        }
        val error = when {
            rules == base.rules -> "Nothing has changed yet."
            form.note.isBlank() -> "Say what changed and why: it goes in the version history."
            else -> null
        }
        if (error != null) {
            _sheet.update { it.copy(error = error) }
            return
        }
        val startDay = form.startDay
        scope.submit(_sheet, _notice, onFailure = { if ((it as? ApiError.Invalid)?.field == RULES_CHANGED) refresh() }) {
            val published = api.publishRules(base.version, startDay?.atStartOfDayIn(clock.zone), form.note, rules)
            refresh()
            if (startDay == null) {
                "Version ${published.version} is in force. Bookings already made keep the rules they were sold under."
            } else {
                "Version ${published.version} starts on ${IstFormat.date(startDay)} at midnight."
            }
        }
    }
}

/** A busy-time charge as typed. */
data class SurchargeForm(
    val label: String = "",
    val days: Set<DayOfWeek> = emptySet(),
    val from: String = "",
    val until: String = "",
    val amount: String = "",
)

/** A refund tier as typed. */
data class TierForm(val hours: String = "", val percent: String = "")

/**
 * What the admin types in a rules sheet: text as typed, read into numbers only on publish. Ranges are the server's
 * to check (it says what is allowed); this only reads what was typed.
 *
 * @param startDay null starts the version now; otherwise at midnight (IST) that day
 */
data class RulesForm(
    val lengths: Set<Int> = emptySet(),
    val gst: String = "",
    val serviceFee: String = "",
    val tips: String = "",
    val maxTip: String = "",
    val boost: String = "",
    val surcharges: List<SurchargeForm> = emptyList(),
    val firstStart: String = "",
    val lastEnd: String = "",
    val startEvery: Int = 60,
    val minLead: String = "",
    val daysAhead: String = "",
    val arrival: String = "",
    val tiers: List<TierForm> = emptyList(),
    val commission: String = "",
    val acceptWithin: String = "",
    val topUps: String = "",
    val minTopUp: String = "",
    val maxTopUp: String = "",
    val bonusPercent: String = "",
    val bonusFrom: String = "",
    val bonusDays: String = "",
    val bonusShare: String = "",
    val referrer: String = "",
    val referee: String = "",
    val referralDays: String = "",
    val passOnSale: Boolean = true,
    val passPrice: String = "",
    val passVisits: String = "",
    val passDays: String = "",
    val passMinutes: Int = 60,
    val startDay: LocalDate? = null,
    val note: String = "",
) {
    fun withSurcharge(index: Int, change: (SurchargeForm) -> SurchargeForm) =
        copy(surcharges = surcharges.mapIndexed { i, s -> if (i == index) change(s) else s })

    fun withTier(index: Int, change: (TierForm) -> TierForm) =
        copy(tiers = tiers.mapIndexed { i, t -> if (i == index) change(t) else t })

    /** [base] with [sheet]'s group as typed. Throws [FormProblem] for the first thing that can't be read. */
    fun read(sheet: RulesSheet, base: Rules): Rules = when (sheet) {
        RulesSheet.Prices -> base.copy(
            pricing = base.pricing.copy(
                durationsMinutes = lengths.sorted().ifEmpty { throw FormProblem("Choose at least one visit length.") },
                gstPercent = whole(gst, "GST"),
                serviceFeePaise = paise(serviceFee, "the service fee"),
                tipOptionsRupees = wholes(tips, "the suggested tips"),
                maxTipRupees = whole(maxTip, "the largest tip"),
                boostRupees = whole(boost, "the boost"),
            ),
        )
        RulesSheet.Surcharges -> base.copy(
            pricing = base.pricing.copy(
                surcharges = surcharges.mapIndexed { i, s ->
                    val name = s.label.trim().ifEmpty { throw FormProblem("Give charge ${i + 1} a name customers will see.") }
                    Rules.Surcharge(
                        label = name,
                        days = s.days,
                        from = clock(s.from, "when \"$name\" starts"),
                        until = clock(s.until, "when \"$name\" ends"),
                        amountPaise = paise(s.amount, "the amount for \"$name\""),
                    )
                },
            ),
        )
        RulesSheet.Times -> base.copy(
            slots = Rules.Slots(
                firstStart = clock(firstStart, "the first start"),
                lastEnd = clock(lastEnd, "the last end"),
                startEveryMinutes = startEvery,
                minLeadMinutes = whole(minLead, "the minimum notice"),
                daysAhead = whole(daysAhead, "how many days ahead"),
                arrivalWindowMinutes = whole(arrival, "the arrival window"),
            ),
        )
        RulesSheet.Refunds -> base.copy(
            refunds = tiers.mapIndexed { i, t ->
                Rules.RefundTier(whole(t.hours, "the notice for tier ${i + 1}"), whole(t.percent, "the refund for tier ${i + 1}"))
            }.sortedByDescending { it.hoursBefore },
        )
        RulesSheet.Professionals -> base.copy(
            partner = Rules.Partner(whole(commission, "the commission"), whole(acceptWithin, "the time to accept")),
        )
        RulesSheet.Money -> base.copy(
            money = Rules.Money(
                topUpOptions = wholes(topUps, "the suggested top-ups"),
                minTopUp = whole(minTopUp, "the smallest top-up"),
                maxTopUp = whole(maxTopUp, "the largest top-up"),
                topUpBonusPercent = whole(bonusPercent, "the top-up bonus"),
                bonusMinTopUp = whole(bonusFrom, "the top-up that earns a bonus"),
                bonusExpiryDays = whole(bonusDays, "how long a bonus lasts"),
                bonusMaxSharePercent = whole(bonusShare, "how much of a payment bonus can cover"),
                referrerReward = whole(referrer, "the reward for referring"),
                refereeReward = whole(referee, "the reward for the friend"),
                referralExpiryDays = whole(referralDays, "how long referral rewards last"),
            ),
        )
        RulesSheet.Pass -> base.copy(
            pass = Rules.Pass(
                onSale = passOnSale,
                priceRupees = atLeastOne(passPrice, "the Pass price"),
                visits = atLeastOne(passVisits, "how many visits it covers"),
                validityDays = atLeastOne(passDays, "how many days it lasts"),
                maxMinutes = passMinutes,
            ),
        )
    }

    companion object {
        /** The form for editing [rules], with every group filled in as it is. */
        fun of(rules: Rules) = with(rules) {
            RulesForm(
                lengths = pricing.durationsMinutes.toSet(),
                gst = pricing.gstPercent.toString(),
                serviceFee = rupeesText(pricing.serviceFeePaise),
                tips = pricing.tipOptionsRupees.joinToString(", "),
                maxTip = pricing.maxTipRupees.toString(),
                boost = pricing.boostRupees.toString(),
                surcharges = pricing.surcharges.map { SurchargeForm(it.label, it.days, clockText(it.from), clockText(it.until), rupeesText(it.amountPaise)) },
                firstStart = clockText(slots.firstStart),
                lastEnd = clockText(slots.lastEnd),
                startEvery = slots.startEveryMinutes,
                minLead = slots.minLeadMinutes.toString(),
                daysAhead = slots.daysAhead.toString(),
                arrival = slots.arrivalWindowMinutes.toString(),
                tiers = refunds.map { TierForm(it.hoursBefore.toString(), it.refundPercent.toString()) },
                commission = partner.commissionPercent.toString(),
                acceptWithin = partner.acceptWithinMinutes.toString(),
                topUps = money.topUpOptions.joinToString(", "),
                minTopUp = money.minTopUp.toString(),
                maxTopUp = money.maxTopUp.toString(),
                bonusPercent = money.topUpBonusPercent.toString(),
                bonusFrom = money.bonusMinTopUp.toString(),
                bonusDays = money.bonusExpiryDays.toString(),
                bonusShare = money.bonusMaxSharePercent.toString(),
                referrer = money.referrerReward.toString(),
                referee = money.refereeReward.toString(),
                referralDays = money.referralExpiryDays.toString(),
                passOnSale = pass.onSale,
                passPrice = pass.priceRupees.toString(),
                passVisits = pass.visits.toString(),
                passDays = pass.validityDays.toString(),
                passMinutes = pass.maxMinutes,
            )
        }

        /** The visit lengths offered in the form: the server takes 30 to 480 minutes in steps of 30. */
        val LENGTHS = listOf(30, 60, 90, 120, 150, 180, 240, 300, 360, 480)

        /** The longest visit a Pass can cover: the server takes 30 to 240 minutes in steps of 30. */
        val PASS_MINUTES = listOf(30, 60, 90, 120, 180, 240)

        /** How often visits can start: the server takes these three. */
        val START_EVERY = listOf(15, 30, 60)
    }
}
