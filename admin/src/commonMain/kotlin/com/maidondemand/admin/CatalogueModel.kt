package com.maidondemand.admin

import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminCatalogue
import com.maidondemand.core.admin.CATALOGUE_CHANGED
import com.maidondemand.core.admin.CatalogueEntry
import com.maidondemand.core.admin.CatalogueLength
import com.maidondemand.core.admin.CatalogueVersionLine
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.Cities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The catalogue in force and its history. */
data class CatalogueOverview(val catalogue: AdminCatalogue, val versions: List<CatalogueVersionLine>)

/** Which catalogue sheet is open: one service ([id] null adds one), or the city prices. */
sealed interface CatalogueSheet {
    data class Service(val id: String?) : CatalogueSheet
    data object CityPrices : CatalogueSheet
}

/** The catalogue page: lists every service, changes one, or the city prices, each as the next version at once. */
class CatalogueModel(private val api: AdminApi, scope: CoroutineScope) : PageModel<CatalogueOverview>(scope) {
    private val _sheet = MutableStateFlow(SheetState<CatalogueSheet>())
    val sheet: StateFlow<SheetState<CatalogueSheet>> = _sheet.asStateFlow()
    private val _service = MutableStateFlow(ServiceForm())
    val service: StateFlow<ServiceForm> = _service.asStateFlow()
    private val _prices = MutableStateFlow(CityPricesForm())
    val prices: StateFlow<CityPricesForm> = _prices.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    override suspend fun fetch(): CatalogueOverview = coroutineScope {
        val catalogue = async { api.catalogue() }
        val versions = async { api.catalogueVersions() }
        CatalogueOverview(catalogue.await(), versions.await())
    }

    fun open(kind: CatalogueSheet) {
        val catalogue = data.value.valueOrNull?.catalogue ?: return
        when (kind) {
            is CatalogueSheet.Service -> _service.value = catalogue.services.firstOrNull { it.id == kind.id }
                ?.let(ServiceForm::of)
                ?: ServiceForm.new(catalogue)
            CatalogueSheet.CityPrices -> _prices.value = CityPricesForm.of(catalogue)
        }
        _sheet.value = SheetState(kind)
    }

    fun close() {
        if (!_sheet.value.busy) _sheet.value = SheetState()
    }

