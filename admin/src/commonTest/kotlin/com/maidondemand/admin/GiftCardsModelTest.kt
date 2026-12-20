package com.maidondemand.admin

import com.maidondemand.core.admin.AdminGiftCard
import com.maidondemand.core.admin.AdminRelationshipApi
import com.maidondemand.core.admin.HouseholdRatingLine
import com.maidondemand.core.admin.HouseholdRatings
import com.maidondemand.design.components.Tone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** The read-only gift card list and a household's ratings, as the portal shows them. */
@OptIn(ExperimentalCoroutinesApi::class)
class GiftCardsModelTest {
    private val api = object : AdminRelationshipApi {
        override suspend fun giftCards() = listOf(card("UNUSED"), card("USED"))
        override suspend fun householdRatings(accountId: String) =
            HouseholdRatings(4.5, 2, listOf(HouseholdRatingLine("bk-1", "Asha Rao", 5, "Kind", FakeAdminApi.NOW)))
    }

    private fun card(state: String) = AdminGiftCard(
        "gc-$state", "EFGH", 500, "acc-1", "Priya", FakeAdminApi.NOW, null, state,
        if (state == "USED") "acc-2" else null, null, if (state == "USED") FakeAdminApi.NOW else null,
    )

    @Test
    fun giftCardsAreListedWithTheirStateAndWhoUsedThem() = runTest {
        val model = GiftCardsModel(api, this)
        model.refresh(); advanceUntilIdle()
        val cards = model.data.value.valueOrNull!!
        assertEquals(2, cards.size)
        assertEquals(Tone.Positive, GiftCardText.state(cards[0]).tone)
        assertEquals("–", GiftCardText.redeemed(cards[0]).text)
        assertEquals("acc-2", GiftCardText.redeemed(cards[1]).text) // no name: the account
    }

    @Test
    fun aHouseholdsAverageIsSaidInWords() = runTest {
        val model = HouseholdRatingsModel(api, this, "acc-1")
        model.refresh(); advanceUntilIdle()
        val ratings = model.data.value.valueOrNull!!
        assertEquals("4.5 from 2 ratings", GiftCardText.average(ratings))
        assertEquals("No ratings yet", GiftCardText.average(HouseholdRatings(null, 0, emptyList())))
        assertEquals("4.0 from 1 rating", GiftCardText.average(HouseholdRatings(4.0, 1, emptyList())))
    }
}
