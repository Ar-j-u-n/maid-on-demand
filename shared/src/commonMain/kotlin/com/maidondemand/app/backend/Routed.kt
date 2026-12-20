package com.maidondemand.app.backend

import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.api.CreateBookingRequest
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.api.PayRequest
import com.maidondemand.core.api.PaymentResult
import com.maidondemand.core.api.PriceQuote
import com.maidondemand.core.api.ProfessionalDetail
import com.maidondemand.core.api.QuoteRequest
import com.maidondemand.core.api.SearchQuery
import com.maidondemand.core.api.SearchResult
import com.maidondemand.core.api.Session
import com.maidondemand.core.changes.BookingChanges
import com.maidondemand.core.changes.BookingChangesApi
import com.maidondemand.core.changes.ChangeTimes
import com.maidondemand.core.changes.LiveVisit
import com.maidondemand.core.changes.RecoveryChoice
import com.maidondemand.core.changes.RescheduleQuote
import com.maidondemand.core.changes.VisitTracking
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.CityStatus
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.ReferralStatus
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.release.AppRelease
import com.maidondemand.core.release.InstalledApp
import com.maidondemand.core.release.ReleaseApi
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
import kotlinx.datetime.LocalDate

// Each backend interface, answered by whichever backend the developer menu has chosen at the moment of the call.
// The repositories and screens hold one of these for the app's lifetime, so switching backend needs no restart.
// Plain forwarding, one line a method: a new method on an interface fails to compile here until it is added.

/** [MaidApi] on the backend [pick] gives now. */
internal class RoutedMaidApi(private val pick: () -> MaidApi) : MaidApi {
    override suspend fun requestCode(mobile: String): CodeChallenge = pick().requestCode(mobile)
    override suspend fun verifyCode(challenge: CodeChallenge, code: String): Session = pick().verifyCode(challenge, code)
    override suspend fun signOut(session: Session) = pick().signOut(session)
    override suspend fun search(query: SearchQuery): List<SearchResult> = pick().search(query)
    override suspend fun professional(id: String, service: ServiceType, date: LocalDate): ProfessionalDetail =
        pick().professional(id, service, date)
    override suspend fun quote(request: QuoteRequest): PriceQuote = pick().quote(request)
    override suspend fun refundPreview(customerId: String, bookingId: String): Long = pick().refundPreview(customerId, bookingId)
    override suspend fun createBooking(request: CreateBookingRequest, idempotencyKey: String): Booking =
        pick().createBooking(request, idempotencyKey)
    override suspend fun pay(request: PayRequest, idempotencyKey: String): PaymentResult = pick().pay(request, idempotencyKey)
    override suspend fun booking(customerId: String, bookingId: String): Booking = pick().booking(customerId, bookingId)
    override suspend fun bookings(customerId: String): List<Booking> = pick().bookings(customerId)
    override suspend fun cancel(customerId: String, bookingId: String, idempotencyKey: String, refundTo: RefundTo): Booking =
        pick().cancel(customerId, bookingId, idempotencyKey, refundTo)
    override suspend fun wallet(customerId: String): Wallet = pick().wallet(customerId)
    override suspend fun topUp(customerId: String, amount: Int, method: PaymentMethod, idempotencyKey: String): Wallet =
        pick().topUp(customerId, amount, method, idempotencyKey)
    override suspend fun referral(customerId: String): ReferralStatus = pick().referral(customerId)
    override suspend fun useReferralCode(customerId: String, code: String): Wallet = pick().useReferralCode(customerId, code)
    override suspend fun cities(): List<CityStatus> = pick().cities()
    override suspend fun addresses(customerId: String): List<Address> = pick().addresses(customerId)
    override suspend fun saveAddress(customerId: String, address: Address): Address = pick().saveAddress(customerId, address)
    override suspend fun deleteAddress(customerId: String, addressId: String) = pick().deleteAddress(customerId, addressId)
    override suspend fun joinWaitlist(cityId: String?, pincode: String, mobile: String?) = pick().joinWaitlist(cityId, pincode, mobile)
}

