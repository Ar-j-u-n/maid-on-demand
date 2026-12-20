package com.maidondemand.app

import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.maidondemand.app.backend.RoutedBookingChanges
import com.maidondemand.app.backend.RoutedMaidApi
import com.maidondemand.app.backend.RoutedRelationshipApi
import com.maidondemand.app.backend.RoutedReleaseApi
import com.maidondemand.app.backend.RoutedStoreApi
import com.maidondemand.app.backend.RoutedSupportApi
import com.maidondemand.builtin.BuiltInBackend
import com.maidondemand.core.simulation.BackendChoice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import com.maidondemand.core.live.ServerLiveChanges
import com.maidondemand.core.push.PushTokenSource
import com.maidondemand.core.push.ServerPushRegistration
import kotlinx.coroutines.flow.map
import com.maidondemand.core.live.LiveChange
import com.maidondemand.app.feature.place.PlacePreference
import com.maidondemand.app.store.Cart
import com.maidondemand.app.store.Storefront
import com.maidondemand.core.api.MaidApi
import com.maidondemand.core.data.BookingRepository
import com.maidondemand.core.data.CatalogRepository
import com.maidondemand.core.data.ConnectivityMonitor
import com.maidondemand.core.data.PlacesRepository
import com.maidondemand.core.data.RetryPolicy
import com.maidondemand.core.data.SessionRepository
import com.maidondemand.core.data.SimulatedConnectivity
import com.maidondemand.core.data.WalletRepository
import com.maidondemand.core.changes.BookingChangesApi
import com.maidondemand.core.changes.HttpBookingChanges
import com.maidondemand.core.http.HttpMaidApi
import com.maidondemand.core.simulation.Latency
import com.maidondemand.core.simulation.SimulatedNetwork
import com.maidondemand.core.simulation.SimulationController
import com.maidondemand.core.simulation.SimulationSettings
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.storage.SecretStore
import com.maidondemand.core.storage.prepare
import com.maidondemand.core.storage.scoped
import com.maidondemand.core.store.RelationshipApi
import com.maidondemand.core.store.StoreApi
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.SystemIstClock
import com.maidondemand.core.util.IdGenerator
import com.maidondemand.core.util.RandomIdGenerator
import com.maidondemand.core.support.HttpSupportApi
import com.maidondemand.core.support.SupportApi
import com.maidondemand.core.device.DeviceAttestation
import com.maidondemand.core.device.DeviceContext
import com.maidondemand.core.release.AppUpdater
import com.maidondemand.core.release.ReleaseApi
import com.maidondemand.core.release.UpdateChecker

/**
 * Manual dependency injection: the whole object graph, built once per process.
 *
 * The app talks to one backend at a time: the maid-booking server (the BFF), reached at [defaultServerUrl] or
 * wherever the developer menu points, or, in a debug build, the built-in backend ([BuiltInBackend]), which answers on
 * the device by the server's rules and words so the app works with no server. Words, services, prices and rules
 * come from whichever it is. A debug build starts on [defaultBackend] (Gradle property `maid.backend`, see
 * [BuildBackend]) until the developer menu changes it; a release build always uses the server. [backend] replaces
 * both in tests only.
 *
 * @param store the app's settings and the built-in backend's data
 * @param secrets where the signed-in session is kept (the platform's encrypted store)
 */
