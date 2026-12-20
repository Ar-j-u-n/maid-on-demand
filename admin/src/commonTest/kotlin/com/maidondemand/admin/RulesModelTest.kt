package com.maidondemand.admin

import com.maidondemand.core.admin.Rules
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.Ist
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** Publishing a change to the rules from the portal. The clock is Monday 21 Dec 2026, 10:00 IST. */
@OptIn(ExperimentalCoroutinesApi::class)
class RulesModelTest {
    private val api = FakeAdminApi()
    private val clock = object : AppClock {
        override fun now() = FakeAdminApi.NOW
        override val zone = Ist.zone
    }

    private val starting = FakeAdminApi.STARTING_RULES

    @Test
    fun aChangeToOneGroupIsPublishedAsTheNextVersionWithTheRestAsTheyWere() = runTest {
        val model = RulesModel(api, this, clock)
        model.refresh(); advanceUntilIdle()
        model.open(RulesSheet.Professionals)
        model.edit { it.copy(commission = "25", note = "Commission up for the festive season") }
        model.confirm(); advanceUntilIdle()

        assertEquals("rules(base=1,from=null,Commission up for the festive season)", api.calls.last())
        val published = api.ruleVersions.first()
        assertEquals(starting.copy(partner = Rules.Partner(25, 15)), published.rules)
        assertEquals("Version 2 is in force. Bookings already made keep the rules they were sold under.", model.notice.value)
        assertFalse(model.sheet.value.open)
        assertEquals(2, model.data.value.valueOrNull?.newest?.version)
    }

    @Test
    fun aChangeForLaterStartsAtMidnightOnTheChosenDayAndShowsAsStartingLater() = runTest {
        val model = RulesModel(api, this, clock)
        model.refresh(); advanceUntilIdle()
        assertEquals(LocalDate(2026, 12, 22), model.startDays().first()) // from tomorrow: today's midnight has passed
        model.open(RulesSheet.Prices)
        model.edit { it.copy(boost = "150", startDay = LocalDate(2026, 12, 23), note = "Bigger boost") }
        model.confirm(); advanceUntilIdle()

        assertEquals("rules(base=1,from=2026-12-22T18:30:00Z,Bigger boost)", api.calls.last())
        assertEquals("Version 2 starts on Wed, 23 Dec at midnight.", model.notice.value)
        val overview = model.data.value.valueOrNull!!
        assertEquals(1, overview.inForce?.version)
        assertEquals(2, overview.scheduled?.version)
        assertEquals("Starts later", RulesText.status(overview.newest, overview).first)

        // The next change builds on version 2, not on the one in force.
        model.open(RulesSheet.Professionals)
        assertEquals("150", model.form.value.boost)
    }

    @Test
    fun whatCantBeReadNothingChangedAndNoNoteAreSaidBeforeAnythingIsSent() = runTest {
        val model = RulesModel(api, this, clock)
        model.refresh(); advanceUntilIdle()
        model.open(RulesSheet.Times)

        model.edit { it.copy(firstStart = "7am") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Enter the first start as a 24-hour time, like 08:00 or 17:30.", model.sheet.value.error)

        model.edit { it.copy(firstStart = "07:00") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Nothing has changed yet.", model.sheet.value.error)

        model.edit { it.copy(firstStart = "6") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Say what changed and why: it goes in the version history.", model.sheet.value.error)
        assertTrue(api.calls.none { it.startsWith("rules") })

        model.edit { it.copy(note = "Early starts") }
        assertNull(model.sheet.value.error) // typing clears it
        model.confirm(); advanceUntilIdle()
        assertEquals(LocalTime(6, 0), api.ruleVersions.first().rules.slots.firstStart)
    }

    @Test
    fun aVersionPublishedMeanwhileIsExplainedAndThePageReloadsToShowIt() = runTest {
        val model = RulesModel(api, this, clock)
        model.refresh(); advanceUntilIdle()
        model.open(RulesSheet.Refunds)
        api.publishedElsewhere()
        model.edit { it.copy(tiers = listOf(TierForm("12", "100")), note = "Simpler refunds") }
        model.confirm(); advanceUntilIdle()

        assertEquals("Version 2 was published after you started. Reload to see it, then make your change again.", model.sheet.value.error)
        assertTrue(model.sheet.value.open)
        assertEquals(2, model.data.value.valueOrNull?.newest?.version)
        assertEquals(2, api.ruleVersions.size)
    }

    @Test
    fun theFormReadsRupeesTimesAndListsAsAdminsTypeThem() {
        val form = RulesForm.of(starting).copy(
            surcharges = listOf(SurchargeForm("Evening rush", setOf(DayOfWeek.FRIDAY), "18", "21:30", "₹20.5")),
            tiers = listOf(TierForm("2", "50"), TierForm("24", "100")),
            tips = "₹20, 40 ,",
            lengths = emptySet(),
        )

        assertEquals(
            listOf(Rules.Surcharge("Evening rush", setOf(DayOfWeek.FRIDAY), LocalTime(18, 0), LocalTime(21, 30), 2050)),
            form.read(RulesSheet.Surcharges, starting).pricing.surcharges,
        )
        assertEquals(starting.refunds, form.read(RulesSheet.Refunds, starting).refunds) // most notice first
        assertEquals("Choose at least one visit length.", assertFailsWith<FormProblem> { form.read(RulesSheet.Prices, starting) }.message)
        assertEquals(listOf(20, 40), form.copy(lengths = setOf(60)).read(RulesSheet.Prices, starting).pricing.tipOptionsRupees)
        assertEquals(
            "Give charge 1 a name customers will see.",
            assertFailsWith<FormProblem> { form.copy(surcharges = listOf(SurchargeForm())).read(RulesSheet.Surcharges, starting) }.message,
        )
        // A form opened and published unchanged gives back exactly the rules it came from.
        RulesSheet.entries.forEach { assertEquals(starting, RulesForm.of(starting).read(it, starting)) }
    }

    @Test
    fun theRulesReadAsSentences() {
        assertEquals(listOf("24 hours or more before" to "100% refund", "2 hours or more before" to "50% refund", "Less notice" to "No refund"), RulesText.refunds(starting.refunds))
        assertEquals(listOf("Until the visit starts" to "100% refund"), RulesText.refunds(listOf(Rules.RefundTier(0, 100))))
        assertEquals("Sat, Sun, 8:00 AM to 11:00 AM: +₹20", RulesText.surcharge(starting.pricing.surcharges.single()))
        assertEquals("30 min, 1 hour, 1 h 30 min, 2 hours", RulesText.lengths(starting.pricing.durationsMinutes))
        assertEquals("From the start", RulesText.starts(api.ruleVersions.single()))
        assertEquals(Instant.fromEpochSeconds(0), api.ruleVersions.single().effectiveFrom)
    }

    @Test
    fun thePassIsChangedOnItsOwnAndNeedsAtLeastOneOfEverything() = runTest {
        val model = RulesModel(api, this, clock)
        model.refresh(); advanceUntilIdle()
        model.open(RulesSheet.Pass)
        model.edit { it.copy(passVisits = "0") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Enter how many visits it covers as 1 or more.", model.sheet.value.error)

        model.edit { it.copy(passOnSale = false, passPrice = "199", passVisits = "4", passMinutes = 90, note = "Bigger Pass, paused") }
        model.confirm(); advanceUntilIdle()
        val published = api.ruleVersions.first().rules
        assertEquals(Rules.Pass(onSale = false, priceRupees = 199, visits = 4, validityDays = starting.pass.validityDays, maxMinutes = 90), published.pass)
        assertEquals(starting.pricing, published.pricing)
    }
}
