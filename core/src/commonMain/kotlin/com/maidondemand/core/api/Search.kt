package com.maidondemand.core.api

import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.Slot
import com.maidondemand.core.model.TimeOfDay
import kotlinx.datetime.LocalDate

data class SearchQuery(
    val cityId: String,
    val service: ServiceType,
    val date: LocalDate,
    val timeOfDay: TimeOfDay? = null,
    val minRating: Double? = null,
    val maxPrice: Int? = null,
    val area: String? = null,
)

data class SearchResult(
    val professional: Professional,
    val price: Int,
    /** The first open slot that matches the query's date and time of day. */
    val earliestSlot: Slot,
    val matchingSlots: Int,
)
