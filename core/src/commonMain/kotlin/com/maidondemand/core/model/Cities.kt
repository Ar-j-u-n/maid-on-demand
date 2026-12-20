package com.maidondemand.core.model

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A city in our catalogue (docs/PAN_INDIA.md; the server's `Cities` is identical). [pincodePrefixes] are the
 * first three digits of its pincodes; [lat] and [lng] its centre.
 */
data class City(
    val id: String,
    val name: String,
    val state: String,
    val aliases: List<String> = emptyList(),
    val pincodePrefixes: List<String> = emptyList(),
    val lat: Double = 0.0,
    val lng: Double = 0.0,
)

/** A city and whether anyone works there yet (from the backend). */
data class CityStatus(val city: City, val served: Boolean, val professionals: Int)

/** The 30 cities, and how a place is matched to one of them. */
object Cities {
    val all: List<City> = listOf(
        City("bengaluru", "Bengaluru", "Karnataka", listOf("Bangalore"), listOf("560", "562"), 12.9716, 77.5946),
        City("mumbai", "Mumbai", "Maharashtra", listOf("Bombay", "Thane", "Navi Mumbai"), listOf("400", "401"), 19.0760, 72.8777),
        City("delhi", "Delhi", "Delhi", listOf("New Delhi"), listOf("110"), 28.6139, 77.2090),
        City("gurugram", "Gurugram", "Haryana", listOf("Gurgaon"), listOf("122"), 28.4595, 77.0266),
        City("noida", "Noida", "Uttar Pradesh", listOf("Greater Noida", "Ghaziabad"), listOf("201"), 28.5355, 77.3910),
        City("hyderabad", "Hyderabad", "Telangana", listOf("Secunderabad"), listOf("500", "501", "502"), 17.3850, 78.4867),
        City("chennai", "Chennai", "Tamil Nadu", listOf("Madras"), listOf("600", "601", "603"), 13.0827, 80.2707),
        City("pune", "Pune", "Maharashtra", listOf("Poona", "Pimpri-Chinchwad"), listOf("411", "412"), 18.5204, 73.8567),
        City("kolkata", "Kolkata", "West Bengal", listOf("Calcutta", "Howrah"), listOf("700", "711"), 22.5726, 88.3639),
        City("ahmedabad", "Ahmedabad", "Gujarat", listOf("Amdavad", "Gandhinagar"), listOf("380", "382"), 23.0225, 72.5714),
        City("jaipur", "Jaipur", "Rajasthan", emptyList(), listOf("302", "303"), 26.9124, 75.7873),
        City("lucknow", "Lucknow", "Uttar Pradesh", emptyList(), listOf("226"), 26.8467, 80.9462),
        City("chandigarh", "Chandigarh", "Chandigarh", listOf("Mohali", "Panchkula"), listOf("160"), 30.7333, 76.7794),
        City("kochi", "Kochi", "Kerala", listOf("Cochin", "Ernakulam"), listOf("682", "683"), 9.9312, 76.2673),
        City("indore", "Indore", "Madhya Pradesh", emptyList(), listOf("452", "453"), 22.7196, 75.8577),
        City("bhopal", "Bhopal", "Madhya Pradesh", emptyList(), listOf("462"), 23.2599, 77.4126),
        City("coimbatore", "Coimbatore", "Tamil Nadu", listOf("Kovai"), listOf("641"), 11.0168, 76.9558),
        City("nagpur", "Nagpur", "Maharashtra", emptyList(), listOf("440", "441"), 21.1458, 79.0882),
        City("surat", "Surat", "Gujarat", emptyList(), listOf("394", "395"), 21.1702, 72.8311),
        City("vadodara", "Vadodara", "Gujarat", listOf("Baroda"), listOf("390", "391"), 22.3072, 73.1812),
        City("visakhapatnam", "Visakhapatnam", "Andhra Pradesh", listOf("Vizag"), listOf("530", "531"), 17.6868, 83.2185),
        City("thiruvananthapuram", "Thiruvananthapuram", "Kerala", listOf("Trivandrum"), listOf("695"), 8.5241, 76.9366),
        City("mysuru", "Mysuru", "Karnataka", listOf("Mysore"), listOf("570"), 12.2958, 76.6394),
        City("mangaluru", "Mangaluru", "Karnataka", listOf("Mangalore"), listOf("575"), 12.9141, 74.8560),
        City("bhubaneswar", "Bhubaneswar", "Odisha", emptyList(), listOf("751"), 20.2961, 85.8245),
        City("patna", "Patna", "Bihar", emptyList(), listOf("800", "801"), 25.5941, 85.1376),
        City("guwahati", "Guwahati", "Assam", emptyList(), listOf("781"), 26.1445, 91.7362),
        City("dehradun", "Dehradun", "Uttarakhand", emptyList(), listOf("248"), 30.3165, 78.0322),
        City("goa", "Goa", "Goa", listOf("Panaji", "Panjim", "Margao", "Vasco da Gama"), listOf("403"), 15.4909, 73.8278),
        City("nashik", "Nashik", "Maharashtra", listOf("Nasik"), listOf("422"), 19.9975, 73.7898),
    )

    /** Where data without a city (older bookings and professionals) belongs. */
    val DEFAULT: City = all.first()

    private val byId = all.associateBy { it.id }

    fun byId(id: String?): City? = id?.let { byId[it.trim().lowercase()] }

    /**
     * The city for a place: by [name] or an alias (case and punctuation ignored), else by [pincode] prefix,
     * else the nearest centre within 40 km of [lat], [lng]. Null when it's none of ours.
     */
    fun match(name: String? = null, pincode: String? = null, lat: Double? = null, lng: Double? = null): City? {
        val key = name?.let(::normalise)?.takeIf { it.isNotEmpty() }
        if (key != null) {
            all.firstOrNull { city -> (listOf(city.name, city.id) + city.aliases).any { normalise(it) == key } }?.let { return it }
        }
        val digits = pincode?.filter(Char::isDigit)
        if (digits != null && digits.length >= 3) {
            all.firstOrNull { digits.take(3) in it.pincodePrefixes }?.let { return it }
        }
        if (lat != null && lng != null) {
            return all.map { it to distanceKm(lat, lng, it.lat, it.lng) }.filter { it.second <= 40.0 }.minByOrNull { it.second }?.first
        }
        return null
    }

    /** Lower case, letters and digits only: "Navi-Mumbai " and "navi mumbai" match. */
    private fun normalise(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    /** Great-circle distance (haversine). */
    fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        fun rad(d: Double) = d * kotlin.math.PI / 180
        val dLat = rad(lat2 - lat1)
        val dLng = rad(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLng / 2).pow(2)
        return 2 * 6371.0 * asin(sqrt(a))
    }

    /** "560038" and the like: six digits, not starting with 0. */
    fun isPincode(text: String): Boolean = text.length == 6 && text.all(Char::isDigit) && text[0] != '0'
}
