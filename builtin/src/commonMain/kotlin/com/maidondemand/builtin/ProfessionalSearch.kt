package com.maidondemand.builtin

import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.model.Slot

import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.TimeOfDay
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/**
 * Who to look for: in [cityId] (one of Cities), offering [service] on [date]. [area] is where the customer
 * is: professionals who live there come first.
 */
@Serializable
/**
 * Pure search: who in the city offers the service, passes the rating and price filters, and has at least
 * one open slot that matches. Sorted by whether they live in the customer's area, then earliest slot,
 * then rating (high first), then price.
 */
object ProfessionalSearch {
    fun search(
        professionals: List<Professional>,
        query: SearchQuery,
        openSlots: (Professional) -> List<Slot>,
    ): List<SearchResult> = professionals.asSequence()
        .filter { it.cityId == query.cityId }
        .mapNotNull { pro -> pro.priceFor(query.service)?.let { price -> pro to price } }
        .filter { (pro, _) -> query.minRating.let { it == null || pro.rating >= it } }
        .filter { (_, price) -> query.maxPrice.let { it == null || price <= it } }
        .mapNotNull { (pro, price) ->
            val slots = openSlots(pro)
            slots.firstOrNull()?.let { SearchResult(pro, price, it, slots.size) }
        }
        .sortedWith(
            compareBy<SearchResult> { !sameArea(it.professional.area, query.area) }
                .thenBy { it.earliestSlot.start }
                .thenByDescending { it.professional.rating }
                .thenBy { it.price }
                .thenBy { it.professional.name },
        )
        .toList()

    /** Case and spaces ignored: "hsr layout" is "HSR Layout". */
    fun sameArea(a: String, b: String?): Boolean =
        b != null && a.lowercase().filter(Char::isLetterOrDigit) == b.lowercase().filter(Char::isLetterOrDigit)
}
