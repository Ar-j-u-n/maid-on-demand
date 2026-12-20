package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Cities
import com.maidondemand.core.store.Badge
import com.maidondemand.core.store.Bootstrap
import com.maidondemand.core.store.Catalogue
import com.maidondemand.core.store.Category
import com.maidondemand.core.store.DurationOption
import com.maidondemand.core.store.Hero
import com.maidondemand.core.store.HomeContent
import com.maidondemand.core.store.HomeSection
import com.maidondemand.core.store.InstantOffer
import com.maidondemand.core.store.Notice
import com.maidondemand.core.store.PlaceQuery
import com.maidondemand.core.store.ResolvedPlace
import com.maidondemand.core.store.ScheduleOffer
import com.maidondemand.core.store.SignOff
import com.maidondemand.core.store.StoreConfig
import com.maidondemand.core.store.StoreService
import com.maidondemand.core.store.TitledText

/**
 * What the shop shows before anything is in the cart, as the server's AppController, CatalogueService, HomeService and
 * CityService: the words and settings, the catalogue priced for a city, the home page (with the customer's address,
 * Money and Instant when signed in) and which city a map pin is in.
 */
internal class ShopWindow(
    private val server: BuiltInServer,
    private val rules: CartRules,
    /** Who is signed in, as the server reads it from the token. */
    private val session: () -> Session?,
    private val content: suspend () -> ServerContent,
    private val business: BusinessRules,
) {
    suspend fun bootstrap(): Bootstrap {
        val words = content().words.all
        return Bootstrap(version = "builtin-" + words.hashCode().toUInt().toString(16), copy = words, config = StoreConfig(cart = CartRules.LIMITS))
    }

    suspend fun catalogue(cityId: String): Catalogue {
        val c = content()
        val city = rules.city(cityId)
        val onSale = c.catalogue.services.filterNot { it.hidden }
        val ids = onSale.map { it.id }.toSet()
        return Catalogue(
            city = city.id,
            categories = c.catalogue.categories.map { Category(it.id, it.name) },
            services = onSale.map { item ->
                val shortest = item.durations.first()
                StoreService(
                    id = item.id, name = item.name, category = item.category, image = item.image, badge = item.badge,
                    ratingLabel = Labels.rating(item.rating, item.ratingCount),
                    fromPriceLabel = Labels.rupees(c.catalogue.price(shortest.price, city.id)),
                    fromMrpLabel = Labels.rupees(c.catalogue.price(shortest.mrp, city.id)),
                    defaultMinutes = item.defaultMinutes,
                    skill = item.skill,
                    durations = item.durations.map {
                        DurationOption(it.minutes, Labels.minutes(it.minutes), Labels.rupees(c.catalogue.price(it.price, city.id)),
                            Labels.rupees(c.catalogue.price(it.mrp, city.id)))
                    },
                    summary = item.summary, included = item.included, excluded = item.excluded, steps = item.steps,
                    faqs = item.faqs, pairsWith = item.pairsWith.filter { it in ids },
                )
            },
        )
    }

    suspend fun home(cityId: String, addressId: String?): HomeContent {
        val c = content()
        val w = c.words
        val me = session()
        val address = if (me != null && !addressId.isNullOrBlank()) {
            server.addresses(me.customerId).firstOrNull { it.id == addressId } ?: throw ApiError.NotFound("Address")
        } else {
            null
        }
        val place = address?.city ?: rules.city(cityId)
        val header = if (address != null) {
            TitledText(address.title ?: address.label.label, address.subtitle ?: address.short())
        } else {
            TitledText(place.name, w.say("home.addYourAddressVisit"))
        }
        val wallet = Badge(me?.let { server.wallet(it.customerId).totalPaise }?.takeIf { it > 0 }?.let(Labels::rupees))
        val reward = business.wallet.referrerReward
        val gift = Badge(if (reward > 0) Labels.rupees(reward) else null)
        val hero = Hero(w.say("home.hero"))
        val schedule = ScheduleOffer(w.say("home.schedule"), w.say("home.pickSlot"))
        val here = server.professionals.filter { it.cityId == place.id }
        val signOff = SignOff(w.say("home.signOff.wordmark"))
        if (here.isEmpty()) {
            return HomeContent(
                header = header, wallet = wallet, gift = gift, hero = hero,
                instant = InstantOffer(false, w.say("home.instant"), w.say("home.notHere.caption", "city" to place.name)),
                schedule = schedule,
                notice = Notice(
                    w.say("home.notHere.title", "city" to place.name),
                    w.say("home.notHere.body", "city" to place.name),
                    w.say("home.notifyMe"),
                ),
                signOff = signOff,
            )
        }
        val onSale = c.catalogue.services.filterNot { it.hidden }.map { it.id }
        val sections = c.catalogue.sections.map { HomeSection(it.title, it.subtitle, it.serviceIds.filter { id -> id in onSale }) } +
            HomeSection(w.say("home.allHouseHelpServices"), w.say("home.addTasksThenBook"), onSale)
        return HomeContent(header, wallet, gift, hero, rules.instantFor(place, c), schedule, sections, null, signOff)
    }

    /** Which city and area the pin is in, and whether we work there: as the server's CityService. */
    suspend fun resolvePlace(query: PlaceQuery): ResolvedPlace {
        val w = content().words
        if (query.lat.isNaN() || query.lat !in -90.0..90.0 || query.lng.isNaN() || query.lng !in -180.0..180.0) {
            throw ApiError.Invalid("lat", w.say("city.thatNotValidLocation"))
        }
        val street = query.street.clean()
        val area = query.area.clean()
        val typedCity = query.city.clean()
        val pincode = query.pincode.clean()?.replace(" ", "")
        val city = Cities.match(typedCity, pincode, query.lat, query.lng)
        val served = city != null && server.professionals.any { it.cityId == city.id }
        val cityName = city?.name ?: typedCity
        val title = area ?: street ?: cityName ?: w.say("city.pinnedLocation")
        val cityLine = when {
            cityName == null -> pincode
            pincode == null -> cityName
            else -> "$cityName $pincode"
        }
        val parts = listOfNotNull(street, area, cityLine)
        val notice = when {
            city == null -> "We don't serve ${typedCity ?: "this place"} yet. We'll tell you when we arrive."
            !served -> "We're not in $cityName yet. We'll tell you when we arrive."
            else -> null
        }
        return ResolvedPlace(
            area = area.orEmpty(), street = street.orEmpty(), cityId = city?.id, cityName = cityName,
            pincode = pincode.orEmpty(), lat = query.lat, lng = query.lng, served = served, title = title,
            subtitle = if (parts.isEmpty()) w.say("city.moveMapYourBuilding") else parts.joinToString(", "), notice = notice,
        )
    }

    private fun String?.clean(): String? = this?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
}
