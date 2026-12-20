package com.maidondemand.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.maidondemand.core.admin.AdminGiftCard
import com.maidondemand.core.admin.AdminRelationshipApi
import com.maidondemand.core.admin.HouseholdRatings
import com.maidondemand.core.format.rupees
import com.maidondemand.design.components.BodyText
import com.maidondemand.design.components.DataTable
import com.maidondemand.design.components.InfoRow
import com.maidondemand.design.components.MessageState
import com.maidondemand.design.components.PageHeader
import com.maidondemand.design.components.SectionTitle
import com.maidondemand.design.components.SurfaceCard
import com.maidondemand.design.components.TableCell
import com.maidondemand.design.components.TableColumn
import com.maidondemand.design.components.Tone
import kotlinx.coroutines.CoroutineScope

/** Every gift card sold, newest first. Read-only. */
class GiftCardsModel(private val api: AdminRelationshipApi, scope: CoroutineScope) : PageModel<List<AdminGiftCard>>(scope) {
    override suspend fun fetch(): List<AdminGiftCard> = api.giftCards()
}

/** How professionals rated one household. */
class HouseholdRatingsModel(private val api: AdminRelationshipApi, scope: CoroutineScope, private val accountId: String) :
    PageModel<HouseholdRatings>(scope) {
    override suspend fun fetch(): HouseholdRatings = api.householdRatings(accountId)
}

internal object GiftCardText {
    fun state(card: AdminGiftCard): TableCell = when (card.state) {
        "UNUSED" -> TableCell("Not used", tone = Tone.Positive)
        "USED" -> TableCell("Used", tone = Tone.Neutral)
        else -> TableCell("Expired", tone = Tone.Warning)
    }

    /** Who added it to Money, and when; "–" until then. */
    fun redeemed(card: AdminGiftCard): TableCell =
        card.redeemedAt?.let { TableCell(card.redeemedByName ?: card.redeemedBy ?: "A customer", Labels.dateTime(it)) } ?: TableCell("–")

    /** "4.3 from 6 ratings", or that there are none yet. */
    fun average(r: HouseholdRatings): String =
        r.average?.let { "$it from ${r.count} rating" + if (r.count == 1) "" else "s" } ?: "No ratings yet"
}

/**
 * Gift cards: every one sold, its value, who bought it and who used it. Codes are secrets: the portal shows only
 * the last four characters, enough to match a support request.
 */
@Composable
internal fun GiftCardsPage(api: AdminRelationshipApi?) {
    val scope = rememberCoroutineScope()
    val model = remember { api?.let { GiftCardsModel(it, scope) } }
    LaunchedEffect(Unit) { model?.refresh() }
    PageHeader("Gift cards", subtitle = "Every card sold. Codes stay private: only their last four characters show here.") {
        model?.let { RefreshButton(it::refresh) }
    }
    PageBody {
        if (model == null) {
            MessageState("Not available", "This server doesn't list gift cards.")
            return@PageBody
        }
        val data by model.data.collectAsState()
        Loaded(data, model::refresh) { cards ->
            DataTable(
                columns = listOf(
                    TableColumn("Card", 1.2f),
                    TableColumn("Bought by", 1.6f),
                    TableColumn("Status", 1f),
                    TableColumn("Added to Money by", 1.6f),
                    TableColumn("Value", 0.8f, alignEnd = true),
                ),
                rows = cards.map { c ->
                    listOf(
                        TableCell("…${c.lastFour}", c.expiresAt?.let { "Until " + Labels.dateTime(it) }),
                        TableCell(c.buyerName ?: "A customer", c.purchasedAt?.let(Labels::dateTime)),
                        GiftCardText.state(c),
                        GiftCardText.redeemed(c),
                        TableCell(rupees(c.amount)),
                    )
                },
                empty = "No gift cards sold yet.",
            )
        }
    }
}

/** On a customer's page: professionals' ratings of the household. Only admins ever see these. */
@Composable
internal fun HouseholdRatingsCard(api: AdminRelationshipApi, accountId: String) {
    val scope = rememberCoroutineScope()
    val model = remember(accountId) { HouseholdRatingsModel(api, scope, accountId) }
    LaunchedEffect(accountId) { model.refresh() }
    val data by model.data.collectAsState()
    SurfaceCard {
        SectionTitle("Rated by professionals")
        Loaded(data, model::refresh) { r ->
            InfoRow("Average", GiftCardText.average(r))
            r.ratings.take(8).forEach { line ->
                InfoRow(
                    "${line.stars} of 5",
                    listOfNotNull(line.maidName, line.at?.let(Labels::dateTime)).joinToString(", "),
                )
                line.note?.takeIf { it.isNotBlank() }?.let { BodyText(it, small = true) }
            }
        }
    }
}