class AppGraph(
    store: KeyValueStore,
    secrets: SecretStore,
    val clock: AppClock = SystemIstClock(),
    val ids: IdGenerator = RandomIdGenerator(),
    retry: RetryPolicy = RetryPolicy(),
    simulationSettings: SimulationSettings? = null,
    val defaultServerUrl: String = "http://localhost:8080",
    /** Debug builds: the backend before the developer menu chooses one. Platforms pass [BuildBackend.DEFAULT]. */
    val defaultBackend: BackendChoice = BackendChoice.SERVER,
    backend: ((SimulationController, SimulatedNetwork) -> Backend)? = null,
    /**
     * The developer menu, its simulated network and the component catalogue: debug builds only. Without
     * them a customer's app adds no made-up delays or failures and always talks to [defaultServerUrl].
     */
    val developerTools: Boolean = false,
    /** This device's push token (FCM, APNs, or simulated); null: no push notifications (tests). */
    pushTokens: PushTokenSource? = null,
    /** This build's version and the way to the store (platforms pass theirs); null: no update checks (tests). */
    updater: AppUpdater? = null,
    /** What every request to the server says about the app and the phone (platforms pass theirs); null: nothing (tests). */
    device: DeviceContext? = null,
    /** The phone's proof on sensitive calls (Play Integrity, App Attest; unavailable until they are set up). */
    attestation: DeviceAttestation = DeviceAttestation.NONE,
) {
    /**
     * What the app talks to: bookings and money, the shop, and (null: the maid-booking server's) changes to
     * bookings, the account's extras and Help.
     */
    class Backend(
        val api: MaidApi,
        val store: StoreApi,
        val changes: BookingChangesApi? = null,
        val relationships: RelationshipApi? = null,
        val support: SupportApi? = null,
        /** Whether this build is still current; null: the maid-booking server's answer. */
        val releases: ReleaseApi? = null,
    )

    private val appStore = store.scoped("app.")

    init {
        secrets.prepare(settings = appStore, movedKeys = listOf(SessionRepository.SESSION_KEY))
    }

    // A customer's build neither reads nor keeps the developer menu's settings.
    val simulation = if (developerTools) {
        SimulationController(appStore, simulationSettings)
    } else {
        SimulationController(initial = simulationSettings ?: SimulationSettings(latency = Latency.NONE))
    }
    private val network = SimulatedNetwork(simulation)

    /** The maid-booking server's address now: the developer menu's (debug builds), else the platform default. */
    val serverUrl: String get() = simulation.settings.value.serverUrl?.takeIf { developerTools } ?: defaultServerUrl

    /** The HTTP client for the maid-booking server. */
    val serverApi: HttpMaidApi by lazy {
        HttpMaidApi({ serverUrl }, simulation, network, token = { session.session.value?.token }, device = device,
            attestation = attestation)
    }

    /** Where answers come from now: the developer menu's choice in a debug build, else always the server. */
    val backendChoice: BackendChoice
        get() = if (developerTools) simulation.settings.value.backend ?: defaultBackend else BackendChoice.SERVER

    private val usesBuiltIn: Boolean get() = backendChoice == BackendChoice.BUILT_IN

    /** The backend in the app (debug builds); made the first time it is chosen. Its data stays on this device. */
    private val builtIn: BuiltInBackend by lazy {
        BuiltInBackend(clock, simulation, network, ids, appStore, session = { session.session.value })
    }

    private val serverChanges: BookingChangesApi by lazy {
        HttpBookingChanges({ serverUrl }, { session.session.value?.token }, network = network, device = device,
            attestation = attestation)
    }

    private val serverSupport: SupportApi by lazy {
        HttpSupportApi({ serverUrl }, network, token = { session.session.value?.token }, device = device)
    }

    private val parts: Backend = backend?.invoke(simulation, network) ?: Backend(
        api = RoutedMaidApi { if (usesBuiltIn) builtIn.api else serverApi },
        store = RoutedStoreApi { if (usesBuiltIn) builtIn.store else serverApi },
        changes = RoutedBookingChanges { if (usesBuiltIn) builtIn.changes else serverChanges },
        relationships = RoutedRelationshipApi { if (usesBuiltIn) builtIn.relationships else serverApi },
        support = RoutedSupportApi { if (usesBuiltIn) builtIn.support else serverSupport },
        releases = RoutedReleaseApi { if (usesBuiltIn) builtIn.releases else serverApi },
    )
    private val api: MaidApi = parts.api

    /** Help, reports and refunds. */
    val support: SupportApi get() = parts.support ?: serverSupport

    val connectivity: ConnectivityMonitor = SimulatedConnectivity(simulation)
    val session = SessionRepository(api, secrets, retry)
    val bookings = BookingRepository(api, session, ids, retry)
    val wallets = WalletRepository(api, session, retry)
    val places = PlacesRepository(api, session, retry)
    /** Choosing a professional yourself: search, a professional's day, and the price of one visit. */
    val catalog = CatalogRepository(api, retry)
    val place = PlacePreference(appStore.scoped("place."))
    val storefront = Storefront(parts.store, appStore.scoped("store."))
    val storeApi: StoreApi = parts.store
    /** Account deletion, gift cards, ratings and favourites: the backend's, else the shop's client if it has them. */
    val relationshipApi: RelationshipApi = parts.relationships ?: parts.store as? RelationshipApi ?: serverApi

    /** Moving a visit, more time, and the choice after a visit we couldn't serve: the same backend and session. */
    val bookingChanges: BookingChangesApi by lazy { parts.changes ?: serverChanges }
    val cart = Cart(appStore.scoped("cart."))

    private val graphScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val onScreen = MutableStateFlow(false)

    /**
     * Soft and hard updates: whether this build is still current, asked of the backend at start and when the app
     * comes back on screen. The developer menu can pretend an update is out. Null without an [updater] (tests).
     */
    val updates: UpdateChecker? = updater?.let {
        UpdateChecker(
            api = parts.releases ?: serverApi,
            updater = it,
            store = appStore.scoped("updates."),
            clock = clock,
            simulated = { simulation.settings.value.updatePrompt.takeIf { developerTools } },
        )
    }

    /** The app is on screen (set by [App]): live updates are connected only then, and updates are looked for. */
    fun setOnScreen(shown: Boolean) {
        onScreen.value = shown
        if (shown) updates?.let { graphScope.launch { it.checkIfDue() } }
    }

    /**
     * Changes to the signed-in customer's bookings as the server makes them (a professional accepts, a booking is
     * handed on), one connection shared by every screen, open while the app is on screen and the server is the
     * backend; on the built-in backend, the bookings it changes. Nothing in tests, which have no server.
     */
    val liveChanges: Flow<LiveChange> = if (backend != null) {
        emptyFlow()
    } else {
        val serverOnScreen = combine(onScreen, simulation.settings) { shown, _ -> shown && !usesBuiltIn }
            .distinctUntilChanged()
            .stateIn(graphScope, SharingStarted.Eagerly, false)
        val fromServer = ServerLiveChanges({ serverUrl }, { session.session.value?.token }, serverOnScreen,
            device = device).changes()
        // The built-in backend says which bookings it changed, as the server's events do (debug builds only).
        val fromBuiltIn: Flow<LiveChange> = if (developerTools) {
            flow { emitAll(builtIn.changedBookings) }.filter { usesBuiltIn }.map { LiveChange.Booking(it) }
        } else {
            emptyFlow()
        }
        merge(fromServer, fromBuiltIn).shareIn(graphScope, SharingStarted.WhileSubscribed(5_000))
    }

    init {
        // Push notifications: the server learns this device's token for whoever signs in. It stops pushing when that
        // session ends, so signing out needs nothing here. Only the server pushes; not in tests, which have none.
        if (pushTokens != null && backend == null) {
            val serverToken = session.session.map { it?.token?.takeUnless { usesBuiltIn } }
            ServerPushRegistration({ serverUrl }, serverToken, pushTokens, device = device).start(graphScope)
        }
    }

    /**
     * Developer menu: answers come from [choice] from now on. The customer is signed out (an account on one
     * backend means nothing on the other; the server is told if it was the server's), the place they picked is
     * forgotten (its saved address is the old backend's), and the words and services are fetched again.
     */
    fun chooseBackend(choice: BackendChoice) {
        if (!developerTools || choice == backendChoice) return
        val ended = session.session.value
        val wasServer = backendChoice == BackendChoice.SERVER
        session.logout(tellServer = false)
        if (wasServer && ended?.token != null) graphScope.launch { runCatching { serverApi.signOut(ended) } }
        simulation.setBackend(choice)
        place.clear()
        graphScope.launch {
            runCatching { storefront.refreshBootstrap() }
            runCatching { storefront.refreshCatalogue(place.cityId) }
        }
    }

    /** Developer menu: switch every simulated failure off. */
    fun resetDemo() {
        simulation.reset()
    }
}
