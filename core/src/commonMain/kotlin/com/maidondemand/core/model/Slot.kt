package com.maidondemand.core.model

import kotlin.time.Instant

/** An open visit. [surcharge] (rupees) is added for a busy time, with its [surchargeLabel]. */
data class Slot(val start: Instant, val surcharge: Int = 0, val surchargeLabel: String? = null) {
    val end: Instant get() = start + Booking.VISIT_LENGTH
}
