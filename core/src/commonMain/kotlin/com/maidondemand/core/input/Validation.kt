package com.maidondemand.core.input

/** Input rules shared by the app (instant feedback) and the fake server (the real gate). */
object Validation {
    /**
     * Accepts "9876543210", "98765 43210", "+91 98765 43210" or "098765 43210" and returns the bare
     * 10 digits, or null if it isn't a valid Indian mobile number (10 digits starting with 6, 7, 8 or 9).
     */
    fun normalizeMobile(input: String): String? {
        var digits = input.filter { it.isDigit() }
        val trimmed = input.trim()
        if (trimmed.startsWith("+91") && digits.length == 12) digits = digits.drop(2)
        else if (digits.length == 11 && digits.startsWith("0")) digits = digits.drop(1)
        val onlyAllowed = trimmed.all { it.isDigit() || it == ' ' || it == '+' || it == '-' }
        return digits.takeIf { onlyAllowed && it.length == 10 && it.first() in '6'..'9' }
    }

    fun mobileError(input: String): String? = when {
        input.isBlank() -> "Enter your mobile number."
        normalizeMobile(input) == null -> "Enter a valid 10-digit Indian mobile number."
        else -> null
    }

    fun nameError(input: String): String? {
        val name = input.trim()
        return when {
            name.isEmpty() -> "Enter your name."
            name.length < 2 -> "Name is too short."
            name.length > 60 -> "Name is too long."
            name.any { it.isDigit() } -> "Name can't contain digits."
            else -> null
        }
    }

    fun addressError(input: String): String? {
        val address = input.trim()
        return when {
            address.isEmpty() -> "Enter the address for the visit."
            address.length < 10 -> "Add a bit more detail: flat, building and street."
            address.length > 300 -> "Address is too long."
            else -> null
        }
    }
}
