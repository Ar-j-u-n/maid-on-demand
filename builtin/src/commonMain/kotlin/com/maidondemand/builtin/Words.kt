package com.maidondemand.builtin

/**
 * The sentences the server writes, from the same word list the app reads its own words from
 * (`content/copy/customer.en.json`), filled the server's way: a value names its blanks in braces
 * (`"Pick a time at least {minutes} minutes from now"`) and [say] fills them by name.
 *
 * A key missing from the list comes back as the key itself, as in the app, so a gap shows instead of crashing a
 * customer's screen; `ContentSnapshotTest` checks that every key this module uses is in the list.
 */
internal class Words(private val words: Map<String, String>) {

    fun say(key: String, vararg values: Pair<String, Any?>): String {
        var text = words[key] ?: return key
        for ((name, value) in values) text = text.replace("{$name}", value?.toString().orEmpty())
        return text
    }

    fun has(key: String): Boolean = key in words

    val all: Map<String, String> get() = words
}

/** A booking's name from its tasks, as the server writes it: "Cleaning", or "Cleaning + 2 more". */
internal fun Words.taskTitle(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names.first()
    else -> say("booking.display.title.more", "name" to names.first(), "count" to names.size - 1)
}
