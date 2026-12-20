package com.maidondemand.admin

import com.maidondemand.core.admin.AccountState
import com.maidondemand.core.admin.AdminApi
import com.maidondemand.core.admin.AdminArea
import com.maidondemand.core.admin.AdminMe
import com.maidondemand.core.admin.AdminMember
import com.maidondemand.core.admin.AdminRole
import com.maidondemand.core.admin.AdminRoleOption
import com.maidondemand.core.admin.AdminTeam
import com.maidondemand.core.admin.AreaAccess
import com.maidondemand.core.admin.PartnerPapers
import com.maidondemand.core.partner.WorkSchedule
import com.maidondemand.core.admin.AdminDashboard
import com.maidondemand.core.admin.AdminSignIn
import com.maidondemand.core.admin.AuditLine
import com.maidondemand.core.admin.BookingDetail
import com.maidondemand.core.admin.BookingRow
import com.maidondemand.core.admin.CustomerDetail
import com.maidondemand.core.admin.CustomerRow
import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.admin.PartnerDetail
import com.maidondemand.core.admin.PartnerEdit
import com.maidondemand.core.admin.PartnerRow
import com.maidondemand.core.admin.PartnerStatus
import com.maidondemand.core.admin.RULES_CHANGED
import com.maidondemand.core.admin.SignedInDevice
import com.maidondemand.core.admin.AdminCatalogue
import com.maidondemand.core.admin.AdminCoupon
import com.maidondemand.core.admin.CouponKind
import com.maidondemand.core.admin.CATALOGUE_CHANGED
import com.maidondemand.core.admin.CatalogueEntry
import com.maidondemand.core.admin.CatalogueLength
import com.maidondemand.core.admin.CatalogueOption
import com.maidondemand.core.admin.CatalogueVersionLine
import com.maidondemand.core.admin.RuleVersion
import com.maidondemand.core.admin.AdminSupportCase
import com.maidondemand.core.admin.SupportDecision
import com.maidondemand.core.support.CaseOutcome
import com.maidondemand.core.support.CaseResolution
import com.maidondemand.core.support.CaseStatus
import com.maidondemand.core.support.SupportCase
import com.maidondemand.core.support.SupportKind
import com.maidondemand.core.admin.Rules
import com.maidondemand.core.api.ApiError
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.model.Booking
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.CustomerDetails
import com.maidondemand.core.model.RefundTo
import com.maidondemand.core.model.ServiceType
import com.maidondemand.core.model.Wallet
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** An admin backend in memory, with fictional demo data. Records every change so tests can check what was sent. */
class FakeAdminApi : AdminApi {
    val calls = mutableListOf<String>()

    /** When set, the next change is refused with this message, as the server would. */
    var refuseNext: String? = null

    val partners = mutableMapOf(
        "pro-asha" to partner("pro-asha", "Asha Nair", "Indiranagar", PartnerStatus.APPROVED, 4.8, ServiceType.CLEANING),
        "pro-lakshmi" to partner("pro-lakshmi", "Lakshmi Gowda", "Indiranagar", PartnerStatus.APPROVED, 4.9, ServiceType.CLEANING),
        "pro-ravi" to partner("pro-ravi", "Ravi Kumar", "Koramangala", PartnerStatus.APPROVED, 4.2, ServiceType.CLEANING),
        "pro-farida" to partner("pro-farida", "Farida Begum", "Indiranagar", PartnerStatus.APPROVED, 4.4, ServiceType.COOKING),
        "pro-new" to partner("pro-new", "Demo Applicant", "HSR Layout", PartnerStatus.APPLIED, 0.0, ServiceType.CLEANING),
    )

    var customer = CustomerRow("acc-1", "Demo Customer", "9000000501", AccountState.ACTIVE, NOW, 1, 1, 0)
    var cashPaise = 0L
    var bonusPaise = 0L

    var booking = Booking(
        id = "bk-1",
        customerId = "acc-1",
        professionalId = "pro-asha",
        professionalName = "Asha Nair",
        area = "Indiranagar",
        service = ServiceType.CLEANING,
        startAt = NOW,
        pricePaise = 44_900,
        customer = CustomerDetails("Demo Customer", "9000000501", "Flat 2, Test Road"),
        status = BookingStatus.CONFIRMED,
        createdAt = NOW,
        holdExpiresAt = NOW,
    )

    private fun refuse() {
        refuseNext?.let { refuseNext = null; throw ApiError.Invalid("reason", it) }
    }

    override suspend fun requestCode(mobile: String): CodeChallenge = error("not used")
    override suspend fun verifyCode(challenge: CodeChallenge, code: String): AdminSignIn = error("not used")
    override suspend fun signOut(token: String) = Unit

