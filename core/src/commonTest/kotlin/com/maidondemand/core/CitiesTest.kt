package com.maidondemand.core

import com.maidondemand.core.api.ApiError
import com.maidondemand.core.model.Address
import com.maidondemand.core.model.AddressLabel
import com.maidondemand.core.model.Cities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class CitiesTest {
    @Test
    fun `a city is found by name or alias - case and punctuation ignored`() {
        assertEquals("bengaluru", Cities.match(name = "Bangalore")?.id)
        assertEquals("mumbai", Cities.match(name = "navi-mumbai")?.id)
        assertEquals("gurugram", Cities.match(name = " GURGAON ")?.id)
        assertEquals("delhi", Cities.match(name = "New Delhi")?.id)
    }

    @Test
    fun `then by pincode prefix - then the nearest centre within 40 km`() {
        assertEquals("hyderabad", Cities.match(name = "Gachibowli", pincode = "500032")?.id)
        assertEquals("chennai", Cities.match(lat = 13.0, lng = 80.25)?.id) // Adyar
        assertNull(Cities.match(lat = 14.4, lng = 77.6)) // between cities, far from every centre
        assertNull(Cities.match(name = "Shimla", pincode = "171001"))
    }

    @Test
    fun `there are 30 cities with unique ids and prefixes`() {
        assertEquals(30, Cities.all.size)
        assertEquals(30, Cities.all.map { it.id }.toSet().size)
        val prefixes = Cities.all.flatMap { it.pincodePrefixes }
        assertEquals(prefixes.size, prefixes.toSet().size)
    }

    @Test
    fun `an address needs a house - area - pincode and a known city`() {
        val ok = Address(house = "Flat 2", street = "Test Road", area = "Indiranagar", cityId = "bengaluru", pincode = "560038")
        assertNull(ok.problem())
        assertEquals("Flat 2, Test Road, Indiranagar, Bengaluru 560038", ok.line())
        assertEquals("Add the flat or house number.", ok.copy(house = " ").problem())
        assertEquals("Enter the 6-digit pincode.", ok.copy(pincode = "56003").problem())
        assertEquals("Enter the 6-digit pincode.", ok.copy(pincode = "060038").problem())
        assertEquals("Pick the city.", ok.copy(cityId = "atlantis").problem())
    }

    @Test
    fun `the built-in server lists cities - keeps addresses and a waitlist`() = runTest {
        val server = TestBackend(TestClock()).server
        val cities = server.cities()
        assertEquals(30, cities.size)
        assertTrue(cities.first { it.city.id == "mumbai" }.served)
        assertTrue(!cities.first { it.city.id == "jaipur" }.served)
        assertEquals(9, cities.first { it.city.id == "bengaluru" }.professionals)

        val home = server.saveAddress(CUSTOMER, Address(house = "Flat 2", area = "Indiranagar", cityId = "bengaluru", pincode = "560038"))
        assertTrue(home.id.isNotBlank())
        val work = server.saveAddress(CUSTOMER, home.copy(id = "", label = AddressLabel.WORK, house = "Desk 4"))
        assertEquals(listOf(work.id, home.id), server.addresses(CUSTOMER).map { it.id })
        assertTrue(server.addresses("someone-else").isEmpty())
        server.saveAddress(CUSTOMER, home.copy(house = "Flat 3"))
        assertEquals("Flat 3", server.addresses(CUSTOMER).first().house)
        server.deleteAddress(CUSTOMER, work.id)
        assertEquals(listOf(home.id), server.addresses(CUSTOMER).map { it.id })
        assertFailsWith<ApiError.NotFound> { server.deleteAddress(CUSTOMER, work.id) }
        assertFailsWith<ApiError.Invalid> { server.saveAddress(CUSTOMER, home.copy(id = "", pincode = "12")) }

        server.joinWaitlist("jaipur", "302001", "9000000001")
        server.joinWaitlist("jaipur", "302001", "9000000001") // the same again is fine
        assertFailsWith<ApiError.Invalid> { server.joinWaitlist(null, "abc", null) }
    }
}
