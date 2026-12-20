package com.maidondemand.admin

import com.maidondemand.core.admin.AccountState
import com.maidondemand.core.admin.AuditLine
import com.maidondemand.core.admin.BookingRow
import com.maidondemand.core.admin.PartnerStatus
import com.maidondemand.core.admin.SignedInDevice
import com.maidondemand.core.format.money
import com.maidondemand.core.model.BookingStatus
import com.maidondemand.core.model.PartnerDecision
import com.maidondemand.core.model.VisitStatus
import com.maidondemand.core.time.Ist
import com.maidondemand.core.time.IstFormat
import com.maidondemand.design.components.Tone
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime

/** How the portal words and colours what the server returns. */
internal object Labels {

    fun tone(status: PartnerStatus): Tone = when (status) {
        PartnerStatus.APPLIED -> Tone.Warning
        PartnerStatus.APPROVED -> Tone.Positive
        PartnerStatus.SUSPENDED -> Tone.Negative
        PartnerStatus.REJECTED, PartnerStatus.DELETED -> Tone.Neutral
    }

    fun tone(state: AccountState): Tone = when (state) {
        AccountState.ACTIVE -> Tone.Positive
        AccountState.SUSPENDED -> Tone.Negative
        AccountState.DELETED -> Tone.Neutral
    }

    /** Where a booking stands, in one phrase an operator acts on, with its colour. */
    fun state(status: BookingStatus, decision: PartnerDecision?, visit: VisitStatus?): Pair<String, Tone> = when (status) {
        BookingStatus.PENDING_PAYMENT -> "Unpaid hold" to Tone.Warning
        BookingStatus.CANCELLED -> "Cancelled" to Tone.Neutral
        BookingStatus.EXPIRED -> "Hold expired" to Tone.Neutral
        BookingStatus.CONFIRMED -> when {
            visit == VisitStatus.COMPLETED -> "Done" to Tone.Positive
            visit == VisitStatus.IN_PROGRESS -> "In progress" to Tone.Info
            decision == PartnerDecision.DECLINED -> "Declined" to Tone.Negative
            decision == PartnerDecision.PENDING -> "Waiting to accept" to Tone.Warning
            else -> "Confirmed" to Tone.Positive
        }
    }

    fun state(row: BookingRow) = state(row.status, row.decision, row.visit)

    /** "Thu, 7 Jan, 10:00 AM". */
    fun dateTime(at: Instant): String = IstFormat.date(at.toLocalDateTime(Ist.zone).date) + ", " + IstFormat.time(at, Ist.zone)

    /** "+91 98450 44402", or a dash for a removed number. */
    fun mobile(number: String?): String =
        if (number.isNullOrBlank()) "–" else "+91 ${number.take(5)} ${number.drop(5)}"

    fun who(role: String?): String = when (role) {
        "ADMIN" -> "Admin"
        "CUSTOMER" -> "Customer"
        "PARTNER" -> "Professional"
        else -> "System"
    }

