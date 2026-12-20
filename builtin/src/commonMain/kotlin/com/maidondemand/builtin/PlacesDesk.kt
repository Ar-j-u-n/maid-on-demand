package com.maidondemand.builtin

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.Cities
import com.maidondemand.core.util.IdGenerator

/**
 * The customer's saved addresses (at most [MaidApi.MAX_ADDRESSES], newest first, checked by [Address.problem]) and the
 * waitlist of people asking us to open where we don't work yet.
 *
 * Not locked itself: [BuiltInServer] calls it with its lock held.
 */
internal class PlacesDesk(private val records: ServerRecords, private val ids: IdGenerator) {
    private val state get() = records.state

    fun addresses(customerId: String): List<Address> = state.addresses[customerId].orEmpty()

    /** Adds the address (blank id) or replaces the customer's own one; answers with it as saved. */
    fun saveAddress(customerId: String, address: Address): Address {
        val clean = address.copy(
            house = address.house.trim(), street = address.street.trim(), area = address.area.trim(),
            landmark = address.landmark.trim(), pincode = address.pincode.trim(), cityId = address.cityId.trim().lowercase(),
        )
        clean.problem()?.let { throw ApiError.Invalid("address", it) }
        val mine = state.addresses[customerId].orEmpty()
        val saved = if (clean.id.isBlank()) {
            if (mine.size >= MaidApi.MAX_ADDRESSES) throw ApiError.Invalid("address", "You can save up to ${MaidApi.MAX_ADDRESSES} addresses. Remove one first.")
            clean.copy(id = "adr-" + ids.idempotencyKey().take(8))
        } else {
            if (mine.none { it.id == clean.id }) throw ApiError.NotFound("Address")
            clean
        }
        records.save(state.copy(addresses = state.addresses + (customerId to listOf(saved) + mine.filter { it.id != saved.id })))
        return saved
    }

    fun deleteAddress(customerId: String, addressId: String) {
        val mine = state.addresses[customerId].orEmpty()
        if (mine.none { it.id == addressId }) throw ApiError.NotFound("Address")
        records.save(state.copy(addresses = state.addresses + (customerId to mine.filter { it.id != addressId })))
    }

    /** Counts each city, pincode and number once. */
    fun joinWaitlist(cityId: String?, pincode: String, mobile: String?) {
        if (!Cities.isPincode(pincode.trim())) throw ApiError.Invalid("pincode", "Enter the 6-digit pincode.")
        val entry = "${cityId.orEmpty()}|${pincode.trim()}|${mobile.orEmpty()}"
        if (entry !in state.waitlist) records.save(state.copy(waitlist = state.waitlist + entry))
    }
}
