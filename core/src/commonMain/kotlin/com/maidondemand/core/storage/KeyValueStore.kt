package com.maidondemand.core.storage

/**
 * Small persistent string store. The only platform-specific piece of the data layer:
 * SharedPreferences on Android, NSUserDefaults on iOS, a map in tests.
 */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class InMemoryKeyValueStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
    private val values = initial.toMutableMap()
    override fun getString(key: String): String? = values[key]
    override fun putString(key: String, value: String) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
}

/** A view of [this] store whose keys all start with [prefix], so independent owners can't collide. */
fun KeyValueStore.scoped(prefix: String): KeyValueStore = object : KeyValueStore {
    override fun getString(key: String): String? = this@scoped.getString(prefix + key)
    override fun putString(key: String, value: String) = this@scoped.putString(prefix + key, value)
    override fun remove(key: String) = this@scoped.remove(prefix + key)
}
