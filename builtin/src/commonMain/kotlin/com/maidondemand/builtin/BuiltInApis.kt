package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.BookingChangesApi
import com.maidondemand.core.changes.ChangeTimes
import com.maidondemand.core.changes.LiveVisit
import com.maidondemand.core.changes.RecoveryChoice
import com.maidondemand.core.changes.RescheduleQuote
import com.maidondemand.core.changes.VisitTracking
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.store.BookingRatings
import com.maidondemand.core.store.Bootstrap
import com.maidondemand.core.store.CartBookingRequest
import com.maidondemand.core.store.CartQuote
import com.maidondemand.core.store.CartRequest
import com.maidondemand.core.store.CartSlots
import com.maidondemand.core.store.Catalogue
import com.maidondemand.core.store.CouponOffer
import com.maidondemand.core.store.FavouritePro
import com.maidondemand.core.store.GiftCard
import com.maidondemand.core.store.GiftCards
import com.maidondemand.core.store.HomeContent
import com.maidondemand.core.store.PassInfo
import com.maidondemand.core.store.PendingRating
import com.maidondemand.core.store.PlaceQuery
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.store.ResolvedPlace
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.support.BookingSupport
import com.maidondemand.core.support.HelpTopic
import com.maidondemand.core.support.MySupport
import com.maidondemand.core.support.ReportDraft
import com.maidondemand.core.support.SupportApi
import com.maidondemand.core.support.SupportCase

// The built-in backend's clients: what are HTTP clients against the server, here calls through the Wire to the
// built-in server's parts. Each call is one request: it waits, fails or is lost as the developer menu says.

/** The shop and the account, as the server's /store and /me endpoints. */
internal class BuiltInStoreApi(
    private val shop: Shop,
    private val account: Account,
    private val wire: Wire,
) : StoreApi, RelationshipApi {
    override suspend fun bootstrap(): Bootstrap = wire.send { shop.bootstrap() }
    override suspend fun catalogue(cityId: String): Catalogue = wire.send { shop.catalogue(cityId) }
    override suspend fun home(cityId: String, addressId: String?): HomeContent = wire.send { shop.home(cityId, addressId) }
    override suspend fun resolvePlace(query: PlaceQuery): ResolvedPlace = wire.send { shop.resolvePlace(query) }
    override suspend fun quote(request: CartRequest): CartQuote = wire.send { shop.quote(request) }
    override suspend fun slots(request: CartRequest): CartSlots = wire.send { shop.slots(request) }
    override suspend fun book(request: CartBookingRequest, idempotencyKey: String): Booking = wire.send { shop.book(request, idempotencyKey) }
    override suspend fun coupons(): List<CouponOffer> = wire.send { shop.coupons() }
    override suspend fun pass(): PassInfo = wire.send { shop.pass() }
    override suspend fun buyPass(method: PaymentMethod, idempotencyKey: String): PassInfo = wire.send { shop.buyPass(method, idempotencyKey) }

    /** A photo the server would serve at [path] ("/media/x.jpg"), from the photos built into the app. */
    override fun imageUrl(path: String?): String? = path?.let(ServerContent::imageUri)

    override suspend fun deletionCheck(): DeletionCheck = wire.send { account.deletionCheck() }
    override suspend fun deleteAccount() = wire.send { account.deleteAccount() }
    override suspend fun giftCards(): GiftCards = wire.send { account.giftCards() }
    override suspend fun buyGiftCard(amount: Int, method: PaymentMethod, idempotencyKey: String): GiftCard =
        wire.send { account.buyGiftCard(amount, method, idempotencyKey) }
    override suspend fun redeemGiftCard(code: String): Wallet = wire.send { account.redeemGiftCard(code) }
    override suspend fun bookingRatings(bookingId: String): BookingRatings = wire.send { account.bookingRatings(bookingId) }
    override suspend fun pendingRatings(): List<PendingRating> = wire.send { account.pendingRatings() }
    override suspend fun rateVisit(bookingId: String, occurrenceId: String, stars: Int, tags: List<String>, comment: String) =
        wire.send { account.rateVisit(bookingId, occurrenceId, stars, tags, comment) }
    override suspend fun favourites(): List<FavouritePro> = wire.send { account.favourites() }
    override suspend fun setFavourite(maidId: String, favourite: Boolean): List<FavouritePro> = wire.send { account.setFavourite(maidId, favourite) }
}

/** Help and reports, as the server's /support endpoints. */
internal class BuiltInSupportApi(private val desk: SupportDesk, private val wire: Wire) : SupportApi {
    override suspend fun help(): List<HelpTopic> = wire.send { desk.help() }
    override suspend fun mine(): MySupport = wire.send { desk.mine() }
    override suspend fun forBooking(bookingId: String): BookingSupport = wire.send { desk.forBooking(bookingId) }
    override suspend fun report(bookingId: String, draft: ReportDraft, idempotencyKey: String): SupportCase =
        wire.send { desk.report(bookingId, draft, idempotencyKey) }
}

/**
 * A booking after it is made, as the server's /bookings/{id}/changes and tracking. Moving a visit, more time and the
 * choice after an unserved visit are the server's alone: each is refused with a sentence that says so.
 */
internal class BuiltInBookingChanges(private val visits: VisitClock, private val wire: Wire) : BookingChangesApi {
    override suspend fun changes(bookingId: String): BookingChanges = wire.send { visits.changes(bookingId) }

    override suspend fun rescheduleTimes(bookingId: String, visitId: String): ChangeTimes = refuse("start", VisitClock.MOVE_NEEDS_SERVER)
    override suspend fun rescheduleQuote(bookingId: String, visitId: String, start: String): RescheduleQuote =
        refuse("start", VisitClock.MOVE_NEEDS_SERVER)
    override suspend fun reschedule(bookingId: String, visitId: String, start: String, method: PaymentMethod?, key: String): Booking =
        refuse("start", VisitClock.MOVE_NEEDS_SERVER)
    override suspend fun requestExtension(bookingId: String, visitId: String, minutes: Int, method: PaymentMethod, key: String): BookingChanges =
        refuse("minutes", VisitClock.MORE_TIME_NEEDS_SERVER)
    override suspend fun recoveryTimes(bookingId: String): ChangeTimes = refuse("choice", VisitClock.NOTHING_TO_CHOOSE)
    override suspend fun chooseRecovery(bookingId: String, choice: RecoveryChoice, start: String?): BookingChanges =
        refuse("choice", VisitClock.NOTHING_TO_CHOOSE)

    override suspend fun liveVisit(): LiveVisit? = wire.send { visits.liveVisit() }
    override suspend fun tracking(bookingId: String, visitId: String?): VisitTracking = wire.send { visits.tracking(bookingId) }

    /** Answers as the server would: after the wait, with the sentence. */
    private suspend fun refuse(field: String, sentence: String): Nothing = wire.send { throw ApiError.Invalid(field, sentence) }
}
