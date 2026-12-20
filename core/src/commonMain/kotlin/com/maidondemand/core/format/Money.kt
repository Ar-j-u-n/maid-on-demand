package com.maidondemand.core.format

/** "₹449", "₹1,299", "₹1,20,000": Indian digit grouping. */
fun rupees(amount: Int): String {
    val digits = kotlin.math.abs(amount).toString()
    val sign = if (amount < 0) "-" else ""
    if (digits.length <= 3) return "$sign₹$digits"
    val last3 = digits.takeLast(3)
    val rest = digits.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
    return "$sign₹$rest,$last3"
}

/** 4.75 → "4.8". */
fun ratingText(rating: Double): String {
    val tenths = kotlin.math.round(rating * 10).toInt()
    return "${tenths / 10}.${tenths % 10}"
}

/** 22.333 → "₹22.33": for tax, which isn't whole rupees. */
fun rupeesAndPaise(amount: Double): String {
    val paise = kotlin.math.round(kotlin.math.abs(amount) * 100).toLong()
    val sign = if (amount < 0 && paise > 0) "-" else ""
    return "$sign${rupees((paise / 100).toInt())}.${(paise % 100).toString().padStart(2, '0')}"
}

/** Paise as the balance shows them: "₹500" when whole, "₹12.50" otherwise. */
fun money(paise: Long): String {
    val whole = rupees((kotlin.math.abs(paise) / 100).toInt())
    val sign = if (paise < 0) "-" else ""
    val rest = kotlin.math.abs(paise) % 100
    return sign + whole + if (rest == 0L) "" else "." + rest.toString().padStart(2, '0')
}

/** "+₹25" for money in, "−₹449" for money out (a true minus sign, as in a statement). */
fun signedMoney(paise: Long): String = (if (paise < 0) "−" else "+") + money(kotlin.math.abs(paise))
