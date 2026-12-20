package com.maidondemand.admin

import com.maidondemand.core.admin.AdminSignIn
import com.maidondemand.core.admin.PartnerStatus
import com.maidondemand.core.storage.KeyValueStore
import com.maidondemand.core.support.CaseStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.LocalDate

/** The portal's sections, in the side navigation's order. */
enum class Section(val key: String, val label: String) {
    Dashboard("dashboard", "Dashboard"),
    Partners("partners", "Professionals"),
    Customers("customers", "Customers"),
    Bookings("bookings", "Bookings"),
    Support("support", "Support"),
    Catalogue("catalogue", "Catalogue"),
    Coupons("coupons", "Coupons"),
    GiftCards("gift-cards", "Gift cards"),
    Rules("rules", "Prices and rules"),
    Activity("activity", "Activity"),

    /** Owners only: who can sign in to the portal, with which role. */
    Admins("admins", "Admins"),
}

/**
 * Where the portal is. Each page has a path in the address bar's hash (`#/partners/pro-asha`), so a page can be
 * reloaded, bookmarked or shared with a colleague, and the browser's back button works.
 */
sealed interface Page {
    val section: Section
    val path: String

    data object Dashboard : Page {
        override val section = Section.Dashboard
        override val path = "/dashboard"
    }

    data class Partners(val status: PartnerStatus? = null) : Page {
        override val section = Section.Partners
        override val path = "/partners" + (status?.let { "?status=${it.name.lowercase()}" } ?: "")
    }

    data class Partner(val maidId: String) : Page {
        override val section = Section.Partners
        override val path = "/partners/$maidId"
    }

    data object Customers : Page {
        override val section = Section.Customers
        override val path = "/customers"
    }

    data class Customer(val accountId: String) : Page {
        override val section = Section.Customers
        override val path = "/customers/$accountId"
    }

    data class Bookings(val day: LocalDate? = null) : Page {
        override val section = Section.Bookings
        override val path = "/bookings" + (day?.let { "?day=$it" } ?: "")
    }

    data class Booking(val bookingId: String) : Page {
        override val section = Section.Bookings
        override val path = "/bookings/$bookingId"
    }

    /** Customers' reports (complaints, damage, refunds) to settle; [status] null for every report. */
    data class Support(val status: CaseStatus? = CaseStatus.OPEN) : Page {
        override val section = Section.Support
        override val path = "/support" + when (status) {
            CaseStatus.OPEN -> ""
            null -> "?status=all"
            else -> "?status=${status.name.lowercase()}"
        }
    }

    /** Every service, at base prices, to change; city prices; the versions. */
    data object Catalogue : Page {
        override val section = Section.Catalogue
        override val path = "/catalogue"
    }

    /** Every coupon, with how often it's used; setting one up or changing it. */
    data object Coupons : Page {
        override val section = Section.Coupons
        override val path = "/coupons"
    }

    /** Every gift card sold, read-only. */
    data object GiftCards : Page {
        override val section = Section.GiftCards
        override val path = "/gift-cards"
    }

    /** The rules: the newest version, to change, and every version. */
    data object Rules : Page {
        override val section = Section.Rules
        override val path = "/rules"
    }

    /** One rule version, to read. */
    data class RuleVersion(val version: Int) : Page {
        override val section = Section.Rules
        override val path = "/rules/$version"
    }

    data object Activity : Page {
        override val section = Section.Activity
        override val path = "/activity"
    }

    /** Everyone who can sign in to the portal: add, change a role, remove. */
    data object Admins : Page {
        override val section = Section.Admins
        override val path = "/admins"
    }

    companion object {
        /** The page at [path] (with or without the leading `#`); the dashboard for anything unknown. */
        fun parse(path: String): Page {
            val clean = path.removePrefix("#").trim()
            val route = clean.substringBefore('?').trim('/').split('/').filter { it.isNotBlank() }
            val query = clean.substringAfter('?', "").split('&').mapNotNull { pair ->
                pair.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] }
            }.toMap()
            val id = route.getOrNull(1)?.takeIf { ID.matches(it) }
            return when (route.firstOrNull()) {
                "partners" -> id?.let(::Partner)
                    ?: Partners(PartnerStatus.entries.firstOrNull { it.name.equals(query["status"], ignoreCase = true) })
                "customers" -> id?.let(::Customer) ?: Customers
                "bookings" -> id?.let(::Booking)
                    ?: Bookings(query["day"]?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
                "support" -> Support(
                    if (query["status"] == "all") null
                    else CaseStatus.entries.firstOrNull { it.name.equals(query["status"], ignoreCase = true) } ?: CaseStatus.OPEN,
                )
                "catalogue" -> Catalogue
                "coupons" -> Coupons
                "gift-cards" -> GiftCards
                "rules" -> route.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }?.let(::RuleVersion) ?: Rules
                "activity" -> Activity
                "admins" -> Admins
                else -> Dashboard
            }
        }

        private val ID = Regex("[A-Za-z0-9-]{1,64}")
    }
}

/** The browser's address bar, or a stand-in in tests. */
interface Location {
    /** The current hash, e.g. `#/partners`. */
    fun read(): String

    /** Moves to [path], adding a history entry. */
    fun push(path: String)

    /** The browser's back button. */
    fun back()

    /** Calls [onChange] whenever the hash changes (back, forward, a pasted link). */
    fun listen(onChange: (String) -> Unit)
}

/** The current page, kept in step with the address bar. */
class Navigator(private val location: Location) {
    private val _page = MutableStateFlow(Page.parse(location.read()))
    val page: StateFlow<Page> = _page.asStateFlow()

    init {
        location.listen { _page.value = Page.parse(it) }
    }

    fun open(page: Page) {
        if (page == _page.value) return
        _page.value = page
        location.push("#" + page.path)
    }

    fun back() = location.back()
}

/** In tests: a list of hashes standing in for the browser's history. */
class MemoryLocation(start: String = "") : Location {
    val history = mutableListOf(start)
    private var listener: (String) -> Unit = {}
    override fun read() = history.last()
    override fun push(path: String) { history += path }
    override fun back() {
        if (history.size > 1) history.removeAt(history.lastIndex)
        listener(history.last())
    }
    override fun listen(onChange: (String) -> Unit) { listener = onChange }
}

/**
 * The signed-in admin, kept in the browser tab's session storage: it survives a reload, and is gone when the tab
 * is closed.
 */
class AdminSession(private val store: KeyValueStore) {
    private val _current = MutableStateFlow(read())
    val current: StateFlow<AdminSignIn?> = _current.asStateFlow()

    fun token(): String? = _current.value?.token

    fun save(signIn: AdminSignIn) {
        store.putString(TOKEN, signIn.token)
        store.putString(ACCOUNT, signIn.accountId)
        store.putString(MOBILE, signIn.mobile)
        signIn.name?.let { store.putString(NAME, it) } ?: store.remove(NAME)
        _current.value = signIn
    }

    fun clear() {
        listOf(TOKEN, ACCOUNT, MOBILE, NAME).forEach(store::remove)
        _current.value = null
    }

    private fun read(): AdminSignIn? {
        val token = store.getString(TOKEN) ?: return null
        val account = store.getString(ACCOUNT) ?: return null
        return AdminSignIn(token, account, store.getString(MOBILE).orEmpty(), store.getString(NAME))
    }

    private companion object {
        const val TOKEN = "admin.token"
        const val ACCOUNT = "admin.account"
        const val MOBILE = "admin.mobile"
        const val NAME = "admin.name"
    }
}
