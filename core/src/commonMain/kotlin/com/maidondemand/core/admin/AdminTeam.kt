package com.maidondemand.core.admin

import com.maidondemand.core.partner.IdPhotoInfo
import com.maidondemand.core.partner.PartnerReference
import kotlin.time.Instant

/** What an admin is allowed to do. The server decides; the portal only hides what would be refused. */
enum class AdminRole { OWNER, OPERATIONS, FINANCE, SUPPORT }

/**
 * The parts of the portal the server guards separately (the server's `AdminArea`). Each role can read, change or
 * not see each one; [AdminMe.areas] says which for the signed-in admin.
 */
enum class AdminArea {
    /** The dashboard and activity log, and anything not in a narrower area. */
    GENERAL,
    PROFESSIONALS,

    /** A professional's ID photo and references. */
    DOCUMENTS,
    CUSTOMERS,
    BOOKINGS,
    BOOKING_NOTES,
    BOOKING_CANCELLATIONS,

    /** Customers' reports and how they were settled. */
    SUPPORT_CASES,

    /** Wallets, refunds and payouts. */
    MONEY,
    RULES,
    COUPONS,
    CATALOGUE,

    /** The Admins page: who is an admin, with which role. */
    ADMINS,
}

/** How far an admin can go in an area. */
enum class AreaAccess { NONE, READ, CHANGE }

/** The signed-in admin and what the portal shows them. */
data class AdminMe(
    val accountId: String,
    val mobile: String,
    val name: String?,
    val role: AdminRole,
    val roleLabel: String,
    val areas: Map<AdminArea, AreaAccess>,
) {
    fun canRead(area: AdminArea): Boolean = (areas[area] ?: AreaAccess.NONE) != AreaAccess.NONE
    fun canChange(area: AdminArea): Boolean = areas[area] == AreaAccess.CHANGE
}

/** One admin on the Admins page. [you] marks the one signed in. */
data class AdminMember(
    val accountId: String,
    val mobile: String,
    val name: String?,
    val role: AdminRole,
    val roleLabel: String,
    val since: Instant,
    val you: Boolean,
)

/** A role and what it lets someone do, for the role picker. */
data class AdminRoleOption(val role: AdminRole, val label: String, val description: String)

/** Everyone who can sign in to the portal, and the roles they can have. */
data class AdminTeam(val members: List<AdminMember>, val roles: List<AdminRoleOption>) {
    val owners: Int get() = members.count { it.role == AdminRole.OWNER }
}

/** What a professional sent for review, and where their payouts go. The photo itself is read separately. */
data class PartnerPapers(
    val idPhoto: IdPhotoInfo?,
    val references: List<PartnerReference>,
    val upiId: String?,
)
