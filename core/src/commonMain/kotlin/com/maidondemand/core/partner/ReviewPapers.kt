package com.maidondemand.core.partner

import com.maidondemand.core.input.Validation
import kotlin.time.Instant

/** At most this many references go with an application (the server's limit). */
const val MAX_REFERENCES = 2

/** The largest ID photo the server takes. */
const val MAX_ID_PHOTO_BYTES = 5L * 1024 * 1024

/**
 * What a professional sends with their application for review: a photo of an ID document and up to
 * [MAX_REFERENCES] people who can vouch for their work. They can change it only while the application is waiting
 * or after it was turned down ([canChange]).
 */
data class ReviewPapers(
    val idPhoto: IdPhotoInfo?,
    val references: List<PartnerReference>,
    val canChange: Boolean,
    val maxReferences: Int = MAX_REFERENCES,
) {
    /** Both parts are in: an ID photo and at least one reference. */
    val complete: Boolean get() = idPhoto != null && references.isNotEmpty()

    companion object {
        val NONE = ReviewPapers(idPhoto = null, references = emptyList(), canChange = true)
    }
}

/** The ID photo the server keeps: never the picture itself, which only admins can open. */
data class IdPhotoInfo(val contentType: String, val sizeBytes: Long, val uploadedAt: Instant)

/** Someone who can vouch for the professional's work. */
data class PartnerReference(val name: String, val mobile: String) {
    /** What is wrong with it, in the server's words, or null. */
    fun problem(): String? {
        val cleaned = name.trim()
        if (cleaned.length !in 2..60 || cleaned.any { it.isDigit() }) return "Give each reference's full name, 2 to 60 letters."
        if (Validation.normalizeMobile(mobile) == null) return "Give each reference's 10-digit mobile number."
        return null
    }

    /** Trimmed, with the number as 10 digits; call after [problem] says null. */
    fun cleaned() = PartnerReference(name.trim(), Validation.normalizeMobile(mobile) ?: mobile.trim())
}

/** What is wrong with a list of references (count, each one, the same number twice, the professional's own), or null. */
fun referencesProblem(references: List<PartnerReference>, ownMobile: String?): String? {
    if (references.size > MAX_REFERENCES) return "Add at most $MAX_REFERENCES references."
    references.firstNotNullOfOrNull { it.problem() }?.let { return it }
    val numbers = references.map { it.cleaned().mobile }
    if (numbers.distinct().size < numbers.size) return "Give two different people as references."
    val own = ownMobile?.let(Validation::normalizeMobile)
    if (own != null && own in numbers) return "A reference has to be someone else, not your own number."
    return null
}

/** The ID photo checks the server makes, so a bad file is caught before it is sent. */
object IdPhotos {
    private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** "image/jpeg" or "image/png" by the file's first bytes (never its name), else null. */
    fun typeOf(bytes: ByteArray): String? = when {
        bytes.startsWith(JPEG) -> "image/jpeg"
        bytes.startsWith(PNG) -> "image/png"
        else -> null
    }

    /** What is wrong with [bytes] as an ID photo, or null. */
    fun problem(bytes: ByteArray): String? = when {
        bytes.isEmpty() -> "Choose a photo of your ID."
        bytes.size > MAX_ID_PHOTO_BYTES -> "Choose a photo under 5 MB."
        typeOf(bytes) == null -> "Choose a JPEG or PNG photo."
        else -> null
    }

    private fun ByteArray.startsWith(prefix: ByteArray) = size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}

/** UPI IDs as the server takes them: `name@bank`, trimmed and in lower case. */
object UpiIds {
    private val FORMAT = Regex("[a-z0-9][a-z0-9._-]{1,63}@[a-z][a-z0-9]{1,31}")

    fun clean(input: String): String = input.trim().lowercase()

    /** What is wrong with [input], or null. */
    fun problem(input: String): String? =
        if (FORMAT.matches(clean(input))) null else "Enter a UPI ID like name@bank."
}