    fun editService(change: (ServiceForm) -> ServiceForm) {
        _service.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun editPrices(change: (CityPricesForm) -> CityPricesForm) {
        _prices.update(change)
        _sheet.update { it.copy(error = null) }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    /** Publishes the open sheet. If someone published meanwhile, the page reloads to show their change. */
    fun confirm() {
        val kind = _sheet.value.kind ?: return
        val catalogue = data.value.valueOrNull?.catalogue ?: return
        val note = when (kind) {
            is CatalogueSheet.Service -> _service.value.note
            CatalogueSheet.CityPrices -> _prices.value.note
        }
        val work: suspend () -> String = try {
            when (kind) {
                is CatalogueSheet.Service -> {
                    if (kind.id == null) {
                        val name = _service.value.name.trim()
                        if (name.isNotEmpty() && catalogue.services.any { it.id == ServiceForm.idFrom(name) }) {
                            throw FormProblem("There's already a service called $name: change that one instead.")
                        }
                    }
                    val entry = _service.value.read(kind.id)
                    if (entry == catalogue.services.firstOrNull { it.id == kind.id }) throw FormProblem("Nothing has changed yet.")
                    requireNote(note)
                    suspend {
                        show(CatalogueOverview(api.saveService(catalogue.version, note, entry), api.catalogueVersions()))
                        when {
                            kind.id == null -> "${entry.name} is on sale now."
                            entry.hidden -> "${entry.name} is no longer sold. Bookings already made keep it."
                            else -> "${entry.name} is saved. Customers see the change now."
                        }
                    }
                }
                CatalogueSheet.CityPrices -> {
                    val (default, factors) = _prices.value.read()
                    if (default == catalogue.defaultPriceFactor && factors == catalogue.priceFactors) {
                        throw FormProblem("Nothing has changed yet.")
                    }
                    requireNote(note)
                    suspend {
                        show(CatalogueOverview(api.savePriceFactors(catalogue.version, note, default, factors), api.catalogueVersions()))
                        "City prices are saved. Customers see the change now."
                    }
                }
            }
        } catch (problem: FormProblem) {
            _sheet.update { it.copy(error = problem.message) }
            return
        }
        scope.submit(_sheet, _notice, onFailure = { if ((it as? ApiError.Invalid)?.field == CATALOGUE_CHANGED) refresh() }, work = work)
    }

    private fun requireNote(note: String) {
        if (note.isBlank()) throw FormProblem("Say what changed and why: it goes in the version history.")
    }
}

/** A length as typed. */
data class LengthForm(val minutes: String = "", val price: String = "", val mrp: String = "")

/**
 * A service as typed. A new service's id is made from its name. Ranges and the rest are the server's to check.
 *
 * @param onSale false stops selling it
 */
data class ServiceForm(
    val name: String = "",
    val category: String = "",
    val skill: String = "",
    val image: String = "",
    val badge: String = "",
    val summary: String = "",
    val lengths: List<LengthForm> = listOf(LengthForm()),
    val defaultMinutes: String = "",
    val included: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
    val onSale: Boolean = true,
    val rating: Double = 0.0,
    val ratingCount: Int = 0,
    val note: String = "",
) {
    fun withLength(index: Int, change: (LengthForm) -> LengthForm) =
        copy(lengths = lengths.mapIndexed { i, l -> if (i == index) change(l) else l })

    /** The service as typed, under [id] (null makes one from the name). Throws [FormProblem]. */
    fun read(id: String?): CatalogueEntry {
        val name = name.trim().ifEmpty { throw FormProblem("Give the service a name customers will see.") }
        if (category.isEmpty()) throw FormProblem("Choose a category.")
        if (skill.isEmpty()) throw FormProblem("Choose who can do it.")
        if (image.isEmpty()) throw FormProblem("Choose a picture.")
        val read = lengths.mapIndexed { i, l ->
            val minutes = whole(l.minutes, "the minutes of length ${i + 1}")
            val price = paise(l.price, "the price for $minutes minutes")
            CatalogueLength(minutes, price, if (l.mrp.isBlank()) price else paise(l.mrp, "the MRP for $minutes minutes"))
        }.sortedBy { it.minutes }
        if (read.isEmpty()) throw FormProblem("Add at least one length.")
        val default = defaultMinutes.toIntOrNull()?.takeIf { m -> read.any { it.minutes == m } } ?: read.first().minutes
        return CatalogueEntry(
            id = id ?: idFrom(name),
            name = name,
            category = category,
            skill = skill,
            image = image,
            badge = badge.trim().ifEmpty { null },
            summary = summary.trim(),
            lengths = read,
            defaultMinutes = default,
            included = lines(included),
            excluded = lines(excluded),
            hidden = !onSale,
            rating = rating,
            ratingCount = ratingCount,
        )
    }

    companion object {
        fun of(entry: CatalogueEntry) = ServiceForm(
            name = entry.name,
            category = entry.category,
            skill = entry.skill,
            image = entry.image,
            badge = entry.badge.orEmpty(),
            summary = entry.summary,
            lengths = entry.lengths.map { LengthForm(it.minutes.toString(), rupeesText(it.pricePaise), rupeesText(it.mrpPaise)) },
            defaultMinutes = entry.defaultMinutes.toString(),
            included = entry.included,
            excluded = entry.excluded,
            onSale = !entry.hidden,
            rating = entry.rating,
            ratingCount = entry.ratingCount,
        )

        /** A new service, starting in the first category and skill. */
        fun new(catalogue: AdminCatalogue) = ServiceForm(
            category = catalogue.categories.firstOrNull()?.id.orEmpty(),
            skill = catalogue.skills.firstOrNull()?.id.orEmpty(),
            lengths = listOf(LengthForm("60")),
            defaultMinutes = "60",
        )

        /** "Deep Cleaning & More!" → "deep-cleaning-more". */
        fun idFrom(name: String): String =
            name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trim('-')
                .ifEmpty { throw FormProblem("Use letters or digits in the name.") }
    }
}

/** City prices as typed: the factor for cities not listed, and each listed city's. */
data class CityPricesForm(
    val defaultFactor: String = "",
    val cities: List<Pair<String, String>> = emptyList(),
    val note: String = "",
) {
    fun withCity(index: Int, factor: String) = copy(cities = cities.mapIndexed { i, c -> if (i == index) c.first to factor else c })

    /** Adds [cityId] (once), at 1. */
    fun adding(cityId: String) = if (cities.any { it.first == cityId }) this else copy(cities = cities + (cityId to "1"))

    fun read(): Pair<Double, Map<String, Double>> =
        factor(defaultFactor, "the factor for other cities") to
            cities.associate { (id, text) -> id to factor(text, "the factor for ${Cities.all.firstOrNull { it.id == id }?.name ?: id}") }

    companion object {
        fun of(catalogue: AdminCatalogue) = CityPricesForm(
            defaultFactor = factorText(catalogue.defaultPriceFactor),
            cities = catalogue.priceFactors.entries.sortedBy { it.key }.map { it.key to factorText(it.value) },
        )

        /** 1.0 → "1", 0.85 → "0.85". */
        fun factorText(factor: Double): String =
            if (factor == factor.toLong().toDouble()) factor.toLong().toString() else factor.toString()
    }
}
