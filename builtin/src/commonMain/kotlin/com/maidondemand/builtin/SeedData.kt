package com.maidondemand.builtin

import com.maidondemand.core.model.Professional
import com.maidondemand.core.model.ServiceType.BABYSITTING
import com.maidondemand.core.model.ServiceType.CLEANING
import com.maidondemand.core.model.ServiceType.COOKING
import com.maidondemand.core.model.ServiceType.DISHWASHING
import com.maidondemand.core.model.ServiceType.ELDER_CARE
import com.maidondemand.core.model.ServiceType.LAUNDRY
import kotlinx.datetime.DayOfWeek

/**
 * Nine professionals in Bengaluru (three per area) with varied hours, prices and days off, and two each in
 * five more cities so the offline demo works anywhere we serve. Every service in the catalogue has someone in
 * Bengaluru: cleaning, cooking and dishwashing everywhere; laundry, babysitting and elder care with a few.
 */
object SeedData {
    private const val BENGALURU = "bengaluru"

    val professionals: List<Professional> = listOf(
        Professional(
            id = "pro-asha", name = "Asha Nair", cityId = BENGALURU, area = "Indiranagar",
            rating = 4.8, reviewCount = 214, experienceYears = 9, languages = listOf("Kannada", "Malayalam", "English"),
            bio = "Known for spotless kitchens and careful work around kids and pets.",
            prices = mapOf(CLEANING to 449, COOKING to 549, DISHWASHING to 299, LAUNDRY to 399),
        ),
        Professional(
            id = "pro-lakshmi", name = "Lakshmi Gowda", cityId = BENGALURU, area = "Indiranagar",
            rating = 4.9, reviewCount = 388, experienceYears = 12, languages = listOf("Kannada", "Hindi"),
            bio = "Deep-clean specialist. Brings eco-friendly supplies to every visit.",
            prices = mapOf(CLEANING to 499, DISHWASHING to 349, BABYSITTING to 549, ELDER_CARE to 549),
            workStartHour = 7, workEndHour = 15, daysOff = setOf(DayOfWeek.SUNDAY),
        ),
        Professional(
            id = "pro-farida", name = "Farida Begum", cityId = BENGALURU, area = "Indiranagar",
            rating = 4.4, reviewCount = 96, experienceYears = 5, languages = listOf("Hindi", "Urdu", "Kannada"),
            bio = "Home-style North Indian and Hyderabadi cooking; happy to follow your recipes.",
            prices = mapOf(COOKING to 599, DISHWASHING to 279),
            workStartHour = 10, workEndHour = 21,
        ),
        Professional(
            id = "pro-meena", name = "Meena Raj", cityId = BENGALURU, area = "Koramangala",
            rating = 4.7, reviewCount = 167, experienceYears = 8, languages = listOf("Tamil", "Kannada", "English"),
            bio = "South Indian meals, tiffins and meal prep for the week.",
            prices = mapOf(COOKING to 529, CLEANING to 429),
        ),
        Professional(
            id = "pro-ravi", name = "Ravi Kumar", cityId = BENGALURU, area = "Koramangala",
            rating = 4.2, reviewCount = 58, experienceYears = 3, languages = listOf("Kannada", "Telugu"),
            bio = "Fast, thorough cleaning for apartments and offices.",
            prices = mapOf(CLEANING to 349, DISHWASHING to 249),
            workStartHour = 7, workEndHour = 19,
        ),
        Professional(
            id = "pro-sunita", name = "Sunita Devi", cityId = BENGALURU, area = "Koramangala",
            rating = 4.6, reviewCount = 241, experienceYears = 10, languages = listOf("Hindi", "Bengali"),
            bio = "Bengali and North Indian cooking, light cleaning on request.",
            prices = mapOf(COOKING to 579, CLEANING to 399, DISHWASHING to 299, LAUNDRY to 379, ELDER_CARE to 529),
            daysOff = setOf(DayOfWeek.WEDNESDAY),
        ),
        Professional(
            id = "pro-kavya", name = "Kavya Reddy", cityId = BENGALURU, area = "HSR Layout",
            rating = 4.8, reviewCount = 153, experienceYears = 6, languages = listOf("Telugu", "Kannada", "English"),
            bio = "Organised and quick; great with post-party clean-ups.",
            prices = mapOf(CLEANING to 469, DISHWASHING to 319, ELDER_CARE to 499),
        ),
        Professional(
            id = "pro-prakash", name = "Prakash Shetty", cityId = BENGALURU, area = "HSR Layout",
            rating = 4.3, reviewCount = 72, experienceYears = 4, languages = listOf("Kannada", "Tulu", "Hindi"),
            bio = "Mangalorean and Udupi cooking; early-morning visits.",
            prices = mapOf(COOKING to 499, DISHWASHING to 259),
            workStartHour = 7, workEndHour = 13,
        ),
        Professional(
            id = "pro-geetha", name = "Geetha Pillai", cityId = BENGALURU, area = "HSR Layout",
            rating = 4.5, reviewCount = 119, experienceYears = 7, languages = listOf("Malayalam", "Tamil", "English"),
            bio = "Gentle, detail-focused cleaning; elder-friendly homes.",
            prices = mapOf(CLEANING to 419, COOKING to 489, DISHWASHING to 289, LAUNDRY to 369, BABYSITTING to 529),
            workStartHour = 12, workEndHour = 21, daysOff = setOf(DayOfWeek.MONDAY),
        ),
        elsewhere("pro-sneha", "Sneha Patil", "mumbai", "Andheri West", 4.7, listOf("Marathi", "Hindi"), 499, 579, 329),
        elsewhere("pro-imran", "Imran Shaikh", "mumbai", "Powai", 4.5, listOf("Hindi", "Urdu", "English"), 469, null, 299),
        elsewhere("pro-pooja", "Pooja Sharma", "delhi", "Lajpat Nagar", 4.8, listOf("Hindi", "Punjabi"), 449, 549, 299),
        elsewhere("pro-arun", "Arun Verma", "delhi", "Dwarka", 4.4, listOf("Hindi", "English"), 399, null, 259),
        elsewhere("pro-swathi", "Swathi Rao", "hyderabad", "Madhapur", 4.6, listOf("Telugu", "Hindi"), 429, 529, 289),
        elsewhere("pro-nazia", "Nazia Begum", "hyderabad", "Banjara Hills", 4.7, listOf("Urdu", "Telugu", "Hindi"), null, 599, 299),
        elsewhere("pro-kalai", "Kalaivani S", "chennai", "Adyar", 4.8, listOf("Tamil", "English"), 449, 519, 279),
        elsewhere("pro-murugan", "Murugan K", "chennai", "Velachery", 4.3, listOf("Tamil"), 379, null, 249),
        elsewhere("pro-anjali", "Anjali Deshmukh", "pune", "Kothrud", 4.6, listOf("Marathi", "Hindi", "English"), 459, 539, 299),
        elsewhere("pro-rahul", "Rahul Jadhav", "pune", "Viman Nagar", 4.2, listOf("Marathi", "Hindi"), 389, null, 259),
    )

    /** A professional outside Bengaluru, working 8 to 20 every day; a null price is a service not offered. */
    private fun elsewhere(
        id: String, name: String, city: String, area: String, rating: Double, languages: List<String>,
        cleaning: Int?, cooking: Int?, dishes: Int?,
    ) = Professional(
        id = id, name = name, cityId = city, area = area,
        rating = rating, reviewCount = (rating * 31).toInt(), experienceYears = (rating * 2).toInt(), languages = languages,
        bio = "Careful, punctual and easy to talk to. Happy to follow how you like things done.",
        prices = listOfNotNull(cleaning?.let { CLEANING to it }, cooking?.let { COOKING to it }, dishes?.let { DISHWASHING to it }).toMap(),
        workStartHour = 8, workEndHour = 20,
    )
}
