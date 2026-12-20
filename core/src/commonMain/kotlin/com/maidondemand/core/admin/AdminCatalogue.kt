package com.maidondemand.core.admin

import kotlin.time.Instant

/**
 * The catalogue as admins edit it: every service with its base prices (hidden ones too), the categories, skills and
 * pictures a service can use, and how prices scale by city. Base prices are for a city whose factor is 1; customers
 * in a city pay the base price times its factor, to the whole rupee.
 */
data class AdminCatalogue(
    val version: Int,
    val createdAt: Instant,
    val note: String,
    val categories: List<CatalogueOption>,
    /** Skill ids as the server names them (CLEANING), with their names. */
    val skills: List<CatalogueOption>,
    /** Server paths, like /media/task_mopping.jpg. */
    val images: List<String>,
    val defaultPriceFactor: Double,
    /** City id to factor; cities not listed use [defaultPriceFactor]. */
    val priceFactors: Map<String, Double>,
    val services: List<CatalogueEntry>,
)

data class CatalogueOption(val id: String, val name: String)

/** One service. [hidden]: no longer sold, though bookings made with it keep its name. */
data class CatalogueEntry(
    val id: String,
    val name: String,
    val category: String,
    val skill: String,
    val image: String,
    val badge: String?,
    val summary: String,
    val lengths: List<CatalogueLength>,
    val defaultMinutes: Int,
    val included: List<String>,
    val excluded: List<String>,
    val hidden: Boolean,
    val rating: Double = 0.0,
    val ratingCount: Int = 0,
)

/** A bookable length with its base price and MRP (the struck-out price), GST not included. */
data class CatalogueLength(val minutes: Int, val pricePaise: Long, val mrpPaise: Long)

/** One published catalogue version, for the history. */
data class CatalogueVersionLine(val version: Int, val createdAt: Instant, val createdBy: String, val note: String)

/** The refusal's field when someone published a catalogue version after the admin started editing. */
const val CATALOGUE_CHANGED = "CATALOGUE_CHANGED"
