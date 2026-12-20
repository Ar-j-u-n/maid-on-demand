package com.maidondemand.core.admin

import com.maidondemand.core.model.DeletionCheck
import com.maidondemand.core.api.CodeChallenge
import com.maidondemand.core.model.BookingStatus
import kotlinx.datetime.LocalDate

/**
 * What the admin portal asks of the maid-booking server (the `/api/v1/admin` routes). Every method throws
 * [com.maidondemand.core.api.ApiError] on failure; a refusal the team can act on (a reason missing, a
 * professional who isn't free) is [com.maidondemand.core.api.ApiError.Invalid] with the server's words.
 * Changes that affect someone else take a [reason], which goes in the audit log.
 */
interface AdminApi {
    suspend fun requestCode(mobile: String): CodeChallenge
    suspend fun verifyCode(challenge: CodeChallenge, code: String): AdminSignIn
    suspend fun signOut(token: String)

    suspend fun dashboard(): AdminDashboard

    /** [status] null lists everyone but the deleted. [query] matches name, number, area or id. */
    suspend fun partners(status: PartnerStatus?, query: String): List<PartnerRow>
    suspend fun partner(maidId: String): PartnerDetail

    /** Approve, reject, suspend or reinstate (APPROVED again). Reject and suspend need a [reason]. */
    suspend fun setPartnerStatus(maidId: String, status: PartnerStatus, reason: String?): PartnerDetail
    suspend fun editPartner(maidId: String, edit: PartnerEdit): PartnerDetail
    suspend fun partnerDeletion(maidId: String): DeletionCheck
    suspend fun deletePartner(maidId: String, reason: String): PartnerDetail

    suspend fun customers(query: String): List<CustomerRow>
    suspend fun customer(accountId: String): CustomerDetail
    suspend fun editCustomer(accountId: String, name: String?, email: String?): CustomerDetail

    /** Suspend (needs a [reason]; signs them out everywhere) or reactivate. */
    suspend fun setAccountState(accountId: String, state: AccountState, reason: String?)
    suspend fun accountDeletion(accountId: String): DeletionCheck
    suspend fun deleteAccount(accountId: String, reason: String)

    /** The phones signed in to an account (a customer's or a professional's), most recently used first. */
    suspend fun devices(accountId: String): List<SignedInDevice>

    /** Signs one of them out at once (audited); answers with the devices left. */
    suspend fun signOutDevice(accountId: String, deviceId: String): List<SignedInDevice>

    /** Credits (positive) or debits (negative) whole rupees to the cash or bonus part of a balance. */
    suspend fun adjustWallet(accountId: String, rupees: Int, bonus: Boolean, note: String)

    suspend fun bookings(query: String, day: LocalDate?, status: BookingStatus?): List<BookingRow>
    suspend fun booking(bookingId: String): BookingDetail
    suspend fun addNote(bookingId: String, note: String): BookingDetail

    /** Cancels for the customer under the booking's own refund rules, to the card or UPI, or to Money. */
    suspend fun cancelBooking(bookingId: String, reason: String, refundToMoney: Boolean): BookingDetail

    /** Moves the booking to [maidId], who has to be free at its time; they then accept it afresh. */
    suspend fun reassign(bookingId: String, maidId: String, reason: String): BookingDetail

    /**
     * Cancels the visits still to come for the company (we can't serve them). Nothing is refunded yet: the customer
     * chooses a new time, a refund or Money with a bonus in their app, and gets a refund if they don't choose in time.
     */
    suspend fun cancelForCompany(bookingId: String, reason: String): BookingDetail

    /** Every version of the business rules, newest first, including any that start later. */
    suspend fun ruleVersions(): List<RuleVersion>

    /**
     * Publishes [rules] as the version after [baseVersion], the newest one the admin started from. It starts at
     * [effectiveFrom] (now if null), which can't be in the past. If another version was published since
     * [baseVersion], it is refused with [com.maidondemand.core.api.ApiError.Invalid] whose field is
     * [RULES_CHANGED].
     */
    suspend fun publishRules(baseVersion: Int, effectiveFrom: kotlin.time.Instant?, note: String, rules: Rules): RuleVersion

    /** The catalogue in force, with every service (hidden ones too) at base prices. */
    suspend fun catalogue(): AdminCatalogue

    /** Every catalogue version, newest first. */
    suspend fun catalogueVersions(): List<CatalogueVersionLine>

    /**
     * Adds [service] (a new id) or changes it, as the version after [baseVersion], in force at once. Refused with
     * [com.maidondemand.core.api.ApiError.Invalid] whose field is [CATALOGUE_CHANGED] if another version was published
     * since [baseVersion].
     */
    suspend fun saveService(baseVersion: Int, note: String, service: CatalogueEntry): AdminCatalogue

    /** Sets how prices scale by city, as the version after [baseVersion]. */
    suspend fun savePriceFactors(baseVersion: Int, note: String, defaultFactor: Double, factors: Map<String, Double>): AdminCatalogue

    /** Every coupon, newest first, with how many visits use each now. */
    suspend fun coupons(): List<AdminCoupon>

    /** Sets up [coupon], or changes the one with its code (the code can't change). A bad field is [ApiError.Invalid]. */
    suspend fun saveCoupon(coupon: AdminCoupon): AdminCoupon

    /** The audit log, newest first. */
    suspend fun activity(limit: Int = 100): List<AuditLine>

    /** Who is signed in, with their role and what each part of the portal allows them. */
    suspend fun me(): AdminMe

    /** Every admin and the roles they can have (owners only). */
    suspend fun admins(): AdminTeam

    /** Makes [mobile] an admin with [role]: a new account, or an existing admin-less number. */
    suspend fun addAdmin(mobile: String, name: String, role: AdminRole): AdminMember

    /** Refused (Invalid on "LAST_OWNER") when it would leave no owner. */
    suspend fun changeAdminRole(accountId: String, role: AdminRole): AdminMember

    /** Removes an admin and signs them out. Refused for yourself and for the last owner. */
    suspend fun removeAdmin(accountId: String)

    /** The ID photo's details, the references and the UPI ID of professional [maidId]. */
    suspend fun partnerPapers(maidId: String): PartnerPapers

    /** The ID photo itself (JPEG or PNG bytes). Each view is written to the audit log. */
    suspend fun partnerIdPhoto(maidId: String): ByteArray

    /** Changes a professional's days, hours, prices and boosts, under the same rules as in the partner app. */
    suspend fun setPartnerSchedule(maidId: String, schedule: com.maidondemand.core.partner.WorkSchedule, reason: String): PartnerDetail

    /** Customers' reports about visits: open ones first, then newest first. [status] null for all. */
    suspend fun supportCases(status: com.maidondemand.core.support.CaseStatus? = null): List<AdminSupportCase>

    /** Settles an open report: money moves at once. Refused once settled. */
    suspend fun decideSupport(caseId: String, decision: SupportDecision): AdminSupportCase
}

/** The refusal's field when someone published a rule version after the admin started editing. */
const val RULES_CHANGED = "RULES_CHANGED"
