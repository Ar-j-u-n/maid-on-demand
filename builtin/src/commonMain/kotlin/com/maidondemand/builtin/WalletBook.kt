package com.maidondemand.builtin

import com.maidondemand.core.model.BonusExpiry
import com.maidondemand.core.model.Wallet
import com.maidondemand.core.model.WalletEntry
import com.maidondemand.core.model.WalletTerms
import kotlin.time.Instant

/**
 * Works out a balance from its entries, the way the server's `Wallet.of` does: each bonus credit is a lot with its
 * own expiry; spending takes from the lot that expires first; what is left in a lot when it expires is lost.
 * Within one instant, money in is counted before money out.
 */
object WalletBook {

    fun balance(entries: List<WalletEntry>, now: Instant, terms: WalletTerms): Wallet {
        val ordered = entries.sortedWith(compareBy<WalletEntry>({ it.at }, { if (it.amountPaise > 0) 0 else 1 }, { it.id }))
        var cash = 0L
        var expired = 0L
        val lots = mutableListOf<Lot>()
        for (entry in ordered) {
            expired += expire(lots, entry.at)
            when {
                !entry.bonus -> cash += entry.amountPaise
                entry.amountPaise > 0 -> lots += Lot(entry.amountPaise, entry.expiresAt ?: Instant.DISTANT_FUTURE)
                else -> spend(lots, -entry.amountPaise)
            }
        }
        expired += expire(lots, now)
        val next = lots.filter { it.left > 0 && it.expiresAt != Instant.DISTANT_FUTURE }.minByOrNull { it.expiresAt }
            ?.let { first -> BonusExpiry(lots.filter { it.expiresAt == first.expiresAt }.sumOf { it.left }, first.expiresAt) }
        return Wallet(
            cashPaise = cash,
            bonusPaise = lots.sumOf { it.left },
            expiredPaise = expired,
            nextExpiry = next,
            entries = ordered.reversed(),
            terms = terms,
        )
    }

    private class Lot(var left: Long, val expiresAt: Instant)

    private fun spend(lots: MutableList<Lot>, paise: Long) {
        var left = paise
        for (lot in lots.sortedBy { it.expiresAt }) {
            if (left <= 0) break
            val taken = minOf(lot.left, left)
            lot.left -= taken
            left -= taken
        }
    }

    private fun expire(lots: List<Lot>, at: Instant): Long {
        var lost = 0L
        for (lot in lots) {
            if (lot.expiresAt <= at && lot.left > 0) {
                lost += lot.left
                lot.left = 0
            }
        }
        return lost
    }
}
