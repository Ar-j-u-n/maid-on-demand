package com.maidondemand.app

import androidx.lifecycle.SavedStateHandle
import com.maidondemand.app.feature.account.AccountDeletionViewModel
import com.maidondemand.app.feature.cart.CartViewModel
import com.maidondemand.app.feature.money.GiftCardsViewModel
import com.maidondemand.app.feature.place.PlaceViewModel
import com.maidondemand.app.feature.rating.FavouritesViewModel
import com.maidondemand.app.feature.rating.RatingViewModel
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.checkout.CheckoutStep
import com.maidondemand.core.location.PlaceFinder
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.model.PaymentMethod
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.WalletTerms
import com.maidondemand.core.store.BookingRatings
import com.maidondemand.core.store.CartItem
import com.maidondemand.core.store.FavouritePro
import com.maidondemand.core.store.GiftCard
import com.maidondemand.core.store.GiftCardTerms
import com.maidondemand.core.store.GiftCards
import com.maidondemand.core.store.LatLng
import com.maidondemand.core.store.PendingRating
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.store.VisitRating
import com.maidondemand.core.util.RandomIdGenerator
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** A stand-in for the server's account, gift card, rating and favourite endpoints. It records what it was asked. */
class FakeRelationshipApi : RelationshipApi {
    var check = DeletionCheck(allowed = true, blockers = emptyList(), removed = listOf("Your saved addresses"), kept = listOf("Your bills"))
    var deleted = 0
    val purchases = mutableListOf<Triple<Int, PaymentMethod, String>>()
    /** The next purchase gets no answer (but the server keeps it, like a lost response). */
    var dropNextAnswer = false
    val redeemed = mutableListOf<String>()
    val ratings = mutableListOf<Triple<String, Int, List<String>>>()
    var favouriteList = listOf<FavouritePro>()
    var favouriteFails: ApiError? = null
    val tags = listOf("On time", "Thorough", "Friendly")

    override suspend fun deletionCheck() = check

    override suspend fun deleteAccount() {
        if (!check.allowed) throw ApiError.Invalid("confirm", check.blockers.first())
        deleted++
    }

    private val cards = mutableMapOf<String, GiftCard>()

    override suspend fun giftCards() = GiftCards(GiftCardTerms(listOf(250, 500, 1000, 2000), 365), cards.values.toList())

    override suspend fun buyGiftCard(amount: Int, method: PaymentMethod, idempotencyKey: String): GiftCard {
        val card = cards.getOrPut(idempotencyKey) {
            purchases += Triple(amount, method, idempotencyKey)
            GiftCard("gc-${cards.size + 1}", "ABCD-2345-EFG${cards.size + 1}", amount)
        }
        if (dropNextAnswer) {
            dropNextAnswer = false
            throw ApiError.Timeout()
        }
        return card
    }

    override suspend fun redeemGiftCard(code: String): Wallet {
        if (code != "ABCD2345EFGH") throw ApiError.Invalid("code", "We don't know this code. Check it and try again.")
        redeemed += code
        return Wallet(50_000, 0, 0, null, emptyList(), WalletTerms(emptyList(), 100, 10_000, 0, 0, 0, 0, 0, 0))
    }

    override suspend fun bookingRatings(bookingId: String) = BookingRatings(
        bookingId, "pro-asha", "Asha Rao", tags,
        listOf(VisitRating("occ-1", canRate = ratings.none { it.first == "occ-1" }, stars = ratings.firstOrNull { it.first == "occ-1" }?.second)),
    )

    override suspend fun pendingRatings(): List<PendingRating> =
        if (ratings.isEmpty()) listOf(PendingRating("bk-1", "occ-1", "pro-asha", "Asha Rao", "Cleaning")) else emptyList()

    override suspend fun rateVisit(bookingId: String, occurrenceId: String, stars: Int, tags: List<String>, comment: String) {
        if (ratings.any { it.first == occurrenceId }) throw ApiError.Invalid("rating", "You've already rated this visit")
        ratings += Triple(occurrenceId, stars, tags)
    }

    override suspend fun favourites() = favouriteList

