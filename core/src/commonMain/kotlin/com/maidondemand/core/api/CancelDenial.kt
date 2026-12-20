package com.maidondemand.core.api

enum class CancelDenial(val message: String) {
    ALREADY_CANCELLED("This booking is already cancelled."),
    ALREADY_STARTED("This visit has already started, so it can't be cancelled."),
    NOT_ACTIVE("This booking expired before it was paid, so there is nothing to cancel."),
}