    /** An audit entry as a sentence: "Professional approved", "Note: Customer asked for ...". */
    fun action(line: AuditLine): String {
        val reason = line.detail["reason"]?.let { ": $it" }.orEmpty()
        return when (line.action) {
            "BOOKING_NOTE" -> "Note: " + line.detail["note"].orEmpty()
            "BOOKING_CREATED" -> "Booking made"
            "BOOKING_CANCELLED" -> "Booking cancelled$reason"
            "BOOKING_REASSIGNED" -> "Moved to another professional$reason"
            "BOOKING_CANCELLED_BY_COMPANY" -> "Cancelled for the company$reason"
            "VISIT_RESCHEDULED" -> "Visit moved by the customer"
            "VISIT_ON_THE_WAY" -> "Professional on the way"
            "VISIT_ARRIVED" -> "Professional arrived"
            "RECOVERY_OFFERED" -> "Customer asked to choose: new time, refund or Money"
            "RECOVERY_CHOSEN" -> "Customer chose: " + when (line.detail["choice"]) {
                "NEW_TIME" -> "a new time"
                "REFUND" -> "a refund"
                "CREDITS" -> "Money with a bonus"
                else -> line.detail["choice"].orEmpty().lowercase()
            }
            "EXTENSION_REQUESTED" -> "Customer asked for more time"
            "EXTENSION_ACCEPTED" -> "Professional added more time"
            "EXTENSION_DECLINED" -> "Professional couldn't stay longer"
            "EXTENSION_LAPSED" -> "Request for more time not answered in time"
            "JOB_ACCEPTED" -> "Professional accepted"
            "JOB_DECLINED" -> "Professional declined"
            "VISIT_STARTED" -> "Visit started"
            "VISIT_COMPLETED" -> "Visit done"
            "PARTNER_APPROVED" -> "Professional approved"
            "PARTNER_REJECTED" -> "Application rejected$reason"
            "PARTNER_SUSPENDED" -> "Professional suspended$reason"
            "PARTNER_REINSTATED" -> "Professional reinstated"
            "PARTNER_EDITED" -> "Professional's details edited"
            "PARTNER_DELETED" -> "Professional deleted$reason"
            "ACCOUNT_DELETED" -> "Account deleted$reason"
            "ACCOUNT_SUSPENDED" -> "Account suspended$reason"
            "ACCOUNT_REACTIVATED" -> "Account reactivated"
            "ACCOUNT_EDITED", "PROFILE_UPDATED" -> "Profile edited"
            "SCHEDULE_CHANGED" -> "Hours, services or prices changed$reason"
            "WALLET_ADJUSTED" -> "Money balance adjusted" + (line.detail["note"]?.let { ": $it" }.orEmpty())
            "WALLET_TOPPED_UP" -> "Money topped up"
            "CATALOGUE_PUBLISHED" -> "Catalogue: " + (line.detail["change"] ?: "changed") + (line.detail["note"]?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty())
            "RULES_PUBLISHED" -> "Prices and rules published" + (line.detail["note"]?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty())
            "SIGNED_IN" -> "Signed in"
            "SIGNED_OUT" -> "Signed out"
            "SESSION_REVOKED" -> "Signed out on " + (line.detail["device"]?.takeUnless { it == "unknown" } ?: "a phone") + " by an admin"
            "DEVICE_CHECKED" -> "Phone check for " + line.detail["action"].orEmpty() + ": " +
                line.detail["outcome"].orEmpty().lowercase().replace('_', ' ') +
                (if (line.detail["refused"] == "true") ", refused" else "")
            "PROFESSIONAL_ONBOARDED" -> "Professional added"
            "ADMIN_ADDED" -> "Admin added" + (line.detail["role"]?.let { " (${it.lowercase()})" }.orEmpty())
            "ADMIN_ROLE_CHANGED" -> "Admin's role changed" + (line.detail["to"]?.let { " to ${it.lowercase()}" }.orEmpty())
            "ADMIN_REMOVED" -> "Admin removed"
            "PARTNER_ID_PHOTO_ADDED" -> "ID photo added"
            "PARTNER_ID_PHOTO_VIEWED" -> "ID photo viewed"
            "PARTNER_REFERENCES_CHANGED" -> "References changed"
            "PAYOUT_UPI_CHANGED" -> "UPI ID for payouts changed"
            "SUPPORT_REPORTED" -> "Problem reported: " + SupportText.kind(line.detail["kind"])
            "SUPPORT_SETTLED" -> "Report settled: " + SupportText.outcome(line.detail["outcome"]) +
                (line.detail["amount"]?.toDoubleOrNull()?.takeIf { it > 0 }?.let { ", " + money(kotlin.math.round(it * 100).toLong()) }.orEmpty())
            else -> line.action.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
    }

    fun tone(line: AuditLine): Tone = when {
        line.action.endsWith("CANCELLED") || line.action.endsWith("DELETED") || line.action.endsWith("SUSPENDED") ||
            line.action.endsWith("REJECTED") || line.action.endsWith("DECLINED") -> Tone.Negative
        line.action == "BOOKING_NOTE" || line.action.endsWith("REASSIGNED") -> Tone.Info
        line.action.endsWith("APPROVED") || line.action.endsWith("COMPLETED") || line.action.endsWith("ACCEPTED") ||
            line.action.endsWith("REINSTATED") || line.action.endsWith("REACTIVATED") -> Tone.Positive
        else -> Tone.Neutral
    }

    /** A signed-in phone's name: its model ("Google Pixel 8"), or what little an older app said. */
    fun deviceName(device: SignedInDevice): String =
        device.device ?: device.platform?.let { "${platform(it)} phone" } ?: "Phone with an older app"

    /**
     * The rest of what is known about it, for under its name:
     * "Customer app 1.0 (3), Android 15, en-IN, Asia/Kolkata. Last seen Mon, 21 Dec, 10:00 AM IST, install 1f0e5d4c".
     */
    fun deviceDetail(device: SignedInDevice): String {
        val app = device.app?.let { app ->
            listOfNotNull(appName(app), device.version, device.build?.let { "($it)" }).joinToString(" ")
        }
        val system = device.platform?.let { listOfNotNull(platform(it), device.osVersion).joinToString(" ") }
        val what = listOfNotNull(app, system, device.locale, device.timeZone).joinToString(", ")
        val seen = "Last seen " + dateTime(device.lastSeenAt ?: device.signedInAt) + " IST" +
            device.installId?.let { ", install ${it.take(8)}" }.orEmpty()
        return if (what.isEmpty()) seen else "$what. $seen"
    }

    private fun appName(app: String) = when (app) {
        "customer" -> "Customer app"
        "partner" -> "Partner app"
        "admin" -> "Admin portal"
        else -> app
    }

    private fun platform(platform: String) = when (platform) {
        "android" -> "Android"
        "ios" -> "iOS"
        "web" -> "Web"
        else -> platform
    }

    /** What an audit entry was about, for the activity page: "Booking 1a2b3c4d". */
    fun target(line: AuditLine): String? {
        val id = line.targetId ?: return null
        val kind = when (line.targetType) {
            "booking" -> "Booking"
            "maid" -> "Professional"
            "account" -> "Account"
            "wallet" -> "Money"
            else -> line.targetType?.replaceFirstChar { it.uppercase() } ?: return null
        }
        if (line.targetType == "booking") return listOfNotNull(kind, line.reference).joinToString(" ")
        return "$kind ${if (id.length > 20) id.take(8) else id}"
    }
}
