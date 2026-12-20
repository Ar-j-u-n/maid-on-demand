package com.maidondemand.builtin

import com.maidondemand.core.release.ReleaseApi
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.api.Session
import com.maidondemand.core.changes.BookingChangesApi
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.storage.scoped
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.support.SupportApi
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.util.IdGenerator
import kotlinx.coroutines.flow.Flow

/**
 * The customer app's backend built into the app: everything the maid-booking server answers, answered on the device
 * by the same rules, words and photos (a snapshot of the server's content, refreshed at build time). Calls go through
 * the developer menu's simulated network, so latency, offline, 500s, lost answers, slot conflicts and declined
 * payments behave as the README's developer-menu table says.
 *
 * It keeps its bookings, Money and the rest in [store] (under "builtin."), so they survive the app being closed.
 * The professionals are [SeedData]'s: Bengaluru (Indiranagar, Koramangala, HSR Layout) and a few other cities.
 * Sign in with any mobile and [com.maidondemand.core.api.DEMO_SIGN_IN_CODE]; payments are simulated.
 *
 * Only the maid-booking server does weekly visits, the boost, moving a visit and more time for one: here the app
 * offers one visit, and the rest is refused with a sentence that says so.
 */
class BuiltInBackend(
    clock: AppClock,
    simulation: SimulationController,
    network: SimulatedNetwork,
    ids: IdGenerator,
    store: KeyValueStore,
    /** The signed-in customer, as the server reads them from the request's token. */
    session: () -> Session?,
    /** Share of slots taken by imaginary other customers, so the calendar looks lived-in. */
    otherCustomersLoad: Int = 20,
) {
    private val own = store.scoped("builtin.")
    private val wire = Wire(network)
    private val content: suspend () -> ServerContent = { ServerContent.load() }

    val server = BuiltInServer(clock, simulation, ids, own.scoped("server."), otherCustomersLoad = otherCustomersLoad)
    private val shop = Shop(server, clock, ids, own.scoped("shop."), session, content)
    private val account = Account(server, shop, clock, own.scoped("account."), session, content)
    private val desk = SupportDesk(server, clock, ids, own.scoped("support."), session, content)
    private val visits = VisitClock(server, shop, clock, session, content)

    val api: MaidApi = BuiltInMaidApi(server, wire)
    private val storeAndAccount = BuiltInStoreApi(shop, account, wire)
    val store: StoreApi = storeAndAccount
    val relationships: RelationshipApi = storeAndAccount
    val support: SupportApi = BuiltInSupportApi(desk, wire)
    val changes: BookingChangesApi = BuiltInBookingChanges(visits, wire)
    /** Is this build up to date: the server's standard answer (everyone is). */
    val releases: ReleaseApi = BuiltInReleaseApi(wire, content)

    /** Ids of bookings as they change, like the server's live events. */
    val changedBookings: Flow<String> = server.changedBookings
}
