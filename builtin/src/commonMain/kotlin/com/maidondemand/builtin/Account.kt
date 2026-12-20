package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.Session
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.Cities
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.InstantMillisSerializer
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.WalletEntryType
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.store.BookingRatings
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.FavouritePro
import com.maidondemand.core.store.GiftCard
import com.maidondemand.core.store.GiftCardTerms
import com.maidondemand.core.store.GiftCards
import com.maidondemand.core.store.PendingRating
import com.maidondemand.core.store.VisitRating
import com.maidondemand.core.time.AppClock
import kotlin.random.Random
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable

/**
 * The customer's account beyond bookings, built in: gift cards, rating visits, favourite professionals and
 * deleting the account. The rules and sentences follow the maid-booking server (GiftCardService, RatingService,
 * FavouriteService, AccountService). A visit counts as done once its time is over, as the app shows it.
 */
internal class Account(
    private val server: BuiltInServer,
    private val shop: Shop,
    private val clock: AppClock,
    store: KeyValueStore,
    private val session: () -> Session?,
    private val content: suspend () -> ServerContent = { ServerContent.load() },
    private val random: Random = Random.Default,
) {
    private val saved = Saved(store, KEY, AccountState.serializer()) { AccountState() }

    private fun me(): Session = session() ?: throw ApiError.Unauthorized()

    // ---- Deleting the account -------------------------------------------------------------------------------

    suspend fun deletionCheck(): DeletionCheck {
        val w = content().words
        val me = me()
        val now = clock.now()
        val blockers = buildList {
            if (server.allBookings(me.customerId).any { it.status == BookingStatus.CONFIRMED && !it.hasEnded(now) }) {
                add(w.say("account.delete.blocker.upcoming"))
            }
            val wallet = server.wallet(me.customerId)
            if (wallet.cashPaise > 0) add(w.say("account.delete.blocker.money", "amount" to Labels.rupees(wallet.cashPaise)))
            else if (wallet.bonusPaise > 0) add(w.say("account.delete.blocker.bonus", "amount" to Labels.rupees(wallet.bonusPaise)))
            shop.passLeft(me.customerId)?.let { (visits, ends) ->
                add(w.say("account.delete.blocker.pass", "visits" to Labels.plural(visits, "Pass visit", "Pass visits"),
                    "day" to Labels.day(ends.toLocalDateTime(clock.zone).date, now.toLocalDateTime(clock.zone).date)))
            }
        }
        return DeletionCheck(blockers.isEmpty(), blockers, REMOVED, KEPT)
    }

    /** Deletes the account: refused while anything blocks it. The app signs out after. */
    suspend fun deleteAccount() {
        val check = deletionCheck()
        if (!check.allowed) throw ApiError.Invalid("account", check.blockers.first())
        val id = me().customerId
        server.forgetCustomer(id)
        shop.forget(id)
        saved.update { s ->
            s.copy(
                favourites = s.favourites - id,
                ratings = s.ratings.mapValues { (_, r) -> if (r.customerId == id) r.copy(customerId = DELETED, comment = "") else r },
                cards = s.cards.map { if (it.buyerId == id) it.copy(buyerId = DELETED) else it },
            )
        }
    }

    // ---- Gift cards -----------------------------------------------------------------------------------------

    suspend fun giftCards(): GiftCards {
        val me = me()
        val now = clock.now()
        val mine = saved.get().cards.filter { it.buyerId == me.customerId }.sortedByDescending { it.purchasedAt }
        return GiftCards(GiftCardTerms(GIFT_AMOUNTS, GIFT_DAYS), mine.map { it.view(now) })
    }

    /** Buys a card with UPI or a card (simulated). Once per key: a retry gives back the same card. */
    suspend fun buyGiftCard(amount: Int, method: PaymentMethod, key: String): GiftCard {
        val w = content().words
        val me = me()
        val now = clock.now()
        saved.get().cards.firstOrNull { it.key == key && it.buyerId == me.customerId }?.let { return it.view(now) }
        if (method != PaymentMethod.UPI && method != PaymentMethod.CARD) throw ApiError.Invalid("method", w.say("giftCard.payGiftCardWith"))
        if (amount !in GIFT_AMOUNTS) throw ApiError.Invalid("amount", w.say("giftCard.pickOneAmountsShown"))
        if (server.paymentDeclined()) throw ApiError.PaymentDeclined(w.say("payment.declined", "reason" to "your bank said no (simulated)"))
        val card = CardRecord(
            id = "gc-" + code().lowercase(), code = code(), amount = amount, buyerId = me.customerId, key = key,
            purchasedAt = now, expiresAt = now + GIFT_DAYS.days,
        )
        return saved.change { s ->
            val earlier = s.cards.firstOrNull { it.key == key && it.buyerId == me.customerId }
            if (earlier != null) s to earlier else s.copy(cards = s.cards + card) to card
        }.view(now)
    }

    /** Adds a card's value to Money as cash. Five wrong codes in an hour, then a wait. */
    suspend fun redeemGiftCard(code: String): Wallet {
        val w = content().words
        val me = me()
        val now = clock.now()
        val typed = code.uppercase().filter { it.isLetterOrDigit() }
        val tries = saved.get().wrongCodes[me.customerId].orEmpty().filter { now - it < REDEEM_WINDOW }
        if (tries.size >= REDEEM_ATTEMPTS) {
            throw ApiError.RateLimited(REDEEM_WINDOW.inWholeSeconds, w.say("giftCard.tooManyTries", "minutes" to REDEEM_WINDOW.inWholeMinutes))
        }
        val card = saved.get().cards.firstOrNull { it.code == typed }
        if (card == null) {
            saved.update { s -> s.copy(wrongCodes = s.wrongCodes + (me.customerId to (tries + now))) }
            throw ApiError.Invalid("code", w.say("giftCard.weDonKnowThis"))
        }
        if (card.redeemedAt != null) throw ApiError.Invalid("code", w.say("giftCard.thisGiftCardHas"))
        if (now >= card.expiresAt) throw ApiError.Invalid("code", w.say("giftCard.thisGiftCardHas2"))
        val claimed = saved.change { s ->
            val current = s.cards.first { it.id == card.id }
            if (current.redeemedAt != null) {
                s to false
            } else {
                s.copy(cards = s.cards.map { if (it.id == card.id) it.copy(redeemedAt = now, redeemedBy = me.customerId) else it }) to true
            }
        }
        if (!claimed) throw ApiError.Invalid("code", w.say("giftCard.thisGiftCardHas"))
        return server.addMoney(me.customerId, card.amount * 100L, WalletEntryType.GIFT_CARD, w.say("giftCard.giftCard"), "gift:${card.id}")
    }

    private fun code(): String = (1..12).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")

    // ---- Ratings ----------------------------------------------------------------------------------------------

    suspend fun bookingRatings(bookingId: String): BookingRatings {
        val me = me()
        val booking = server.booking(me.customerId, bookingId)
        val now = clock.now()
        val rated = saved.get().ratings[booking.id]
        val visits = if (booking.done(now)) {
            listOf(
                VisitRating(
                    occurrenceId = booking.id, startAt = booking.startAt.toString(), completedAt = booking.endAt.toString(),
                    canRate = rated == null && now < booking.rateBy(), rateBy = booking.rateBy().toString(),
                    stars = rated?.stars, tags = rated?.tags.orEmpty(), comment = rated?.comment?.takeIf { it.isNotEmpty() },
                ),
            )
        } else {
            emptyList()
        }
        return BookingRatings(booking.id, booking.professionalId, booking.professionalName, RATING_TAGS, visits)
    }

    suspend fun pendingRatings(): List<PendingRating> {
        val me = me()
        val now = clock.now()
        val rated = saved.get().ratings
        return server.allBookings(me.customerId)
            .filter { it.done(now) && now < it.rateBy() && it.id !in rated }
            .sortedByDescending { it.endAt }
            .map { PendingRating(it.id, it.id, it.professionalId, it.professionalName, it.display?.title.orEmpty(), it.endAt.toString(), it.rateBy().toString()) }
    }

    suspend fun rateVisit(bookingId: String, occurrenceId: String, stars: Int, tags: List<String>, comment: String) {
        val w = content().words
        val me = me()
        val booking = server.booking(me.customerId, bookingId)
        val now = clock.now()
        if (occurrenceId != booking.id) throw ApiError.NotFound("Visit")
        if (stars !in 1..5) throw ApiError.Invalid("stars", "Pick 1 to 5 stars")
        if (!booking.done(now)) throw ApiError.Invalid("occurrenceId", w.say("rating.youCanRateVisit"))
        if (now >= booking.rateBy()) throw ApiError.Invalid("occurrenceId", w.say("rating.closed", "days" to RATING_DAYS))
        val picked = tags.distinct()
        if (picked.any { it !in RATING_TAGS }) throw ApiError.Invalid("tags", w.say("rating.pickTagsFromList"))
        val record = RatingRecord(me.customerId, booking.professionalId, stars, picked, comment.trim().take(MAX_COMMENT), now)
        val fresh = saved.change { s -> if (booking.id in s.ratings) s to false else s.copy(ratings = s.ratings + (booking.id to record)) to true }
        if (!fresh) throw ApiError.Invalid("occurrenceId", w.say("rating.youAlreadyRatedThis"))
    }

    // ---- Favourites -------------------------------------------------------------------------------------------

    suspend fun favourites(): List<FavouritePro> {
        val me = me()
        val ids = saved.get().favourites[me.customerId].orEmpty()
        val bookings = server.allBookings(me.customerId)
        val now = clock.now()
        return ids.mapNotNull { id ->
            val pro = server.professionals.firstOrNull { it.id == id } ?: return@mapNotNull null
            val last = bookings.filter { it.professionalId == id && it.done(now) }.maxByOrNull { it.startAt }
            FavouritePro(
                maidId = pro.id, name = pro.name, rating = pro.rating, ratingCount = pro.reviewCount,
                ratingLabel = Labels.rating(pro.rating, pro.reviewCount), city = Cities.byId(pro.cityId)?.name,
                bookable = true, lastVisit = last?.endAt?.toString(), lastBookingId = last?.id,
                lastItems = last?.tasks.orEmpty().map { CartItem(it.serviceId, it.minutes) },
            )
        }
    }

    /** Keeps (newest first, at most 20) or forgets a professional the customer has had a visit with. */
    suspend fun setFavourite(maidId: String, favourite: Boolean): List<FavouritePro> {
        val w = content().words
        val me = me()
        if (favourite) {
            val now = clock.now()
            val hadVisit = server.allBookings(me.customerId).any { it.professionalId == maidId && it.done(now) }
            if (!hadVisit) throw ApiError.Invalid("maidId", w.say("favourite.youCanKeepProfessional"))
        }
        saved.update { s ->
            val mine = s.favourites[me.customerId].orEmpty() - maidId
            val next = if (favourite) (listOf(maidId) + mine).take(MAX_FAVOURITES) else mine
            s.copy(favourites = s.favourites + (me.customerId to next))
        }
        return favourites()
    }

    private fun Booking.done(now: Instant): Boolean = status == BookingStatus.CONFIRMED && hasEnded(now)

    private fun Booking.rateBy(): Instant = endAt + RATING_DAYS.days

    private fun CardRecord.view(now: Instant) = GiftCard(
        id = id, code = code, amount = amount, purchasedAt = purchasedAt.toString(), expiresAt = expiresAt.toString(),
        state = when {
            redeemedAt != null -> "USED"
            now >= expiresAt -> "EXPIRED"
            else -> "UNUSED"
        },
        redeemedAt = redeemedAt?.toString(),
    )

    companion object {
        /** As the server's application.yml (relationship). */
        val GIFT_AMOUNTS = listOf(250, 500, 1000, 2000)
        const val GIFT_DAYS = 365
        const val RATING_DAYS = 7
        const val MAX_FAVOURITES = 20
        const val MAX_COMMENT = 500
        const val REDEEM_ATTEMPTS = 5
        val REDEEM_WINDOW = 60.minutes
        val RATING_TAGS = listOf("On time", "Thorough", "Friendly", "Followed instructions", "Left it tidy", "Came late", "Missed some spots")
        private val REMOVED = listOf("Your name, number and email", "Your saved addresses", "Your name and address on past bookings")
        private val KEPT = listOf("Booking and payment records, without your name, as the law requires")
        /** No 0/O or 1/I: codes are read out and typed. */
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val DELETED = "deleted"
        private const val KEY = "account_state_v1"
    }
}

@Serializable
internal data class AccountState(
    val cards: List<CardRecord> = emptyList(),
    /** By booking id (one visit a booking). */
    val ratings: Map<String, RatingRecord> = emptyMap(),
    /** Professionals' ids by customer, newest first. */
    val favourites: Map<String, List<String>> = emptyMap(),
    /** When each customer typed a code we don't know, for the wait after too many. */
    val wrongCodes: Map<String, List<@Serializable(with = InstantMillisSerializer::class) Instant>> = emptyMap(),
)

@Serializable
internal data class CardRecord(
    val id: String,
    val code: String,
    val amount: Int,
    val buyerId: String,
    val key: String,
    @Serializable(with = InstantMillisSerializer::class) val purchasedAt: Instant,
    @Serializable(with = InstantMillisSerializer::class) val expiresAt: Instant,
    @Serializable(with = InstantMillisSerializer::class) val redeemedAt: Instant? = null,
    val redeemedBy: String? = null,
)

@Serializable
internal data class RatingRecord(
    val customerId: String,
    val maidId: String,
    val stars: Int,
    val tags: List<String>,
    val comment: String,
    @Serializable(with = InstantMillisSerializer::class) val at: Instant,
)