/** [StoreApi] on the backend [pick] gives now. */
internal class RoutedStoreApi(private val pick: () -> StoreApi) : StoreApi {
    override suspend fun bootstrap(): Bootstrap = pick().bootstrap()
    override suspend fun catalogue(cityId: String): Catalogue = pick().catalogue(cityId)
    override suspend fun home(cityId: String, addressId: String?): HomeContent = pick().home(cityId, addressId)
    override suspend fun resolvePlace(query: PlaceQuery): ResolvedPlace = pick().resolvePlace(query)
    override suspend fun quote(request: CartRequest): CartQuote = pick().quote(request)
    override suspend fun slots(request: CartRequest): CartSlots = pick().slots(request)
    override suspend fun book(request: CartBookingRequest, idempotencyKey: String): Booking = pick().book(request, idempotencyKey)
    override suspend fun coupons(): List<CouponOffer> = pick().coupons()
    override suspend fun pass(): PassInfo = pick().pass()
    override suspend fun buyPass(method: PaymentMethod, idempotencyKey: String): PassInfo = pick().buyPass(method, idempotencyKey)
    override fun imageUrl(path: String?): String? = pick().imageUrl(path)
}

/** [RelationshipApi] on the backend [pick] gives now. */
internal class RoutedRelationshipApi(private val pick: () -> RelationshipApi) : RelationshipApi {
    override suspend fun deletionCheck(): DeletionCheck = pick().deletionCheck()
    override suspend fun deleteAccount() = pick().deleteAccount()
    override suspend fun giftCards(): GiftCards = pick().giftCards()
    override suspend fun buyGiftCard(amount: Int, method: PaymentMethod, idempotencyKey: String): GiftCard =
        pick().buyGiftCard(amount, method, idempotencyKey)
    override suspend fun redeemGiftCard(code: String): Wallet = pick().redeemGiftCard(code)
    override suspend fun bookingRatings(bookingId: String): BookingRatings = pick().bookingRatings(bookingId)
    override suspend fun pendingRatings(): List<PendingRating> = pick().pendingRatings()
    override suspend fun rateVisit(bookingId: String, occurrenceId: String, stars: Int, tags: List<String>, comment: String) =
        pick().rateVisit(bookingId, occurrenceId, stars, tags, comment)
    override suspend fun favourites(): List<FavouritePro> = pick().favourites()
    override suspend fun setFavourite(maidId: String, favourite: Boolean): List<FavouritePro> = pick().setFavourite(maidId, favourite)
}

/** [SupportApi] on the backend [pick] gives now. */
internal class RoutedSupportApi(private val pick: () -> SupportApi) : SupportApi {
    override suspend fun help(): List<HelpTopic> = pick().help()
    override suspend fun mine(): MySupport = pick().mine()
    override suspend fun forBooking(bookingId: String): BookingSupport = pick().forBooking(bookingId)
    override suspend fun report(bookingId: String, draft: ReportDraft, idempotencyKey: String): SupportCase =
        pick().report(bookingId, draft, idempotencyKey)
}

/** [BookingChangesApi] on the backend [pick] gives now. */
internal class RoutedBookingChanges(private val pick: () -> BookingChangesApi) : BookingChangesApi {
    override suspend fun changes(bookingId: String): BookingChanges = pick().changes(bookingId)
    override suspend fun rescheduleTimes(bookingId: String, visitId: String): ChangeTimes = pick().rescheduleTimes(bookingId, visitId)
    override suspend fun rescheduleQuote(bookingId: String, visitId: String, start: String): RescheduleQuote =
        pick().rescheduleQuote(bookingId, visitId, start)
    override suspend fun reschedule(bookingId: String, visitId: String, start: String, method: PaymentMethod?, key: String): Booking =
        pick().reschedule(bookingId, visitId, start, method, key)
    override suspend fun requestExtension(bookingId: String, visitId: String, minutes: Int, method: PaymentMethod, key: String): BookingChanges =
        pick().requestExtension(bookingId, visitId, minutes, method, key)
    override suspend fun recoveryTimes(bookingId: String): ChangeTimes = pick().recoveryTimes(bookingId)
    override suspend fun chooseRecovery(bookingId: String, choice: RecoveryChoice, start: String?): BookingChanges =
        pick().chooseRecovery(bookingId, choice, start)
    override suspend fun liveVisit(): LiveVisit? = pick().liveVisit()
    override suspend fun tracking(bookingId: String, visitId: String?): VisitTracking = pick().tracking(bookingId, visitId)
}

/** [ReleaseApi] on the backend [pick] gives now. */
internal class RoutedReleaseApi(private val pick: () -> ReleaseApi) : ReleaseApi {
    override suspend fun release(installed: InstalledApp): AppRelease = pick().release(installed)
}
