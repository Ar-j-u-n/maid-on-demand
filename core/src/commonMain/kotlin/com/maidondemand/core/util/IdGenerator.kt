package com.maidondemand.core.util

import kotlin.random.Random
import kotlin.uuid.Uuid

/** Makes ids and idempotency keys. Injected so tests get predictable values. */
interface IdGenerator {
    /** A fresh idempotency key for one logical write (one booking attempt, one payment attempt, one cancel). */
    fun idempotencyKey(): String
    fun bookingId(): String
    fun paymentId(): String
}

class RandomIdGenerator(private val random: Random = Random.Default) : IdGenerator {
    // No 0/O/1/I: booking ids get read out over the phone.
    private val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    override fun idempotencyKey(): String = Uuid.random().toString()
    override fun bookingId(): String = "MOD-" + (1..6).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
    override fun paymentId(): String = "pay_" + Uuid.random().toHexString().take(16)
}
