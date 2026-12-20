package com.maidondemand.builtin.contract

import com.maidondemand.builtin.BuiltInBackend
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.api.Session
import com.maidondemand.core.changes.HttpBookingChanges
import com.maidondemand.core.changes.VisitChangesApi
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.partner.HttpPartnerApi
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.storage.InMemoryKeyValueStore
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.time.SystemIstClock
import com.maidondemand.core.util.RandomIdGenerator

/**
 * Who is signed in on a [Connection]. The clients read it on every call, as the apps' session repositories are read:
 * the customer's session (its token for the server; the built-in backend reads the session itself) and the
 * professional's token.
 */
internal class Sessions {
    var customer: Session? = null
    var partnerToken: String? = null
}

/** The partner app's calls: its jobs and the visit's steps ("On my way", "I've arrived"). */
internal class PartnerConnection(val api: PartnerApi, val visits: VisitChangesApi)

/**
 * One backend as the apps see it: the customer app's [MaidApi] and [StoreApi], and the partner app's calls, or null
 * for a backend with no partner side.
 */
internal class Connection(
    val sessions: Sessions,
    val api: MaidApi,
    val store: StoreApi,
    val partner: PartnerConnection?,
)

/** No made-up delays or failures: the contract is about the rules, not the developer menu's network. */
private fun quietSimulation() = SimulationController(initial = SimulationSettings(latency = Latency.NONE))

/**
 * The built-in backend as the customer app builds it (wall-clock IST, the default "other customers" load), fresh and
 * empty. It has no partner side: the partner app works against the server only.
 */
internal fun builtInConnection(): Connection {
    val sessions = Sessions()
    val simulation = quietSimulation()
    val backend = BuiltInBackend(
        SystemIstClock(), simulation, SimulatedNetwork(simulation), RandomIdGenerator(), InMemoryKeyValueStore(),
        session = { sessions.customer },
    )
    return Connection(sessions, backend.api, backend.store, partner = null)
}

/** The maid-booking server at [baseUrl], through the apps' HTTP clients. */
internal fun serverConnection(baseUrl: String): Connection {
    val sessions = Sessions()
    val customer = HttpMaidApi({ baseUrl }, quietSimulation(), token = { sessions.customer?.token })
    val partner = PartnerConnection(
        HttpPartnerApi({ baseUrl }, token = { sessions.partnerToken }),
        HttpBookingChanges({ baseUrl }, { sessions.partnerToken }),
    )
    return Connection(sessions, customer, customer, partner)
}