    override suspend fun setFavourite(maidId: String, favourite: Boolean): List<FavouritePro> {
        favouriteFails?.let { throw it }
        favouriteList = if (favourite) {
            favouriteList + FavouritePro(maidId, "Asha Rao", lastItems = listOf(CartItem("utensils", 30)))
        } else {
            favouriteList.filterNot { it.maidId == maidId }
        }
        return favouriteList
    }
}

class RelationshipFlowsTest : ViewModelTest() {
    private val ids = RandomIdGenerator(Random(3))

    // ---- Deleting the account ----

    @Test
    fun `deleting the account needs DELETE typed - deletes once - and signs out`() = runTest {
        val api = FakeRelationshipApi()
        var signedOut = 0
        val vm = AccountDeletionViewModel(api) { signedOut++ }
        vm.open()
        advanceUntilIdle()
        assertEquals(listOf("Your saved addresses"), vm.state.value.check.valueOrNull?.removed)

        vm.setTyped("delete")
        vm.delete() // not the word: nothing happens
        advanceUntilIdle()
        assertEquals(0, api.deleted)

        vm.setTyped("DELETE")
        vm.delete()
        vm.delete() // a double tap is ignored
        advanceUntilIdle()
        assertEquals(1, api.deleted)
        assertEquals(1, signedOut)
        assertTrue(vm.state.value.deleted)
    }

    @Test
    fun `money or a Pass left blocks deleting - and says what to do`() = runTest {
        val api = FakeRelationshipApi()
        api.check = DeletionCheck(false, listOf("Use your ₹500 of Money first, or ask support to pay it back to you"), emptyList(), emptyList())
        var signedOut = 0
        val vm = AccountDeletionViewModel(api) { signedOut++ }
        vm.open()
        advanceUntilIdle()
        vm.setTyped("DELETE")
        assertFalse(vm.state.value.canDelete)
        vm.delete()
        advanceUntilIdle()
        assertEquals(0, api.deleted)
        assertEquals(0, signedOut)
    }

    // ---- Gift cards ----

    @Test
    fun `buying a gift card twice in a row pays once and shows its code`() = runTest {
        val api = FakeRelationshipApi()
        val vm = GiftCardsViewModel(api, ids, SavedStateHandle())
        advanceUntilIdle()
        vm.openBuy()
        assertEquals(250, vm.state.value.buy.amount) // the first value on sale
        vm.chooseAmount(500)
        vm.chooseMethod(PaymentMethod.CARD)
        vm.pay()
        vm.pay()
        advanceUntilIdle()
        assertEquals(listOf(500 to PaymentMethod.CARD), api.purchases.map { it.first to it.second })
        assertEquals("ABCD-2345-EFG1", vm.state.value.buy.bought?.code)
        assertEquals(1, vm.state.value.cards.valueOrNull?.cards?.size)
    }

    @Test
    fun `a gift card whose answer never came is paid for again with the same key`() = runTest {
        val api = FakeRelationshipApi()
        val saved = SavedStateHandle()
        val vm = GiftCardsViewModel(api, ids, saved)
        advanceUntilIdle()
        vm.openBuy()
        api.dropNextAnswer = true
        vm.pay()
        advanceUntilIdle()
        assertTrue(vm.state.value.buy.uncertain)
        assertNull(vm.state.value.buy.bought)

        // The app is killed and comes back: the saved attempt is resent with its key, not a new one.
        val again = GiftCardsViewModel(api, ids, saved)
        advanceUntilIdle()
        assertEquals(1, api.purchases.size)
        assertNotNull(again.state.value.buy.bought)
    }

    @Test
    fun `redeeming a code tells Money to reload - and a wrong code says so`() = runTest {
        val api = FakeRelationshipApi()
        val vm = GiftCardsViewModel(api, ids, SavedStateHandle())
        advanceUntilIdle()
        vm.openRedeem()
        vm.onCodeChange("zzzz-zzzz-zzzz")
        vm.redeem()
        advanceUntilIdle()
        assertEquals("We don't know this code. Check it and try again.", vm.state.value.redeem.error)
        assertEquals(0, vm.state.value.redemptions)

        vm.onCodeChange("abcd-2345-efgh") // pasted as printed
        assertEquals("ABCD2345EFGH", vm.state.value.redeem.code)
        vm.redeem()
        vm.redeem()
        advanceUntilIdle()
        assertEquals(listOf("ABCD2345EFGH"), api.redeemed)
        assertTrue(vm.state.value.redeem.added)
        assertEquals(1, vm.state.value.redemptions)
    }

