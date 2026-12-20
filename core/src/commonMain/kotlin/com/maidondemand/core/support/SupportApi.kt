package com.maidondemand.core.support

/** Help and reports about visits, on the maid-booking server (`/api/v1/help`, `/api/v1/support`). */
interface SupportApi {
    /** Public. Questions and answers, by topic. */
    suspend fun help(): List<HelpTopic>

    /** Signed in. The customer's reports, refunds and the visits they can report now. */
    suspend fun mine(): MySupport

    /** Signed in. One booking's reports, and what can be reported about it now. */
    suspend fun forBooking(bookingId: String): BookingSupport

    /**
     * Signed in. Reports a problem with a visit. Safe to repeat with the same [idempotencyKey]: the same report comes
     * back. An instant kind comes back already refunded, unless the customer has had their instant refunds for now.
     */
    suspend fun report(bookingId: String, draft: ReportDraft, idempotencyKey: String): SupportCase
}
