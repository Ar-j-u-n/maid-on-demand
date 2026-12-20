package com.maidondemand.core.store

/**
 * The app's words, as the server sent them (`/app/bootstrap`). [get] gives the text for a key; a missing
 * key shows as the key itself, so a gap is visible in testing instead of silently empty.
 *
 * Placeholders are written `{name}` and filled with values that came from the server too
 * (`copy("cart.go", "count" to quote.summary.title)`).
 */
class Copy(private val words: Map<String, String>) {
    operator fun get(key: String): String = words[key] ?: key

    operator fun invoke(key: String, vararg values: Pair<String, Any?>): String {
        var text = get(key)
        for ((name, value) in values) text = text.replace("{$name}", value?.toString().orEmpty())
        return text
    }

    fun has(key: String): Boolean = key in words

    val isEmpty: Boolean get() = words.isEmpty()

    companion object {
        val Empty = Copy(emptyMap())

        /**
         * The only words built into the app: what to say before the server's words have ever arrived.
         * Everything else comes from the server.
         */
        val Offline = Copy(
            mapOf(
                "boot.unreachable.title" to "Can't reach the server",
                "boot.unreachable.body" to "Check your connection, then try again.",
                "boot.retry" to "Try again",
                // An app too old to read the server's words must still be able to say "update" (the server's
                // version answer brings its own title and message).
                "update.action" to "Update",
                "update.later" to "Later",
                "update.notes" to "What's new",
            ),
        )
    }
}
