package com.maidondemand.core.admin

import com.maidondemand.core.http.paise
import com.maidondemand.core.http.parseInstant
import kotlinx.serialization.Serializable

/* The admin catalogue on the wire (/api/v1/admin/catalogue). Rupee amounts are JSON numbers. */

@Serializable
internal data class AdminCatalogueDto(
    val version: Int,
    val createdAt: String,
    val note: String? = null,
    val categories: List<OptionDto> = emptyList(),
    val skills: List<OptionDto> = emptyList(),
    val images: List<String> = emptyList(),
    val defaultPriceFactor: Double = 1.0,
    val priceFactors: Map<String, Double> = emptyMap(),
    val services: List<CatalogueItemDto> = emptyList(),
)

@Serializable
internal data class OptionDto(val id: String, val name: String)

@Serializable
internal data class CatalogueItemDto(
    val id: String,
    val name: String,
    val category: String,
    val skill: String,
    val image: String? = null,
    val badge: String? = null,
    val summary: String? = null,
    val durations: List<DurationDto> = emptyList(),
    val defaultMinutes: Int = 0,
    val included: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
    val hidden: Boolean = false,
    val rating: Double = 0.0,
    val ratingCount: Int = 0,
)

@Serializable
internal data class DurationDto(val minutes: Int, val price: Double, val mrp: Double? = null)

@Serializable
internal data class CatalogueVersionDto(val version: Int, val createdAt: String, val createdBy: String? = null, val note: String? = null)

@Serializable
internal data class ServiceRequestDto(
    val baseVersion: Int,
    val note: String,
    val name: String,
    val category: String,
    val skill: String,
    val image: String,
    val badge: String? = null,
    val summary: String,
    val durations: List<DurationDto>,
    val defaultMinutes: Int,
    val included: List<String>,
    val excluded: List<String>,
    val hidden: Boolean,
)

@Serializable
internal data class PriceFactorsRequestDto(
    val baseVersion: Int,
    val note: String,
    val defaultPriceFactor: Double,
    val priceFactors: Map<String, Double>,
)

internal fun AdminCatalogueDto.toCatalogue(): AdminCatalogue? = AdminCatalogue(
    version = version,
    createdAt = parseInstant(createdAt) ?: return null,
    note = note.orEmpty(),
    categories = categories.map { CatalogueOption(it.id, it.name) },
    skills = skills.map { CatalogueOption(it.id, it.name) },
    images = images,
    defaultPriceFactor = defaultPriceFactor,
    priceFactors = priceFactors,
    services = services.map { s ->
        CatalogueEntry(
            id = s.id, name = s.name, category = s.category, skill = s.skill, image = s.image.orEmpty(),
            badge = s.badge, summary = s.summary.orEmpty(),
            lengths = s.durations.map { CatalogueLength(it.minutes, paise(it.price), paise(it.mrp ?: it.price)) },
            defaultMinutes = s.defaultMinutes, included = s.included, excluded = s.excluded, hidden = s.hidden,
            rating = s.rating, ratingCount = s.ratingCount,
        )
    },
)

internal fun CatalogueVersionDto.toLine(): CatalogueVersionLine? =
    CatalogueVersionLine(version, parseInstant(createdAt) ?: return null, createdBy.orEmpty(), note.orEmpty())

internal fun CatalogueEntry.toRequest(baseVersion: Int, note: String) = ServiceRequestDto(
    baseVersion = baseVersion,
    note = note.trim(),
    name = name.trim(),
    category = category,
    skill = skill,
    image = image,
    badge = badge?.trim()?.ifEmpty { null },
    summary = summary.trim(),
    durations = lengths.map { DurationDto(it.minutes, it.pricePaise / 100.0, it.mrpPaise / 100.0) },
    defaultMinutes = defaultMinutes,
    included = included,
    excluded = excluded,
    hidden = hidden,
)