    override suspend fun dashboard() = AdminDashboard(
        day = LocalDate(2026, 12, 21),
        partnersWaiting = partners.values.count { it.status == PartnerStatus.APPLIED },
        partnersApproved = partners.values.count { it.status == PartnerStatus.APPROVED },
        partnersSuspended = 0, customers = 1, visitsUpcoming = 1, visitsInProgress = 0, visitsCompleted = 0,
        visitsCancelled = 0, visitsUnpaid = 0, awaitingAcceptance = 0, collectedPaise = 44_900, refundedPaise = 0,
        walletLiabilityPaise = cashPaise + bonusPaise,
        applications = partners.values.filter { it.status == PartnerStatus.APPLIED },
    )

    override suspend fun partners(status: PartnerStatus?, query: String): List<PartnerRow> {
        calls += "partners($status,$query)"
        return partners.values
            .filter { if (status == null) it.status != PartnerStatus.DELETED else it.status == status }
            .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) || it.area.contains(query, ignoreCase = true) }
    }

    override suspend fun partner(maidId: String) = detail(partners[maidId] ?: throw ApiError.NotFound("Professional"))

    override suspend fun setPartnerStatus(maidId: String, status: PartnerStatus, reason: String?): PartnerDetail {
        refuse()
        calls += "status($maidId,$status,$reason)"
        partners[maidId] = partners.getValue(maidId).copy(status = status)
        return partner(maidId)
    }

    override suspend fun editPartner(maidId: String, edit: PartnerEdit): PartnerDetail {
        refuse()
        calls += "edit($maidId,$edit)"
        val row = partners.getValue(maidId)
        partners[maidId] = row.copy(name = edit.name ?: row.name, area = edit.area ?: row.area)
        return partner(maidId)
    }

    override suspend fun partnerDeletion(maidId: String) =
        DeletionCheck(true, emptyList(), listOf("Their name"), listOf("Booking records"))

    override suspend fun deletePartner(maidId: String, reason: String): PartnerDetail {
        refuse()
        calls += "deletePartner($maidId,$reason)"
        partners[maidId] = partners.getValue(maidId).copy(status = PartnerStatus.DELETED, name = "Deleted professional")
        return partner(maidId)
    }

    override suspend fun customers(query: String): List<CustomerRow> {
        calls += "customers($query)"
        return listOf(customer)
    }

    override suspend fun customer(accountId: String) = CustomerDetail(
        row = customer.copy(balancePaise = cashPaise + bonusPaise),
        email = null,
        wallet = Wallet.empty().copy(cashPaise = cashPaise, bonusPaise = bonusPaise),
        bookings = emptyList(),
    )

    override suspend fun editCustomer(accountId: String, name: String?, email: String?): CustomerDetail {
        refuse()
        calls += "editCustomer($name,$email)"
        customer = customer.copy(name = name ?: customer.name)
        return customer(accountId)
    }

    override suspend fun setAccountState(accountId: String, state: AccountState, reason: String?) {
        refuse()
        calls += "accountState($state,$reason)"
        customer = customer.copy(state = state)
    }

    /** Signed-in phones by account: the demo customer on two. */
    val devices = mutableMapOf(
        "acc-1" to listOf(
            device("dev-pixel", "android", "15", "Google Pixel 8", "1f0e5d4c-3b2a-4918-8776-655443322110"),
            device("dev-iphone", "ios", "18.2", "Apple iPhone15,3", "2a1b0c9d-8e7f-4a6b-9c5d-4e3f2a1b0c9d"),
        ),
    )

    override suspend fun devices(accountId: String) = devices[accountId].orEmpty()

    override suspend fun signOutDevice(accountId: String, deviceId: String): List<SignedInDevice> {
        refuse()
        calls += "signOutDevice($accountId,$deviceId)"
        val theirs = devices[accountId].orEmpty()
        if (theirs.none { it.id == deviceId }) throw ApiError.NotFound("Signed-in device")
        devices[accountId] = theirs.filterNot { it.id == deviceId }
        return devices.getValue(accountId)
    }

    override suspend fun accountDeletion(accountId: String) = DeletionCheck(true, emptyList(), listOf("Name"), listOf("Bookings"))

    override suspend fun deleteAccount(accountId: String, reason: String) {
        refuse()
        calls += "deleteAccount($reason)"
        customer = customer.copy(state = AccountState.DELETED, name = null)
    }

    override suspend fun adjustWallet(accountId: String, rupees: Int, bonus: Boolean, note: String) {
        refuse()
        calls += "adjust($rupees,$bonus,$note)"
        if (bonus) bonusPaise += rupees * 100L else cashPaise += rupees * 100L
    }

    override suspend fun bookings(query: String, day: LocalDate?, status: BookingStatus?): List<BookingRow> {
        calls += "bookings($query,$day,$status)"
        return emptyList()
    }

    override suspend fun booking(bookingId: String) = BookingDetail(booking, "Demo Customer", "9000000501", history)

    val history = mutableListOf<AuditLine>()

    override suspend fun addNote(bookingId: String, note: String): BookingDetail {
        refuse()
        calls += "note($note)"
        history.add(0, AuditLine(NOW, "admin", "ADMIN", "BOOKING_NOTE", "booking", bookingId, mapOf("note" to note)))
        return booking(bookingId)
    }

    override suspend fun cancelBooking(bookingId: String, reason: String, refundToMoney: Boolean): BookingDetail {
        refuse()
        calls += "cancel($reason,$refundToMoney)"
        booking = booking.copy(
            status = BookingStatus.CANCELLED,
            refundPaise = booking.pricePaise,
            refundedTo = if (refundToMoney) RefundTo.BALANCE else RefundTo.ORIGINAL,
        )
        return booking(bookingId)
    }

    override suspend fun reassign(bookingId: String, maidId: String, reason: String): BookingDetail {
        refuse()
        calls += "reassign($maidId,$reason)"
        booking = booking.copy(professionalId = maidId, professionalName = partners.getValue(maidId).name)
        return booking(bookingId)
    }

    override suspend fun cancelForCompany(bookingId: String, reason: String): BookingDetail {
        refuse()
        calls += "companyCancel($reason)"
        // Nothing refunded yet: the customer chooses in their app.
        booking = booking.copy(status = BookingStatus.CANCELLED)
        return booking(bookingId)
    }

    override suspend fun activity(limit: Int) = history.take(limit)

    /** Newest first, as the server lists them. */
    val ruleVersions = mutableListOf(RuleVersion(1, Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(0), "system", "Starting rules", STARTING_RULES))

    override suspend fun ruleVersions(): List<RuleVersion> = ruleVersions.toList()

    override suspend fun publishRules(baseVersion: Int, effectiveFrom: Instant?, note: String, rules: Rules): RuleVersion {
        refuse()
        val newest = ruleVersions.first().version
        if (baseVersion != newest) {
            throw ApiError.Invalid(RULES_CHANGED, "Version $newest was published after you started. Reload to see it, then make your change again.")
        }
        calls += "rules(base=$baseVersion,from=$effectiveFrom,$note)"
        return RuleVersion(newest + 1, effectiveFrom ?: NOW, NOW, "acc-admin", note.trim(), rules).also { ruleVersions.add(0, it) }
    }

    var catalogue = AdminCatalogue(
        version = 1,
        createdAt = Instant.fromEpochSeconds(0),
        note = "Starting catalogue",
        categories = listOf(CatalogueOption("cleaning", "Cleaning"), CatalogueOption("kitchen", "Kitchen")),
        skills = listOf(CatalogueOption("CLEANING", "Cleaning"), CatalogueOption("COOKING", "Cooking")),
        images = listOf("/media/task_mopping.jpg", "/media/task_kitchen.jpg"),
        defaultPriceFactor = 0.9,
        priceFactors = mapOf("bengaluru" to 1.0),
        services = listOf(
            CatalogueEntry(
                "sweeping-mopping", "Sweeping & Mopping", "cleaning", "CLEANING", "/media/task_mopping.jpg", null,
                "Floors swept and mopped", listOf(CatalogueLength(30, 4700, 12500), CatalogueLength(60, 7900, 25000)), 30,
                listOf("All rooms"), emptyList(), hidden = false, rating = 4.8, ratingCount = 120,
            ),
        ),
    )

    override suspend fun catalogue() = catalogue

    override suspend fun catalogueVersions() = (catalogue.version downTo 1).map { CatalogueVersionLine(it, NOW, "acc-admin", "v$it") }

    override suspend fun saveService(baseVersion: Int, note: String, service: CatalogueEntry): AdminCatalogue {
        refuse()
        checkBase(baseVersion)
        calls += "service(base=$baseVersion,${service.id},$note)"
        val services = if (catalogue.services.any { it.id == service.id }) catalogue.services.map { if (it.id == service.id) service else it } else catalogue.services + service
        catalogue = catalogue.copy(version = catalogue.version + 1, note = note, services = services)
        return catalogue
    }

    override suspend fun savePriceFactors(baseVersion: Int, note: String, defaultFactor: Double, factors: Map<String, Double>): AdminCatalogue {
        refuse()
        checkBase(baseVersion)
        calls += "prices(base=$baseVersion,$defaultFactor,$factors)"
        catalogue = catalogue.copy(version = catalogue.version + 1, note = note, defaultPriceFactor = defaultFactor, priceFactors = factors)
        return catalogue
    }

    val coupons = mutableListOf(
        AdminCoupon("WELCOME50", "50% off your first visit", kind = CouponKind.PERCENT, amount = 50, maxDiscount = 150, firstBookingOnly = true, conditions = "First visit only", used = 2),
    )

    override suspend fun coupons(): List<AdminCoupon> = coupons.toList()

    override suspend fun saveCoupon(coupon: AdminCoupon): AdminCoupon {
        refuse()
        calls += "coupon(${coupon.code},active=${coupon.active})"
        val saved = coupon.copy(conditions = "", used = coupons.firstOrNull { it.code == coupon.code }?.used ?: 0)
        coupons.removeAll { it.code == coupon.code }
        coupons.add(0, saved)
        return saved
    }

    /** Two reports: a quality complaint (paid ₹499, refundable) and a damage claim of ₹2,000 with ₹6,000 of cover. */
    val supportCases = mutableListOf(
        supportCase("case-1", SupportKind.QUALITY, claimPaise = null),
        supportCase("case-2", SupportKind.DAMAGE, claimPaise = 200_000),
    )

    override suspend fun supportCases(status: CaseStatus?): List<AdminSupportCase> =
        supportCases.filter { status == null || it.case.status == status }

    override suspend fun decideSupport(caseId: String, decision: SupportDecision): AdminSupportCase {
        refuse()
        calls += "support($caseId,${decision.outcome},${decision.amountRupees},${decision.refundTo},${decision.note})"
        val i = supportCases.indexOfFirst { it.case.id == caseId }
        if (i < 0) throw ApiError.NotFound("Report")
        val c = supportCases[i]
        val amount = when (decision.outcome) {
            CaseOutcome.REFUND -> decision.amountRupees?.let { it * 100L } ?: c.refundablePaise
            CaseOutcome.DAMAGE_COVER -> decision.amountRupees?.let { it * 100L } ?: minOf(c.case.claimPaise ?: 0, c.damageLeftPaise)
            CaseOutcome.REPEAT_VISIT -> c.visitValuePaise
            CaseOutcome.CREDITS -> (decision.amountRupees ?: 0) * 100L
            CaseOutcome.NONE -> 0
        }
        val resolution = CaseResolution(decision.outcome, amount, decision.refundTo ?: c.case.refundTo.takeIf { decision.outcome == CaseOutcome.REFUND },
            decision.note.ifBlank { null }, NOW, automatic = false)
        val settled = c.copy(
            case = c.case.copy(status = if (decision.outcome == CaseOutcome.NONE) CaseStatus.REJECTED else CaseStatus.RESOLVED, resolution = resolution),
            refundablePaise = if (decision.outcome == CaseOutcome.REFUND) 0 else c.refundablePaise,
        )
        supportCases[i] = settled
        return settled
    }

    private fun supportCase(id: String, kind: SupportKind, claimPaise: Long?) = AdminSupportCase(
        case = SupportCase(id, "bk-1", "oc-1", "Home cleaning", NOW, kind, CaseStatus.OPEN, "The kitchen was left as it was",
            claimPaise, RefundTo.ORIGINAL, NOW, null),
        customerName = "Demo Customer",
        customerMobile = "9000000501",
        professionalName = "Asha Nair",
        paidPaise = 49_900,
        refundablePaise = 49_900,
        visitValuePaise = 59_900,
        damageLeftPaise = 600_000,
    )

    private fun checkBase(baseVersion: Int) {
        if (baseVersion != catalogue.version) {
            throw ApiError.Invalid(CATALOGUE_CHANGED, "Version ${catalogue.version} of the catalogue was published after you started. Reload to see it, then make your change again.")
        }
    }

    /** Another admin publishes a version, e.g. while this one has a sheet open. */
    fun publishedElsewhere(rules: Rules = ruleVersions.first().rules) {
        val next = ruleVersions.first().version + 1
        ruleVersions.add(0, RuleVersion(next, NOW, NOW, "acc-other", "Someone else's change", rules))
    }

    private fun detail(row: PartnerRow) = PartnerDetail(row, null, "Bio", listOf("English"), 5, emptyList())

    // ---- Roles, the team, review papers and schedule edits, with the server's rules ----

    var me = AdminMe("acc-owner", "9000000099", "Owner", AdminRole.OWNER, "Owner", AdminArea.entries.associateWith { AreaAccess.CHANGE })
    val roles = listOf(
        AdminRoleOption(AdminRole.OWNER, "Owner", "Everything, and manages admins."),
        AdminRoleOption(AdminRole.OPERATIONS, "Operations", "Bookings, customers and professionals."),
        AdminRoleOption(AdminRole.FINANCE, "Finance", "Money, coupons, refunds and payouts."),
        AdminRoleOption(AdminRole.SUPPORT, "Support", "Reads everything; adds notes and cancels bookings."),
    )
    val team = mutableListOf(
        AdminMember("acc-owner", "9000000099", "Owner", AdminRole.OWNER, "Owner", NOW, you = true),
        AdminMember("acc-fin", "9000000082", "Demo Finance", AdminRole.FINANCE, "Finance", NOW, you = false),
    )
    val papers = mutableMapOf<String, PartnerPapers>()
    var photo: ByteArray? = null
    var scheduleSaved: Pair<WorkSchedule, String>? = null

    override suspend fun me() = me
    override suspend fun admins() = AdminTeam(team.toList(), roles)

    override suspend fun addAdmin(mobile: String, name: String, role: AdminRole): AdminMember {
        refuse()
        if (team.any { it.mobile == mobile }) throw ApiError.Invalid("ALREADY_ADMIN", "+91 $mobile is already an admin.")
        calls += "addAdmin($mobile,$name,$role)"
        return AdminMember("acc-${team.size}", mobile, name, role, roles.first { it.role == role }.label, NOW, you = false).also { team += it }
    }

    override suspend fun changeAdminRole(accountId: String, role: AdminRole): AdminMember {
        refuse()
        val member = team.first { it.accountId == accountId }
        if (member.role == AdminRole.OWNER && role != AdminRole.OWNER && team.count { it.role == AdminRole.OWNER } == 1) {
            throw ApiError.Invalid("LAST_OWNER", "Add another owner before changing the last owner's role.")
        }
        calls += "changeRole($accountId,$role)"
        val changed = member.copy(role = role, roleLabel = roles.first { it.role == role }.label)
        team[team.indexOf(member)] = changed
        return changed
    }

    override suspend fun removeAdmin(accountId: String) {
        refuse()
        calls += "removeAdmin($accountId)"
        team.removeAll { it.accountId == accountId }
    }

    override suspend fun partnerPapers(maidId: String) = papers[maidId] ?: PartnerPapers(null, emptyList(), null)

    override suspend fun partnerIdPhoto(maidId: String): ByteArray {
        calls += "idPhoto($maidId)"
        return photo ?: throw ApiError.NotFound("ID photo")
    }

    override suspend fun setPartnerSchedule(maidId: String, schedule: WorkSchedule, reason: String): PartnerDetail {
        refuse()
        schedule.problem()?.let { throw ApiError.Invalid("schedule", it) }
        calls += "schedule($maidId,$reason)"
        scheduleSaved = schedule to reason
        return partner(maidId)
    }

    companion object {
        val NOW = Instant.parse("2026-12-21T04:30:00Z")

        val STARTING_RULES = Rules(
            pricing = Rules.Pricing(
                durationsMinutes = listOf(30, 60, 90, 120),
                gstPercent = 5,
                surcharges = listOf(Rules.Surcharge("Weekend morning", setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), LocalTime(8, 0), LocalTime(11, 0), 2000)),
                tipOptionsRupees = listOf(20, 30, 50),
                maxTipRupees = 500,
                serviceFeePaise = 500,
                boostRupees = 100,
            ),
            slots = Rules.Slots(LocalTime(7, 0), LocalTime(21, 0), 60, 30, 7, 30),
            refunds = listOf(Rules.RefundTier(24, 100), Rules.RefundTier(2, 50)),
            partner = Rules.Partner(20, 15),
            money = Rules.Money(listOf(250, 500, 1000), 100, 10_000, 5, 250, 15, 100, 100, 50, 30),
        )

        private fun device(id: String, platform: String, os: String, model: String, installId: String) = SignedInDevice(
            id = id, app = "customer", version = "1.0", build = 3, platform = platform, osVersion = os, device = model,
            locale = "en-IN", timeZone = "Asia/Kolkata", installId = installId, signedInAt = NOW, lastSeenAt = NOW,
        )

        private fun partner(id: String, name: String, area: String, status: PartnerStatus, rating: Double, service: ServiceType) =
            PartnerRow(id, null, name, "9000000001", area, listOf(service), rating, 10, status, 0)
    }
}
