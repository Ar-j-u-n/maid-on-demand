package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.ProfessionalDetail
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.Slot
import com.maidondemand.core.time.AppClock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

/**
 * The built-in server's catalogue of professionals: who works where, their open visits on a day (with any busy-time
 * surcharge), the bill for one visit, and which cities are served. Reads only; nothing here is saved.
 *
 * Not locked itself: [BuiltInServer] calls it with its lock held.
 */
internal class CatalogueDesk(
    private val professionals: List<Professional>,
    private val diary: Diary,
    private val rules: SlotRules,
    private val clock: AppClock,
    private val business: BusinessRules,
) {
    fun search(query: SearchQuery): List<SearchResult> {
        rules.dateProblem(query.date, today())?.let { throw ApiError.Invalid("date", it.message) }
        query.minRating?.let { if (it !in 0.0..5.0) throw ApiError.Invalid("minRating", "Rating must be 0 to 5.") }
        query.maxPrice?.let { if (it <= 0) throw ApiError.Invalid("maxPrice", "Maximum price must be positive.") }
        return ProfessionalSearch.search(professionals, query) { pro ->
            rules.openSlots(pro, query.date, clock.now(), query.timeOfDay) { start -> diary.isTaken(pro.id, start) }
                .map(::withSurcharge)
        }
    }

    fun professional(id: String, service: ServiceType, date: LocalDate): ProfessionalDetail {
        val pro = professionals.find { it.id == id } ?: throw ApiError.NotFound("Professional")
        val price = pro.priceFor(service) ?: throw ApiError.Invalid("service", "${pro.name} doesn't offer ${service.label}.")
        rules.dateProblem(date, today())?.let { throw ApiError.Invalid("date", it.message) }
        val slots = rules.openSlots(pro, date, clock.now()) { start -> diary.isTaken(pro.id, start) }.map(::withSurcharge)
        return ProfessionalDetail(pro, service, price, date, slots)
    }

    /** The bill for one visit. Checks the slot's shape and timing, not whether it is still free. */
    fun quote(request: QuoteRequest): PriceQuote {
        val pro = professionals.find { it.id == request.professionalId } ?: throw ApiError.NotFound("Professional")
        val rate = pro.priceFor(request.service)
            ?: throw ApiError.Invalid("service", "${pro.name} doesn't offer ${request.service.label}.")
        business.tipProblem(request.tip)?.let { throw ApiError.Invalid("tip", it) }
        rules.problemWith(request.startAt, clock.now())?.let { throw ApiError.Invalid("slot", it.message) }
        return business.quote(pro.name, request.service, rate, request.startAt, request.tip, clock.zone)
    }

    /** Every city in the catalogue, served when someone works there. */
    fun cities(): List<CityStatus> {
        val counts = professionals.groupingBy { it.cityId }.eachCount()
        return Cities.all.map { CityStatus(it, served = (counts[it.id] ?: 0) > 0, professionals = counts[it.id] ?: 0) }
    }

    private fun withSurcharge(slot: Slot): Slot =
        business.surchargeFor(slot.start, clock.zone)?.let { slot.copy(surcharge = it.amount, surchargeLabel = it.label) } ?: slot

    private fun today(): LocalDate = clock.now().toLocalDateTime(clock.zone).date
}
