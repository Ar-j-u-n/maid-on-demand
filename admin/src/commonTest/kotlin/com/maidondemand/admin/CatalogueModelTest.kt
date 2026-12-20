package com.maidondemand.admin

import com.maidondemand.core.admin.CatalogueLength
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Changing the catalogue from the portal. */
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogueModelTest {
    private val api = FakeAdminApi()

    @Test
    fun aNewPriceIsPublishedAsTheNextVersionAndKeepsWhatTheFormDoesNotShow() = runTest {
        val model = CatalogueModel(api, this)
        model.refresh(); advanceUntilIdle()
        model.open(CatalogueSheet.Service("sweeping-mopping"))
        assertEquals("47", model.service.value.lengths.first().price)
        model.editService { it.withLength(0) { l -> l.copy(price = "39") }.copy(note = "Festive offer") }
        model.confirm(); advanceUntilIdle()

        assertEquals("service(base=1,sweeping-mopping,Festive offer)", api.calls.last())
        val saved = api.catalogue.services.single()
        assertEquals(CatalogueLength(30, 3900, 12500), saved.lengths.first())
        assertEquals(120, saved.ratingCount)
        assertEquals("Sweeping & Mopping is saved. Customers see the change now.", model.notice.value)
        assertFalse(model.sheet.value.open)
        assertEquals(2, model.data.value.valueOrNull?.catalogue?.version)
    }

    @Test
    fun aNewServiceGetsItsIdFromItsNameAndStoppingASaleSaysWhatHappens() = runTest {
        val model = CatalogueModel(api, this)
        model.refresh(); advanceUntilIdle()
        model.open(CatalogueSheet.Service(null))
        model.editService {
            it.copy(name = "Deep Cleaning & More!", image = "/media/task_kitchen.jpg", lengths = listOf(LengthForm("120", "499", "799")), note = "New")
        }
        model.confirm(); advanceUntilIdle()
        assertEquals("service(base=1,deep-cleaning-more,New)", api.calls.last())
        assertEquals("Deep Cleaning & More! is on sale now.", model.notice.value)

        model.open(CatalogueSheet.Service("deep-cleaning-more"))
        model.editService { it.copy(onSale = false, note = "Paused") }
        model.confirm(); advanceUntilIdle()
        assertTrue(api.catalogue.services.last().hidden)
        assertEquals("Deep Cleaning & More! is no longer sold. Bookings already made keep it.", model.notice.value)
    }

    @Test
    fun whatCantBeReadAndNoChangeAreSaidBeforeAnythingIsSent() = runTest {
        val model = CatalogueModel(api, this)
        model.refresh(); advanceUntilIdle()
        model.open(CatalogueSheet.Service("sweeping-mopping"))
        model.editService { it.withLength(1) { l -> l.copy(price = "seventy") } }
        model.confirm(); advanceUntilIdle()
        assertEquals("Enter the price for 60 minutes in rupees, like 20 or 20.50.", model.sheet.value.error)

        model.editService { it.withLength(1) { l -> l.copy(price = "79") } }
        model.confirm(); advanceUntilIdle()
        assertEquals("Nothing has changed yet.", model.sheet.value.error)

        model.editService { it.copy(summary = "Every floor", note = " ") }
        model.confirm(); advanceUntilIdle()
        assertEquals("Say what changed and why: it goes in the version history.", model.sheet.value.error)
        assertTrue(api.calls.none { it.startsWith("service") })

        model.close()
        model.open(CatalogueSheet.Service(null))
        model.editService { it.copy(name = "Sweeping & Mopping", image = "/media/task_mopping.jpg", note = "Again") }
        model.confirm(); advanceUntilIdle()
        assertEquals("There's already a service called Sweeping & Mopping: change that one instead.", model.sheet.value.error)
    }

    @Test
    fun cityPricesAreReadAsFactorsAndAStaleVersionReloadsThePage() = runTest {
        val model = CatalogueModel(api, this)
        model.refresh(); advanceUntilIdle()
        model.open(CatalogueSheet.CityPrices)
        assertEquals(listOf("bengaluru" to "1"), model.prices.value.cities)
        model.editPrices { it.adding("pune").withCity(1, "0.8").copy(note = "Pune launch") }
        api.catalogue = api.catalogue.copy(version = 2) // someone else published meanwhile
        model.confirm(); advanceUntilIdle()
        assertTrue(model.sheet.value.error!!.startsWith("Version 2 of the catalogue was published after you started."))
        assertEquals(2, model.data.value.valueOrNull?.catalogue?.version)

        model.close(); model.open(CatalogueSheet.CityPrices)
        model.editPrices { it.adding("pune").withCity(1, "0.8").copy(note = "Pune launch") }
        model.confirm(); advanceUntilIdle()
        assertEquals("prices(base=2,0.9,{bengaluru=1.0, pune=0.8})", api.calls.last())
        assertEquals(listOf("× 1" to "Bengaluru", "× 0.8" to "Pune", "× 0.9" to "Every other city"), CatalogueText.cityPrices(api.catalogue))
    }

    @Test
    fun formsReadWhatAdminsType() {
        assertEquals("Mopping", CatalogueText.pictureName("/media/task_mopping.jpg"))
        assertEquals("deep-cleaning", ServiceForm.idFrom("  Deep  cleaning "))
        assertEquals("Use letters or digits in the name.", assertFailsWith<FormProblem> { ServiceForm.idFrom("!!!") }.message)
        assertEquals("Enter the factor for Pune as a number like 0.9 or 1.15.", assertFailsWith<FormProblem> { CityPricesForm("1", listOf("pune" to "lots")).read() }.message)
        assertEquals(LengthForm("30", "47", "125"), ServiceForm.of(FakeAdminApi().catalogue.services.single()).lengths.first())
    }
}