    // ---- Ratings ----

    @Test
    fun `rating a visit on the booking needs stars and sends tags in the server's order`() = runTest {
        val api = FakeRelationshipApi()
        val vm = RatingViewModel(api, "bk-1")
        advanceUntilIdle()
        val visit = assertNotNull(vm.state.value.booking?.valueOrNull).visits.single()
        vm.rate(visit)
        vm.send() // no stars yet
        advanceUntilIdle()
        assertTrue(api.ratings.isEmpty())

        vm.setStars(5)
        vm.toggleTag("Friendly")
        vm.toggleTag("On time")
        vm.setComment("Lovely")
        vm.send()
        vm.send()
        advanceUntilIdle()
        assertEquals(listOf(Triple("occ-1", 5, listOf("On time", "Friendly"))), api.ratings)
        assertTrue(vm.state.value.thanked)
        assertNull(vm.state.value.draft)
        assertEquals(5, vm.state.value.booking?.valueOrNull?.visits?.single()?.stars)
    }

    @Test
    fun `home asks to rate the latest visit - with the booking's tags - and stops once rated`() = runTest {
        val api = FakeRelationshipApi()
        val vm = RatingViewModel(api)
        advanceUntilIdle()
        val pending = vm.state.value.pending.single()
        vm.rate(pending)
        advanceUntilIdle()
        assertEquals(api.tags, vm.state.value.draft?.tagOptions)
        vm.setStars(4)
        vm.send()
        advanceUntilIdle()
        assertTrue(vm.state.value.pending.isEmpty())
    }

    // ---- Favourites and the preferred professional ----

    @Test
    fun `keeping a professional lists them - and a refusal is shown`() = runTest {
        val api = FakeRelationshipApi()
        val vm = FavouritesViewModel(api)
        advanceUntilIdle()
        vm.set("pro-asha", true)
        advanceUntilIdle()
        assertTrue(vm.state.value.isFavourite("pro-asha"))

        api.favouriteFails = ApiError.Invalid("favourite", "You can keep up to 20 favourites.")
        vm.set("pro-ravi", true)
        advanceUntilIdle()
        assertEquals("You can keep up to 20 favourites.", vm.state.value.error)
        assertNull(vm.state.value.changing)
    }

    @Test
    fun `booking them again asks the server for that professional on the quote and the booking`() = runTest {
        val app = testApp()
        signedInWithAddress(app)
        app.graph.storefront.refreshCatalogue("chennai")
        val vm = CartViewModel(
            app.graph.cart, app.graph.storefront, app.graph.storeApi, app.graph.place, app.graph.bookings, app.graph.ids, app.graph.connectivity,
        )
        vm.replaceWith(listOf(CartItem("utensils", 30)))
        vm.preferProfessional("pro-asha")
        vm.loadSlots()
        advanceUntilIdle()
        assertEquals("pro-asha", app.store.quotes.last().preferredMaidId)
        val slot = assertNotNull(vm.state.value.slots?.valueOrNull).days.single().periods.single().slots.single()
        vm.chooseSlot(slot, "Tomorrow")
        advanceUntilIdle()
        vm.pay()
        advanceUntilIdle()
        assertEquals(CheckoutStep.CONFIRMED, vm.state.value.checkout.step)
        assertEquals("pro-asha", app.store.booked.single().first.preferredMaidId)

        // A fresh cart asks for nobody in particular.
        vm.finished()
        vm.replaceWith(listOf(CartItem("utensils", 30)))
        advanceUntilIdle()
        assertNull(app.store.quotes.last().preferredMaidId)
    }

    private suspend fun TestScope.signedInWithAddress(app: TestApp) {
        app.graph.session.signInForTest(MOBILE)
        val vm = PlaceViewModel(app.graph.places, app.graph.place, PlaceFinder.Unavailable, app.graph.storeApi) { LatLng(12.97, 77.59) }
        vm.openMap()
        vm.pinMoved(12.93, 80.13)
        advanceUntilIdle()
        vm.confirmPin()
        vm.editDraft("house") { it.copy(house = "Flat 3") }
        vm.save()
        advanceUntilIdle()
    }
}
