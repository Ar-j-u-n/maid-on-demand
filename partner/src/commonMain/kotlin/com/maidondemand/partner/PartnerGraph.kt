package com.maidondemand.partner

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.Flow
import com.maidondemand.core.live.ServerLiveChanges
import com.maidondemand.core.push.PushTokenSource
import com.maidondemand.core.push.ServerPushRegistration
import com.maidondemand.core.live.LiveChange
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.changes.HttpBookingChanges
import com.maidondemand.core.changes.VisitChangesApi
import com.maidondemand.core.partner.HttpPartnerApi
import com.maidondemand.core.partner.PartnerApi
import com.maidondemand.core.partner.PartnerHome
import com.maidondemand.core.partner.PartnerSession
import com.maidondemand.core.partner.PartnerStage
import com.maidondemand.core.release.AppUpdater
import com.maidondemand.core.release.ReleaseApi
import com.maidondemand.core.release.UpdateChecker
import com.maidondemand.core.release.UpdateKind
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.storage.SecretStore
import com.maidondemand.core.storage.prepare
import com.maidondemand.core.storage.scoped
import com.maidondemand.core.time.AppClock
import com.maidondemand.core.time.SystemIstClock
import kotlinx.coroutines.CoroutineScope
import com.maidondemand.core.device.DeviceAttestation
import com.maidondemand.core.device.DeviceContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The partner app's object graph, built once per process (manual DI, as in the customer app).
 *
 * @param store the app's settings
 * @param secrets where the sign-in token is kept (the platform's encrypted store)
 * @param defaultServerUrl where the maid-booking server is from this platform (10.0.2.2 on the
 *   Android emulator, localhost on the iOS simulator); the Account tab can change it
 */
class PartnerGraph(
    store: KeyValueStore,
    secrets: SecretStore,
    val clock: AppClock = SystemIstClock(),
    val defaultServerUrl: String = "http://localhost:8080",
    api: PartnerApi? = null,
    /** On my way, arrived and more time; null: the server's, on the same session as [api] (tests pass their own). */
    visitChanges: VisitChangesApi? = null,
    /** The server switch and the component catalogue: debug builds only. Otherwise always [defaultServerUrl]. */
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
    private val prefs = store.scoped("partner.")

    init {
        secrets.prepare(settings = prefs, movedKeys = listOf(PartnerSessionRepository.TOKEN_KEY))
    }

    /** The server's address now: the one saved in Account (debug builds), else the platform default. */
    val serverUrl: String get() = prefs.getString(KEY_SERVER)?.takeIf { developerTools } ?: defaultServerUrl

    fun setServerUrl(url: String?) {
        val clean = url?.trim()?.trimEnd('/')
        if (clean.isNullOrEmpty() || clean == defaultServerUrl) prefs.remove(KEY_SERVER) else prefs.putString(KEY_SERVER, clean)
    }

    // The session store and the client need each other: the client reads the token, and a 401 signs out.
    private var sessionStore: PartnerSessionRepository? = null
    val api: PartnerApi = api ?: HttpPartnerApi(
        baseUrl = { serverUrl },
        token = { sessionStore?.token },
        onSessionEnded = { sessionStore?.signOut(tellServer = false) },
        device = device,
        attestation = attestation,
    )
    val session = PartnerSessionRepository(this.api, prefs, secrets).also { sessionStore = it }

    /** On my way, arrived and more time: the same server and session as [api]. */
    val visitChanges: VisitChangesApi by lazy {
        visitChanges ?: HttpBookingChanges(
            baseUrl = { serverUrl },
            token = { sessionStore?.token },
            onSessionEnded = { sessionStore?.signOut(tellServer = false) },
            device = device,
            attestation = attestation,
        )
    }

    private val graphScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val onScreen = MutableStateFlow(false)

    private val _pretendUpdate = MutableStateFlow(
        prefs.getString(KEY_PRETEND_UPDATE)?.let { runCatching { UpdateKind.valueOf(it) }.getOrNull() }
            ?.takeIf { developerTools && it != UpdateKind.NONE },
    )

    /** Debug builds: the update Account pretends is out, whatever the server says; null: the server's answer. */
    val pretendUpdate: StateFlow<UpdateKind?> = _pretendUpdate.asStateFlow()

    fun setPretendUpdate(kind: UpdateKind) {
        if (!developerTools) return
        val pretend = kind.takeIf { it != UpdateKind.NONE }
        if (pretend == null) prefs.remove(KEY_PRETEND_UPDATE) else prefs.putString(KEY_PRETEND_UPDATE, pretend.name)
        _pretendUpdate.value = pretend
    }

    /**
     * Soft and hard updates: whether this build is still current, asked of the server at start and when the app
     * comes back on screen. Null without an [updater] (tests) or a client that can't ask.
     */
    val updates: UpdateChecker? = updater?.let { platform ->
        (this.api as? ReleaseApi)?.let { releases ->
            UpdateChecker(releases, platform, prefs.scoped("updates."), clock, simulated = { _pretendUpdate.value })
        }
    }

    /** The app is on screen (set by [PartnerApp]): live updates are connected only then, and updates are looked for. */
    fun setOnScreen(shown: Boolean) {
        onScreen.value = shown
        if (shown) updates?.let { graphScope.launch { it.checkIfDue() } }
    }

    /**
     * Changes to this professional's jobs as the server makes them (a new booking, one handed to or taken from
     * them), one connection shared by every screen. Nothing in tests, which have no server.
     */
    val liveChanges: Flow<LiveChange> = if (api != null) {
        emptyFlow()
    } else {
        ServerLiveChanges({ serverUrl }, { sessionStore?.token }, onScreen, device = device)
            .changes().shareIn(graphScope, SharingStarted.WhileSubscribed(5_000))
    }

    init {
        // Push notifications: a new job reaches a professional with the app closed. The server learns this device's
        // token when they sign in and stops pushing when the session ends. Not in tests, which have no server.
        if (pushTokens != null && api == null) {
            ServerPushRegistration({ serverUrl }, session.signedIn.map { if (it) sessionStore?.token else null }, pushTokens,
                device = device).start(graphScope)
        }
    }

    private val _newJobs = MutableStateFlow(0)

    /** How many requests wait for an answer: the badge on the Jobs tab. */
    val newJobs: StateFlow<Int> = _newJobs.asStateFlow()
    fun publishNewJobs(count: Int) { _newJobs.value = count }

    private companion object {
        const val KEY_SERVER = "serverUrl"
        const val KEY_PRETEND_UPDATE = "pretendUpdate"
    }
}

/**
 * Who is signed in. The token is kept in [secrets]; the number, and the professional's id once they are approved,
 * in [store]. The profile and where the application stands ([home]) are fetched from the server. A new number is
 * signed in without an id: it applies first. An id saved before code sign-in (no token) counts as signed out.
 */
class PartnerSessionRepository(
    private val api: PartnerApi,
    private val store: KeyValueStore,
    private val secrets: SecretStore,
    /** Runs the server sign-out after the screen that asked for it has gone. */
    private val background: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    // Read from the secret store once: it is sent with every call.
    private val _token = MutableStateFlow(secrets.getString(TOKEN_KEY))

    private val _signedIn = MutableStateFlow(_token.value != null)

    /** True while a token is kept: the professional may still be applying (no [maidId] yet). */
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    /** Set only for an approved professional: the jobs, availability and earnings tabs need it. */
    private val _maidId = MutableStateFlow(store.getString(KEY_ID)?.takeIf { _token.value != null })
    val maidId: StateFlow<String?> = _maidId.asStateFlow()

    private val _home = MutableStateFlow<PartnerHome?>(null)

    /** Where the application stands, after [loadHome]. */
    val home: StateFlow<PartnerHome?> = _home.asStateFlow()

    private val _profile = MutableStateFlow<PartnerSession?>(null)
    val profile: StateFlow<PartnerSession?> = _profile.asStateFlow()

    val mobile: String? get() = store.getString(KEY_MOBILE)

    /** Sent with every server call. */
    val token: String? get() = _token.value

    /** Step one of sign-in: an SMS code to [mobile]. */
    suspend fun requestCode(mobile: String): CodeChallenge = api.requestCode(mobile)

    /**
     * Step two: the code from the SMS. Then asks where the application stands; if that fails (a dropped
     * connection) the next screen asks again.
     */
    suspend fun verify(challenge: CodeChallenge, code: String): PartnerSession? {
        val signedIn = api.verifyCode(challenge, code)
        secrets.putString(TOKEN_KEY, signedIn.token)
        _token.value = signedIn.token
        store.putString(KEY_MOBILE, signedIn.mobile)
        _profile.value = signedIn.session
        _signedIn.value = true
        try {
            loadHome()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            _home.value = null
        }
        return signedIn.session
    }

    /** Asks the server where the application stands; an approved professional gets their id and profile. */
    suspend fun loadHome(): PartnerHome = api.home().also(::updateHome)

    /** Keeps what the server said: after [loadHome], or after sending an application. */
    fun updateHome(home: PartnerHome) {
        _home.value = home
        val approved = home.profile?.takeIf { home.stage == PartnerStage.APPROVED }
        if (approved != null) {
            store.putString(KEY_ID, approved.id)
            _maidId.value = approved.id
        } else {
            store.remove(KEY_ID)
            _maidId.value = null
        }
        _profile.value = home.profile
    }

    /** Reloads the profile. Errors are thrown; the last good profile stays. */
    suspend fun refresh(): PartnerSession? {
        val id = _maidId.value ?: return null
        return api.profile(id).let { it.copy(mobile = it.mobile.ifEmpty { mobile.orEmpty() }) }.also { _profile.value = it }
    }

    fun update(session: PartnerSession) {
        _profile.value = session
    }

    /**
     * Forgets the session at once and tells the server in the background (best effort). [tellServer] is
     * false when the server already ended it (it answered 401).
     */
    fun signOut(tellServer: Boolean = true) {
        val ending = token
        if (tellServer && ending != null) background.launch { runCatching { api.signOut(ending) } }
        store.remove(KEY_ID)
        store.remove(KEY_MOBILE)
        secrets.remove(TOKEN_KEY)
        _token.value = null
        _profile.value = null
        _home.value = null
        _maidId.value = null
        _signedIn.value = false
    }

    companion object {
        /** The token's key in [SecretStore]. Versions before secure storage kept it in the settings under this key. */
        const val TOKEN_KEY = "token"
        private const val KEY_ID = "maidId"
        private const val KEY_MOBILE = "mobile"
    }
}

/** Text for a failed call, in the partner app's words. */
internal fun Throwable.partnerMessage(): String = when (this) {
    is ApiError.Unauthorized -> "You've been signed out. Sign in again."
    is ApiError.Unreachable -> "Can't reach the server at $url. Check the address in Account and that the server is running."
    is ApiError -> message ?: "Something went wrong. Please try again."
    else -> "Something went wrong. Please try again."
}
