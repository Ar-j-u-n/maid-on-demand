package com.maidondemand.core.model

import kotlinx.datetime.DayOfWeek
import kotlinx.serialization.Serializable

@Serializable
enum class ServiceType(val label: String, val description: String) {
    CLEANING("Cleaning", "Sweeping, mopping and dusting"),
    COOKING("Cooking", "Home-style meals for the day"),
    DISHWASHING("Dishwashing", "Utensils, sink and counters"),
    DEEP_CLEANING("Deep cleaning", "A thorough clean of a room"),
    LAUNDRY("Laundry", "Washing, drying and folding"),
    BABYSITTING("Babysitting", "Looking after children at home"),
    ELDER_CARE("Elder care", "Company and help for older family"),
}

/** Visit start times are grouped into these bands (IST, start inclusive, end exclusive). */
@Serializable
enum class TimeOfDay(val label: String, val fromHour: Int, val untilHour: Int) {
    MORNING("Morning", 7, 12),
    AFTERNOON("Afternoon", 12, 16),
    EVENING("Evening", 16, 21),
    ;

    fun contains(startHour: Int): Boolean = startHour in fromHour until untilHour
}

data class Professional(
    val id: String,
    val name: String,
    /** One of [Cities]; customers anywhere in it can book them. */
    val cityId: String,
    /** The neighbourhood they live in ("Indiranagar"): customers there are shown them first. */
    val area: String,
    val rating: Double,
    val reviewCount: Int,
    val experienceYears: Int,
    val languages: List<String>,
    val bio: String,
    /** Flat INR price for a 60-minute visit, per service offered. */
    val prices: Map<ServiceType, Int>,
    /** Working hours in IST: the first visit can start at [workStartHour], the last must end by [workEndHour]. */
    val workStartHour: Int = 7,
    val workEndHour: Int = 21,
    val daysOff: Set<DayOfWeek> = emptySet(),
    /** They may be asked for boosted visits outside their hours. Only they and admins are told; false otherwise. */
    val openToBoosts: Boolean = false,
) {
    val city: City get() = Cities.byId(cityId) ?: Cities.DEFAULT

    /** "Indiranagar, Bengaluru". */
    val place: String get() = listOf(area, city.name).filter { it.isNotBlank() }.distinct().joinToString(", ")

    fun offers(service: ServiceType): Boolean = service in prices
    fun priceFor(service: ServiceType): Int? = prices[service]
}
