package com.maidondemand.core.model

/**
 * What deleting an account would do, and what has to be sorted out first. Shown before any delete: by a
 * customer or a professional for their own account, or by an admin.
 */
data class DeletionCheck(
    val allowed: Boolean,
    /** What has to happen first, in the person's words ("Withdraw your ₹359 of earnings first"). */
    val blockers: List<String>,
    val removed: List<String>,
    val kept: List<String>,
)

/** The word typed to confirm deleting one's own account. */
const val DELETE_CONFIRM_WORD = "DELETE"
