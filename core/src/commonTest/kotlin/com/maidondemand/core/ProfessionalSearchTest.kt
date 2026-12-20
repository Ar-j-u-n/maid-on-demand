package com.maidondemand.core

import com.maidondemand.testing.SeedData
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.TimeOfDay
import com.maidondemand.testing.ProfessionalSearch
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.testing.SlotRules
import com.maidondemand.core.time.Ist
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class ProfessionalSearchTest {
    private val rules = SlotRules(Ist.zone)
    private val tuesday = LocalDate.parse("2026-12-22")

    private fun search(query: SearchQuery, taken: Set<Pair<String, Int>> = emptySet()) =
        ProfessionalSearch.search(SeedData.professionals, query) { pro ->
            rules.openSlots(pro, query.date, MONDAY_9AM, query.timeOfDay) { start ->
                taken.any { (id, hour) -> id == pro.id && start == ist(query.date.toString(), hour) }
            }
        }

    private val indiranagar = SearchQuery("bengaluru", ServiceType.CLEANING, tuesday, area = "Indiranagar")

    private fun List<com.maidondemand.core.api.SearchResult>.ids(area: String = "Indiranagar") =
        filter { it.professional.area == area }.map { it.professional.id }

    @Test
    fun `only professionals in the city who offer the service - the customer's area first`() {
        val results = search(indiranagar.copy(service = ServiceType.COOKING))
        assertEquals(setOf("pro-asha", "pro-farida"), results.take(2).map { it.professional.id }.toSet())
        assertEquals(setOf("pro-asha", "pro-farida", "pro-meena", "pro-sunita", "pro-prakash", "pro-geetha"), results.map { it.professional.id }.toSet())
        assertTrue(results.all { it.professional.cityId == "bengaluru" })
    }

    @Test
    fun `another city has its own professionals - and an unserved one none`() {
        val mumbai = search(SearchQuery("mumbai", ServiceType.CLEANING, tuesday, area = "Powai"))
        assertEquals(listOf("pro-imran", "pro-sneha"), mumbai.map { it.professional.id })
        assertTrue(search(SearchQuery("jaipur", ServiceType.CLEANING, tuesday)).isEmpty())
    }

    @Test
    fun `area matching ignores case and spaces`() {
        assertTrue(ProfessionalSearch.sameArea("HSR Layout", "hsr layout"))
        assertTrue(ProfessionalSearch.sameArea("HSR Layout", "HSRLayout "))
        assertTrue(!ProfessionalSearch.sameArea("HSR Layout", null))
    }

    @Test
    fun `price is the professional's flat price for that service`() {
        val asha = search(indiranagar).first { it.professional.id == "pro-asha" }
        assertEquals(449, asha.price)
    }

    @Test
    fun `sorted by area - then earliest slot - then rating`() {
        // Asha and Lakshmi both free at 7 AM; Lakshmi rates higher.
        val results = search(indiranagar)
        assertEquals(listOf("pro-lakshmi", "pro-asha"), results.take(2).map { it.professional.id })
        // Take Lakshmi's 7 AM: Asha's 7 AM is now earlier than Lakshmi's 8 AM.
        val later = search(indiranagar, taken = setOf("pro-lakshmi" to 7))
        assertEquals(listOf("pro-asha", "pro-lakshmi"), later.take(2).map { it.professional.id })
        assertEquals(ist("2026-12-22", 8), later[1].earliestSlot.start)
    }

    @Test
    fun `filters by rating - price and time of day`() {
        assertEquals(listOf("pro-lakshmi"), search(indiranagar.copy(minRating = 4.85)).map { it.professional.id })
        assertEquals(listOf("pro-asha"), search(indiranagar.copy(maxPrice = 450)).ids())
        // Lakshmi stops at 3 PM, so only Asha has evening slots in Indiranagar.
        val evening = search(indiranagar.copy(timeOfDay = TimeOfDay.EVENING))
        assertEquals(listOf("pro-asha"), evening.ids())
        val asha = evening.first()
        assertEquals(ist("2026-12-22", 16), asha.earliestSlot.start)
        assertEquals(5, asha.matchingSlots)
    }

    @Test
    fun `no matches gives an empty list - not an error`() {
        assertTrue(search(indiranagar.copy(maxPrice = 100)).isEmpty())
        // Everyone in Indiranagar fully booked in the morning: only other areas are left.
        val allMorning = (7..11).flatMap { h -> listOf("pro-asha" to h, "pro-lakshmi" to h) }.toSet()
        assertTrue(search(indiranagar.copy(timeOfDay = TimeOfDay.MORNING), allMorning).ids().isEmpty())
    }
}
