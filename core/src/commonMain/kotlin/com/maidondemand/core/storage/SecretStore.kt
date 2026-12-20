package com.maidondemand.core.storage

/**
 * Where the apps keep secrets: the sign-in tokens, and nothing else. Values are encrypted at rest by the platform
 * (`AndroidSecretStore`: an AES key in the Android Keystore; `IosSecretStore`: the Keychain, this device only) and
 * never leave the phone in a backup. Ordinary settings stay in [KeyValueStore].
 *
 * Reads are slower than [KeyValueStore]'s (a Keystore or Keychain call), so owners read a secret once and keep it in
 * memory.
 */
interface SecretStore {
    fun getString(key: String): String?

    /** Keeps [value] under [key]. Throws if the platform refuses, rather than silently keeping nothing. */
    fun putString(key: String, value: String)

    fun remove(key: String)

    /** Forgets every secret this app keeps. */
    fun clear()
}

/** A [SecretStore] for tests and the desktop JVM: a map, gone when the process ends. */
class InMemorySecretStore(initial: Map<String, String> = emptyMap()) : SecretStore {
    private val values = initial.toMutableMap()
    override fun getString(key: String): String? = values[key]
    override fun putString(key: String, value: String) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
    override fun clear() = values.clear()
}

/**
 * Readies this store before anything reads it. Call it once, as the app's object graph is built.
 *
 * - **A fresh install starts empty.** The iOS Keychain keeps items after the app is deleted, so without this a
 *   reinstall would find the previous user's sign-in. An install is fresh while [settings], which are deleted with
 *   the app, have no install mark yet.
 * - **Secrets move out of the settings.** Versions before secure storage kept the keys in [movedKeys] in [settings].
 *   Each is copied here and only then deleted there, so a signed-in user stays signed in after the update and a
 *   crash in between loses nothing. A value already here is the newer one and wins.
 */
fun SecretStore.prepare(settings: KeyValueStore, movedKeys: Collection<String>) {
    if (settings.getString(INSTALL_MARK) == null) {
        clear()
        settings.putString(INSTALL_MARK, "1")
    }
    for (key in movedKeys) {
        val old = settings.getString(key) ?: continue
        if (getString(key) == null) putString(key, old)
        settings.remove(key)
    }
}

/** Set in the settings on the first start of an install that has secure storage (see [prepare]). */
private const val INSTALL_MARK = "secrets.installed"
